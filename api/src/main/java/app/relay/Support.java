package app.relay;

import static app.relay.Store.*;

import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/support")
@Transactional
class Support {
  final Store s;
  final Groups groups;
  final Mailbox mail;
  final Identity identity;
  static final List<String> CATEGORIES =
      List.of(
          "Spam",
          "Harassment",
          "Impersonation",
          "Fraud or scams",
          "Inappropriate content",
          "Threats",
          "Privacy violations",
          "Other misconduct");

  @Value("${relay.holidays:}")
  String holidays;

  Support(Store s, Groups groups, Mailbox mail, Identity identity) {
    this.s = s;
    this.groups = groups;
    this.mail = mail;
    this.identity = identity;
  }

  long deadline(String severity) {
    int hours =
        switch (severity) {
          case "Critical" -> 0;
          case "High" -> 9;
          case "Medium" -> 27;
          default -> 45;
        };
    var time = Instant.ofEpochMilli(s.now()).atZone(ZoneId.of("Asia/Kuala_Lumpur"));
    long remaining = Duration.ofHours(hours).toMillis();
    while (remaining > 0) {
      var date = time.toLocalDate();
      var start = date.atTime(9, 0).atZone(time.getZone());
      var end = start.plusHours(9);
      if (date.getDayOfWeek().getValue() < 6
          && !holidays.contains(date.toString())
          && time.isBefore(end)) {
        if (time.isBefore(start)) time = start;
        long used = Math.min(remaining, Duration.between(time, end).toMillis());
        remaining -= used;
        time = time.plus(Duration.ofMillis(used));
        if (remaining == 0) break;
      }
      time = date.plusDays(1).atStartOfDay(time.getZone());
    }
    return time.toInstant().toEpochMilli();
  }

  @PostMapping
  Object submit(@RequestBody Map<String, String> input) {
    String me = s.session(true), kind = input.getOrDefault("kind", "Report");
    if (!kind.equals("Appeal")) s.me();
    String ref = "RLY-" + randomKey().substring(0, 16);
    String target = input.getOrDefault("target", ""),
        category = input.getOrDefault("category", ""),
        email = null;
    String evidence = field(input.get("evidence"), 4000, true);
    String severity = "Low";
    switch (kind) {
      case "Report" -> {
        check(
            CATEGORIES.contains(category)
                && !target.equals(me)
                && s.exists("accounts where handle=? and not deleted", target),
            "Select a category and participant.");
        severity =
            switch (category) {
              case "Threats" -> "Critical";
              case "Spam", "Other misconduct" -> "Medium";
              default -> "High";
            };
      }
      case "Appeal" -> {
        check(
            s.exists("accounts where handle=? and sanction=? and sanction<>''", me, target),
            "Invalid sanction reference.");
        severity = "High";
      }
      case "Recovery" -> {
        identity.verify(me, input.get("current"));
        email = Mailbox.address(input.get("email"));
        mail.confirm("Recovery", email, me, input.get("code"));
        target = me;
        severity = "High";
      }
      case "Privacy" -> {
        identity.verify(me, input.get("current"));
        target = me;
      }
      case "Succession" -> {
        check(
            groups.member(target, me)
                && s.exists("rooms where id=? and owner_id<>? and closed=0", target, me),
            "Only a current member may request ownership.");
        check("yes".equals(input.get("consent")), "Confirm willingness to become owner.");
      }
      default -> check(false, "Unknown request.");
    }
    if ("yes".equals(input.get("urgent"))) severity = "Critical";
    s.update(
        """
insert into tickets(ref,kind,reporter,target,category,evidence,severity,stage,opened,due_at,proposed_email)
values(?,?,?,?,?,?,?,'Submitted',?,?,?)
""",
        ref,
        kind,
        me,
        target,
        category,
        s.content.encrypt(evidence),
        severity,
        s.now(),
        deadline(severity),
        email);
    s.log(me, "Submitted " + kind, ref, false);
    if (severity.equals("Critical")) escalate(ref);
    return Map.of("ref", ref, "severity", severity, "support", mail.support);
  }

