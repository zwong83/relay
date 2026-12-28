package app.relay.support.application.service.impl;

import static app.relay.shared.domain.Keys.randomKey;
import static app.relay.shared.domain.Rules.check;
import static app.relay.shared.domain.Rules.field;

import app.relay.access.application.service.AccessService;
import app.relay.groups.api.GroupAccess;
import app.relay.identity.api.CredentialVerifier;
import app.relay.identity.api.EmailAddress;
import app.relay.identity.api.Mail;
import app.relay.identity.application.service.ProofService;
import app.relay.support.application.service.SupportService;
import app.relay.support.domain.repository.SupportRepository;
import app.relay.updates.api.LiveUpdates;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class SupportServiceImpl implements SupportService {
  private final SupportRepository repository;
  private final Clock clock;
  private final TextEncryptor content;
  private final LiveUpdates live;

  private final AccessService access;
  private final GroupAccess groups;
  private final Mail mail;
  private final ProofService proofs;
  private final CredentialVerifier identity;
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
  private String holidays;

  public SupportServiceImpl(
      SupportRepository repository,
      Clock clock,
      TextEncryptor content,
      LiveUpdates live,
      AccessService access,
      GroupAccess groups,
      Mail mail,
      ProofService proofs,
      CredentialVerifier identity) {
    this.repository = repository;
    this.clock = clock;
    this.content = content;
    this.live = live;
    this.access = access;
    this.groups = groups;
    this.mail = mail;
    this.proofs = proofs;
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
    var time = Instant.ofEpochMilli(clock.millis()).atZone(ZoneId.of("Asia/Kuala_Lumpur"));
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

  @Override
  public Object submit(Map<String, String> input) {
    String me = access.session(true), kind = input.getOrDefault("kind", "Report");
    if (!kind.equals("Appeal")) access.me();
    String ref = "RLY-" + randomKey().substring(0, 16);
    String target = input.getOrDefault("target", ""),
        category = input.getOrDefault("category", ""),
        email = null;
    String evidence = field(input.get("evidence"), 4000, true);
    String severity = "Low";
    switch (kind) {
      case "Report" -> {
        check(
            CATEGORIES.contains(category) && !target.equals(me) && repository.reportable(target),
            "Select a category and participant.");
        severity =
            switch (category) {
              case "Threats" -> "Critical";
              case "Spam", "Other misconduct" -> "Medium";
              default -> "High";
            };
      }
      case "Appeal" -> {
        check(repository.hasSanction(me, target), "Invalid sanction reference.");
        severity = "High";
      }
      case "Recovery" -> {
        identity.verify(me, input.get("current"));
        email = EmailAddress.address(input.get("email"));
        proofs.confirm("Recovery", email, me, input.get("code"));
        target = me;
        severity = "High";
      }
      case "Privacy" -> {
        identity.verify(me, input.get("current"));
        target = me;
      }
      case "Succession" -> {
        check(
            groups.member(target, me) && repository.canSucceed(target, me),
            "Only a current member may request ownership.");
        check("yes".equals(input.get("consent")), "Confirm willingness to become owner.");
      }
      default -> check(false, "Unknown request.");
    }
    if ("yes".equals(input.get("urgent"))) severity = "Critical";
    repository.submit(
        ref,
        kind,
        me,
        target,
        category,
        content.encrypt(evidence),
        severity,
        clock.millis(),
        deadline(severity),
        email);
    access.log(me, "Submitted " + kind, ref, false);
    if (severity.equals("Critical")) escalate(ref);
    return Map.of("ref", ref, "severity", severity, "support", mail.support());
  }

  void escalate(String ref) {
    try {
      mail.send(
          mail.support(),
          "Critical report " + ref,
          "Immediate review required. Sign in to the Relay review queue.");
      repository.escalate(clock.millis(), ref);
    } catch (MailException unavailable) {
      // Leave the case in the retry queue. Never discard confirmed intake on notification failure.
      access.log("system", "Escalation delivery failed", ref, false);
    }
  }

  @Scheduled(fixedDelay = 60000)
  public void retryEscalations() {
    for (String ref : repository.pendingEscalations()) escalate(ref);
  }

  @Override
  public Object mine() {
    String me = access.session(true);
    var reports = repository.myTickets(me, clock.millis());
    reports.forEach(this::readOutcome);
    return reports;
  }

  private void readOutcome(Map<String, Object> row) {
    if (!"".equals(row.get("outcome")))
      row.put("outcome", content.decrypt((String) row.get("outcome")));
  }

  @Override
  public Object queue() {
    var me = access.admin();
    return repository.queue(me);
  }

  @Override
  public Object inspect(String ref) {
    var me = access.admin();
    var record = repository.assignedTicket(ref, me);
    if ("Succession".equals(record.get("kind"))) {
      var owners = repository.owner((String) record.get("target"));
      if (!owners.isEmpty()) record.put("owner", owners.getFirst());
    }
    record.put("evidence", content.decrypt((String) record.get("evidence")));
    readOutcome(record);
    access.log(me, "Viewed evidence", ref, false);
    record.put("audit", repository.trail(ref));
    return record;
  }

  @Override
  public void review(String ref, Map<String, String> input) {
    var me = access.admin();
    var row = repository.lockForReview(ref, me);
    var stage = (String) row.get("stage");
    String action = input.getOrDefault("action", "");
    if (action.equals("claim")) {
      check(stage.equals("Submitted"), "Already claimed.");
      repository.assign(me, clock.millis(), ref);
      access.log(me, "Under Review", ref, false);
      return;
    }
    check(me.equals(row.get("assignee")), "Assigned reviewer required.");
    if (action.equals("contact-owner")) {
      check(
          "Under Review".equals(stage) && "Succession".equals(row.get("kind")),
          "Claim a succession case first.");
      var owner = repository.ownerDetails((String) row.get("target"));
      mail.send(
          (String) owner.get("email"),
          "Group ownership inquiry " + ref,
          "A member requested an ownership review. Reply to "
              + mail.support()
              + " with reference "
              + ref
              + " to dispute or discuss this request.");
      access.log(me, "Owner outreach " + owner.get("handle"), ref, false);
      return;
    }
    if (action.equals("close")) {
      check(Set.of("Action Taken", "Dismissed").contains(stage), "Decide the case first.");
      repository.close(clock.millis(), ref);
      access.log(me, "Closed", ref, false);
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
            check(until > clock.millis() && until < Long.MAX_VALUE, "Choose a future expiry.");
          }
          access.lockPeople(target);
          repository.suspend(until, (String) row.get("category"), ref, target);
          access.revoke(target);
        }
        case "Appeal" -> {
          check(
              action.equals("approve") && repository.liftRestriction(reporter, target) == 1,
              "The restriction changed.");
          access.revoke(reporter);
        }
        case "Succession" -> {
          check(
              action.equals("approve") && "yes".equals(input.get("verified")),
              "Verify membership and document owner outreach.");
          var owner = repository.lockOwner(target).get("owner_id");
          check(
              !owner.equals(reporter)
                  && owner.equals(input.get("owner"))
                  && repository.hasActivity(ref, "Owner outreach " + owner),
              "Confirm the current owner after outreach.");
          access.lockPeople(reporter);
          groups.transfer(target, reporter);
          access.log(me, "Verified owner outreach and succession", ref, false);
        }
        case "Recovery" -> {
          var replacement = (String) row.get("proposed_email");
          check(
              action.equals("approve")
                  && replacement != null
                  && "yes".equals(input.get("verified")),
              "Verify existing account control first.");
          access.lockPeople(reporter);
          var old = (String) repository.email(reporter).get("email");
          repository.changeEmail(replacement, reporter);
          repository.clearProofs(old, reporter);
          repository.clearProposals(reporter);
          access.revoke(reporter);
          try {
            mail.send(
                old,
                "Account recovery",
                "Your account was recovered through Relay Support. Contact support if unexpected.");
          } catch (MailException failure) {
            access.log(me, "Recovery notice failed", ref, false);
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
                    && repository.deletePost(reporter, Long.valueOf(ids)) == 1,
                "The requested record is unavailable.");
          }
        }
        default -> check(false, "Invalid case.");
      }
    }
    var next = action.equals("dismiss") ? "Dismissed" : "Action Taken";
    repository.resolve(next, content.encrypt(outcome), ref);
    access.log(me, next + " · " + action, ref, false);
    live.notifyUsers(reporter);
  }
}