  void escalate(String ref) {
    try {
      mail.send(
          mail.support,
          "Critical report " + ref,
          "Immediate review required. Sign in to the Relay review queue.");
      s.update("update tickets set escalated=true,responded=? where ref=?", s.now(), ref);
    } catch (MailException unavailable) {
      // Leave the case in the retry queue. Never discard confirmed intake on notification failure.
      s.log("system", "Escalation delivery failed", ref, false);
    }
  }

  @Scheduled(fixedDelay = 60000)
  public void retryEscalations() {
    for (String ref :
        s.strings(
            "select ref from tickets where severity='Critical' and not escalated and"
                + " stage='Submitted'")) escalate(ref);
  }

  @GetMapping
  Object mine() {
    String me = s.session(true);
    var reports =
        s.rows(
            """
select ref,kind,opened,stage,severity,outcome from tickets where reporter=?
and (kind='Appeal' or not exists (select 1 from accounts where handle=? and suspended_until>?))
order by opened desc
""",
            me,
            me,
            s.now());
    reports.forEach(this::readOutcome);
    return reports;
  }

  private void readOutcome(Map<String, Object> row) {
    if (!"".equals(row.get("outcome")))
      row.put("outcome", s.content.decrypt((String) row.get("outcome")));
  }

  @GetMapping("/queue")
  Object queue() {
    var me = s.admin();
    return s.rows(
        """
        select ref,kind,stage,severity,opened,due_at,responded,escalated from tickets
        where (assignee is null or assignee=?) and reporter<>? and target<>?
        order by case when stage='Closed' then 1 else 0 end,due_at
        """,
        me,
        me,
        me);
  }

  @GetMapping("/{ref}")
  Object inspect(@PathVariable String ref) {
    var me = s.admin();
    var record = s.one("select * from tickets where ref=? and assignee=?", ref, me);
    if ("Succession".equals(record.get("kind"))) {
      var owners =
          s.strings("select owner_id from rooms where id=? and closed=0", record.get("target"));
      if (!owners.isEmpty()) record.put("owner", owners.getFirst());
    }
    record.put("evidence", s.content.decrypt((String) record.get("evidence")));
    readOutcome(record);
    s.log(me, "Viewed evidence", ref, false);
    record.put(
        "audit",
        s.rows("select actor,activity,at_ms from trail where subject=? order by at_ms", ref));
    return record;
  }

  @PostMapping("/{ref}")
  void review(@PathVariable String ref, @RequestBody Map<String, String> input) {
    var me = s.admin();
    var row =
        s.one(
            "select * from tickets where ref=? and reporter<>? and target<>? for update",
            ref,
            me,
            me);
    var stage = (String) row.get("stage");
    String action = input.getOrDefault("action", "");
    if (action.equals("claim")) {
      check(stage.equals("Submitted"), "Already claimed.");
      s.update(
          "update tickets set assignee=?,stage='Under Review',responded=coalesce(responded,?) where"
              + " ref=?",
          me,
          s.now(),
          ref);
      s.log(me, "Under Review", ref, false);
      return;
    }
    check(me.equals(row.get("assignee")), "Assigned reviewer required.");
    if (action.equals("contact-owner")) {
      check(
          "Under Review".equals(stage) && "Succession".equals(row.get("kind")),
          "Claim a succession case first.");
      var owner =
          s.one(
              "select a.email,a.handle from rooms r join accounts a on a.handle=r.owner_id where"
                  + " r.id=? and r.closed=0",
              row.get("target"));
      mail.send(
          (String) owner.get("email"),
          "Group ownership inquiry " + ref,
          "A member requested an ownership review. Reply to "
              + mail.support
              + " with reference "
              + ref
              + " to dispute or discuss this request.");
      s.log(me, "Owner outreach " + owner.get("handle"), ref, false);
      return;
    }
    if (action.equals("close")) {
      check(Set.of("Action Taken", "Dismissed").contains(stage), "Decide the case first.");
      s.update("update tickets set stage='Closed',closed=? where ref=?", s.now(), ref);
      s.log(me, "Closed", ref, false);
      return;
    }
    check(stage.equals("Under Review"), "Claim this request first.");
    var outcome = field(input.get("outcome"), 1000, true);
    var reporter = (String) row.get("reporter");
    var target = (String) row.get("target");
    var kind = (String) row.get("kind");
    if (!action.equals("dismiss")) {
      switch (kind) {
        case "Report" -> {
          check(action.equals("temporary") || action.equals("permanent"), "Choose a restriction.");
          long until = Long.MAX_VALUE;
          if (action.equals("temporary")) {
            try {
              until = Long.parseLong(input.get("until"));
            } catch (NumberFormatException e) {
              check(false, "Enter an expiry.");
            }
            check(until > s.now() && until < Long.MAX_VALUE, "Choose a future expiry.");
          }
          s.lockPeople(target);
          s.update(
              "update accounts set suspended_until=?,reason=?,sanction=? where handle=?",
              until,
              row.get("category"),
              ref,
              target);
          s.revoke(target);
        }
        case "Appeal" -> {
          check(
              action.equals("approve")
                  && s.update(
                          """
update accounts set suspended_until=0,sanction='',reason='' where handle=? and sanction=?
""",
                          reporter,
                          target)
                      == 1,
              "The restriction changed.");
          s.revoke(reporter);
        }
        case "Succession" -> {
          check(
              action.equals("approve") && "yes".equals(input.get("verified")),
              "Verify membership and document owner outreach.");
          var owner =
              s.one("select owner_id from rooms where id=? and closed=0 for update", target)
                  .get("owner_id");
          check(
              !owner.equals(reporter)
                  && owner.equals(input.get("owner"))
                  && s.exists(
                      "trail where subject=? and activity=?", ref, "Owner outreach " + owner),
              "Confirm the current owner after outreach.");
          s.lockPeople(reporter);
          groups.transfer(target, reporter);
          s.log(me, "Verified owner outreach and succession", ref, false);
        }
        case "Recovery" -> {
          var replacement = (String) row.get("proposed_email");
          check(
              action.equals("approve")
                  && replacement != null
                  && "yes".equals(input.get("verified")),
              "Verify existing account control first.");
          s.lockPeople(reporter);
          var old =
              (String) s.one("select email from accounts where handle=?", reporter).get("email");
          s.update("update accounts set email=? where handle=?", replacement, reporter);
          s.update("delete from proofs where email=? or holder=?", old, reporter);
          s.update("update tickets set proposed_email=null where reporter=?", reporter);
          s.revoke(reporter);
          try {
            mail.send(
                old,
                "Account recovery",
                "Your account was recovered through Relay Support. Contact support if unexpected.");
          } catch (MailException failure) {
            s.log(me, "Recovery notice failed", ref, false);
          }
        }
        case "Privacy" -> {
          check(
              action.equals("approve") && "yes".equals(input.get("verified")),
              "Verify the request and record its disposition.");
          if (!input.getOrDefault("message", "").isBlank()) {
            var ids = input.get("message");
            check(
                ids.matches("[0-9]{1,18}")
                    && s.update(
                            "delete from posts where author=? and id=?",
                            reporter,
                            Long.valueOf(ids))
                        == 1,
                "The requested record is unavailable.");
          }
        }
        default -> check(false, "Invalid case.");
      }
    }
    var next = action.equals("dismiss") ? "Dismissed" : "Action Taken";
    s.update(
        "update tickets set stage=?,outcome=?,proposed_email=null where ref=?",
        next,
        s.content.encrypt(outcome),
        ref);
    s.log(me, next + " · " + action, ref, false);
    s.notifyUsers(reporter);
  }
}
