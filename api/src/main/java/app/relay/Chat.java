package app.relay;

import static app.relay.Contacts.*;
import static app.relay.Store.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
@Transactional
class Chat {
  private final Store s;
  private final LiveUpdates live;
  private final Groups groups;
  private final Contacts contacts;
  private final TypingPresence typing;
  private final Emoji emoji;
  private final Mentions mentions;
  private final Schedule schedule;

  Chat(
      Store s,
      LiveUpdates live,
      Groups groups,
      Contacts contacts,
      TypingPresence typing,
      Emoji emoji,
      Mentions mentions,
      Schedule schedule) {
    this.s = s;
    this.live = live;
    this.groups = groups;
    this.contacts = contacts;
    this.typing = typing;
    this.emoji = emoji;
    this.mentions = mentions;
    this.schedule = schedule;
  }

  record Attachment(String id, String name, String type, long size) {}

  record Quote(long id, String name, String body, boolean recalled) {}

  record Receipt(int read, int unread) {}

  record Entry(
      long id,
      String author,
      String name,
      UUID requestId,
      String body,
      String emojiColor,
      long time,
      long editedAt,
      boolean recalled,
      boolean pinned,
      boolean forwarded,
      Quote reply,
      List<Attachment> attachments,
      List<Emoji.Reaction> reactions,
      List<Mentions.Span> mentions,
      Receipt receipt,
      Schedule.Card meeting) {}

  record Window(String channel, long since, boolean closed) {}

  record Submission(UUID requestId, String body, Long replyId, String emojiColor) {}

  record TypingInput(UUID clientId, Boolean active) {}

  record Typist(String handle, String name, long ttl) {}

  private void requireMessaging(String me, String peer, Window w) {
    check(!w.closed, "This group is archived.");
    if (!peer.startsWith("g-")) {
      s.active(peer);
      check(s.connected(me, peer) && !s.blocked(me, peer), "Messaging unavailable.");
    }
  }

  @PostMapping("/threads/{peer}/typing")
  void typing(@PathVariable String peer, @RequestBody TypingInput input) {
    var me = s.me();
    var w = access(me, peer, false);
    requireMessaging(me, peer, w);
    check(input.clientId != null && input.active != null, "Typing identity required.");
    long period =
        peer.startsWith("g-")
            ? ((Number)
                    s.one(
                            "select period_id from participants where room=? and member_id=? and"
                                + " ended is null",
                            peer,
                            me)
                        .get("period_id"))
                .longValue()
            : 0;
    typing.update(
        new TypingPresence.Key(w.channel, s.token(), input.clientId), me, period, input.active);
    var recipients = peer.startsWith("g-") ? groups.members(peer) : List.of(peer);
    s.events.publishEvent(new LiveUpdates.Typing(recipients.toArray(String[]::new)));
  }

  @GetMapping("/threads/{peer}/typing")
  List<Typist> typists(@PathVariable String peer) {
    var me = s.me();
    var w = access(me, peer, false);
    requireMessaging(me, peer, w);
    var result = new TreeMap<String, Typist>();
    typing
        .current(w.channel)
        .forEach(
            (key, activity) -> {
              if (activity.handle().equals(me)) return;
              var accounts =
                  s.rows(
                      """
select a.handle,a.display_name from accounts a join devices d on a.handle=d.handle
where a.handle=? and d.token=? and not d.limited and a.deletion=0 and not a.deleted
and a.suspended_until<=? and d.last_used>?
""",
                      activity.handle(),
                      key.token(),
                      s.now(),
                      s.now() - 30 * DAY);
              if (accounts.isEmpty()) return;
              if (peer.startsWith("g-")
                  && !s.exists(
                      "participants where room=? and member_id=? and period_id=? and ended is null",
                      peer,
                      activity.handle(),
                      activity.period())) return;
              var person = accounts.getFirst();
              result.put(
                  activity.handle(),
                  new Typist(
                      activity.handle(),
                      (String) person.get("display_name"),
                      Math.max(0, activity.until() - s.now())));
            });
    return new ArrayList<>(result.values());
  }

  private Window access(String me, String peer, boolean lock) {
    if (peer.startsWith("g-")) {
      var room = s.one("select closed from rooms where id=?" + (lock ? " for update" : ""), peer);
      long closed = (long) room.get("closed");
      check(closed == 0 || closed > s.now() - 30 * DAY, "Archive expired.");
      var m =
          s.one(
              "select since_id from participants where member_id=? and room=? and ended is null",
              me,
              peer);
      return new Window(peer, (long) m.get("since_id"), closed != 0);
    }
    s.one(
        "select a from links where a=? and b=?" + (lock ? " for update" : ""),
        first(me, peer),
        last(me, peer));
    return new Window(channel(me, peer), 0, false);
  }

  private Map<Long, Receipt> receipts(List<Long> ids) {
    if (ids.isEmpty()) return Map.of();
    var result = new HashMap<Long, Receipt>();
    var placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
    for (var row :
        s.rows(
            """
select p.id, count(m.member_id) as total, count(pos.reader) as readers from posts p
left join participants m on m.room=p.channel and m.ended is null
  and m.member_id<>p.author and m.since_id<p.id
left join positions pos on pos.channel=m.room and pos.reader=m.member_id and pos.seen>=p.id
where not p.recalled and p.id in (%s) group by p.id
"""
                .formatted(placeholders),
            ids.toArray())) {
      int read = ((Number) row.get("readers")).intValue();
      result.put(
          (Long) row.get("id"), new Receipt(read, ((Number) row.get("total")).intValue() - read));
    }
    return result;
  }

  private List<Entry> entries(List<Map<String, Object>> rows, String me, Window w) {
    var ids = rows.stream().map(row -> (Long) row.get("id")).toList();
    var reactions = emoji.forPosts(ids);
    boolean group = w.channel.startsWith("g-");
    Map<Long, Set<String>> recipients = group ? mentions.recipients(ids) : Map.of();
    Map<Long, Receipt> counts = group ? receipts(ids) : Map.of();
    var cards =
        schedule.cards(
            me,
            w.channel,
            rows.stream()
                .map(row -> (String) row.get("meeting_id"))
                .filter(Objects::nonNull)
                .toList());
    return rows.stream()
        .map(
            row ->
                entry(
                    row,
                    me,
                    w,
                    reactions.getOrDefault(row.get("id"), List.of()),
                    recipients.getOrDefault(row.get("id"), Set.of()),
                    counts.get(row.get("id")),
                    row.get("meeting_id") instanceof String meeting
                        ? cards.getOrDefault(meeting, Schedule.Card.inactive("cancelled"))
                        : null))
        .toList();
  }

  private Entry entry(
      Map<String, Object> row,
      String me,
      Window w,
      List<Emoji.Reaction> reactions,
      Set<String> recipients,
      Receipt receipt,
      Schedule.Card meeting) {
    long id = ((Number) row.get("id")).longValue();
    boolean recalled = (boolean) row.get("recalled");
    Quote quote = null;
    if (row.get("reply_id") instanceof Number ref) {
      var replies =
          s.rows(
              "select p.*,a.display_name from posts p join accounts a on p.author=a.handle"
                  + " where p.id=? and p.channel=? and p.id>?",
              ref.longValue(),
              w.channel,
              w.since);
      if (!replies.isEmpty()) {
        var reply = replies.getFirst();
        boolean removed = (boolean) reply.get("recalled");
        quote =
            new Quote(
                ref.longValue(),
                (String) reply.get("display_name"),
                removed ? "Message recalled" : s.content.decrypt((String) reply.get("body")),
                removed);
      }
    }
    var files = new ArrayList<Attachment>();
    if (!recalled)
      for (var file :
          s.rows(
              "select id,name,media_type,size_bytes from attachments where post_id=? order by"
                  + " name,id",
              id))
        files.add(
            new Attachment(
                (String) file.get("id"),
                (String) file.get("name"),
                (String) file.get("media_type"),
                ((Number) file.get("size_bytes")).longValue()));
    String body = recalled ? "" : s.content.decrypt((String) row.get("body"));
    return new Entry(
        id,
        (String) row.get("author"),
        (String) row.get("display_name"),
        UUID.fromString((String) row.get("request_id")),
        body,
        recalled ? null : (String) row.get("emoji_color"),
        ((Number) row.get("sent_at")).longValue(),
        ((Number) row.get("edited_at")).longValue(),
        recalled,
        s.exists("message_marks where reader=? and post_id=? and pinned and not hidden", me, id),
        (boolean) row.get("forwarded"),
        recalled ? null : quote,
        files,
        recalled ? List.of() : reactions,
        Mentions.spans(body, me, recipients),
        receipt,
        recalled ? null : meeting);
  }

  List<Entry> page(Window w, long before, String me) {
    var rows =
        s.rows(
            """
select p.*,a.display_name from posts p join accounts a on p.author=a.handle
where channel=? and id>? and id<?
and not exists(select 1 from message_marks m where m.reader=? and m.post_id=p.id and m.hidden)
order by id desc limit 50
""",
            w.channel,
            w.since,
            before,
            me);
    Collections.reverse(rows);
    return entries(rows, me, w);
  }

  @GetMapping("/threads/{peer}")
  List<Entry> older(@PathVariable String peer, @RequestParam long before) {
    var me = s.me();
    return page(access(me, peer, false), before, me);
  }

  private void load(Map<String, Object> view, String me, Window w) {
    var position =
        s.one(
            "select coalesce(max(seen),0) as seen, coalesce(max(pinned_at),0) as pinned_at"
                + " from positions where reader=? and channel=?",
            me,
            w.channel);
    long seen = ((Number) position.get("seen")).longValue();
    view.put("pinnedAt", position.get("pinned_at"));
    var messages = page(w, Long.MAX_VALUE, me);
    view.put("seen", seen);
    view.put("messages", messages);
    view.put(
        "pinnedMessages",
        entries(
            s.rows(
                "select p.*,a.display_name from posts p join accounts a on p.author=a.handle join"
                    + " message_marks m on m.post_id=p.id where m.reader=? and m.pinned and not"
                    + " m.hidden and not p.recalled and p.channel=? and p.id>? order by p.id desc"
                    + " limit 100",
                me,
                w.channel,
                w.since),
            me,
            w));
    view.put(
        "unread",
        s.db.queryForObject(
            "select count(*) from posts p where channel=? and id>? and author<>? and not recalled"
                + " and not exists(select 1 from message_marks m where m.reader=? and"
                + " m.post_id=p.id and m.hidden)",
            Long.class,
            w.channel,
            Math.max(w.since, seen),
            me,
            me));
    if (view.get("period_id") instanceof Long period)
      view.put(
          "unreadMention",
          s.exists(
              "post_mentions t where t.period_id=? and t.post_id>? and not exists (select 1 from"
                  + " message_marks m where m.reader=? and m.post_id=t.post_id and m.hidden)",
              period,
              Math.max(w.since, seen),
              me));
  }

  @GetMapping("/inbox")
  @Transactional(isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  Object inbox() {
    var me = s.session(true);
    var self =
        s.one(
            """
select handle,email,display_name,status,bio,avatar,reviewer,suspended_until,sanction,reason from accounts where handle=?
""",
            me);
    if ((long) self.get("suspended_until") > s.now())
      return Map.of("self", self, "restricted", true);
    var threads = new ArrayList<Map<String, Object>>();
    var profiles =
        s.rows(
            """
            select l.*,p.handle,p.display_name,p.status,p.avatar,p.bio from links l join accounts p
            on p.handle=case when l.a=? then l.b else l.a end where l.a=? or l.b=?
            """,
            me,
            me,
            me);
    for (var p : profiles) {
      String peer = (String) p.get("handle");
      String state = contacts.state(me, peer, p);
      var w = new Window(channel(me, peer), 0, false);
      if (state.equals("none") && !s.exists("posts where channel=?", w.channel)) continue;
      var view = new HashMap<String, Object>();
      view.put("peer", peer);
      view.put("state", state);
      view.put("title", p.get("display_name"));
      if (state.equals("connected")) view.put("status", p.get("status"));
      view.put("avatar", p.get("avatar"));
      view.put("description", p.get("bio"));
      load(view, me, w);
      threads.add(view);
    }
    for (var view :
        s.rows(
            """
select r.id as peer,r.title,r.description,r.closed,r.owner_id,r.successor,p.since_id,p.period_id,
r.visibility,r.avatar,p.is_admin,p.muted
from participants p join rooms r on p.room=r.id where p.member_id=? and p.ended is null
and (r.closed=0 or r.closed>?)
""",
            me,
            s.now() - 30 * DAY)) {
      String id = (String) view.get("peer");
      boolean closed = (long) view.get("closed") != 0;
      view.put("state", closed ? "archived" : "connected");
      view.put(
          "members",
          s.rows(
              """
select a.handle,a.display_name,a.status,p.is_admin from participants p join accounts a on a.handle=p.member_id
where p.room=? and p.ended is null order by p.is_admin desc,a.handle
""",
              id));
      boolean owner = me.equals(view.get("owner_id"));
      if (!closed && (owner || Boolean.TRUE.equals(view.get("is_admin"))))
        view.put(
            "requests",
            s.rows(
                """
                select a.handle,a.display_name,q.requested_at from join_requests q
                join accounts a on a.handle=q.applicant where q.room=? order by q.requested_at
                """,
                id));
      if (owner)
        view.put(
            "pending",
            s.strings("select invited from invitations where room=? and expires>?", id, s.now()));
      load(view, me, new Window(id, (long) view.get("since_id"), closed));
      threads.add(view);
    }
    var invites =
        s.rows(
            """
            select i.room,r.title,i.inviter,i.expires from invitations i join rooms r on r.id=i.room
            where invited=? and expires>? and r.closed=0
            """,
            me,
            s.now());
    return Map.of(
        "self",
        self,
        "threads",
        threads,
        "invites",
        invites,
        "topic",
        live.topic(me),
        "invitationCount",
        schedule.invitationCount(me),
        "calendarAlerts",
        schedule.alerts(me));
  }

  @GetMapping("/threads/{peer}/messages/{requestId}")
  Map<String, Boolean> receipt(@PathVariable String peer, @PathVariable UUID requestId) {
    var me = s.me();
    var w = access(me, peer, false);
    return Map.of(
        "accepted",
        s.exists(
            "posts where channel=? and author=? and request_id=? and id>?",
            w.channel,
            me,
            requestId.toString(),
            w.since));
  }

  @PostMapping("/threads/{peer}/messages")
  long send(@PathVariable String peer, @RequestBody Submission input) {
    return submit(peer, input, false);
  }

  private long submit(String peer, Submission input, boolean files) {
    return submit(peer, input, files, false);
  }

  private long submit(String peer, Submission input, boolean files, boolean forwarded) {
    String me = s.me();
    check(input.body != null, "Message text required.");
    field(input.body, 4000, !files);
    if (input.emojiColor != null) {
      var badge = new Emoji.Symbol(input.body, input.emojiColor).badge();
      input = new Submission(input.requestId, badge.emoji(), input.replyId, badge.color());
    }
    check(input.requestId != null, "Message identity required.");
    boolean group = peer.startsWith("g-");
    if (!group) s.lockPeople(me);
    Window w = access(me, peer, true);
    if (group) s.lockPeople(me);
    var previous =
        s.rows(
            "select id,body,reply_id,emoji_color from posts where channel=? and author=? and"
                + " request_id=?",
            w.channel,
            me,
            input.requestId.toString());
    if (!previous.isEmpty()) {
      check(
          (long) previous.getFirst().get("id") > w.since
              && input.body.equals(s.content.decrypt((String) previous.getFirst().get("body")))
              && Objects.equals(previous.getFirst().get("emoji_color"), input.emojiColor)
              && Objects.equals(previous.getFirst().get("reply_id"), input.replyId),
          "Original submission unavailable.");
      return (long) previous.getFirst().get("id");
    }
    requireMessaging(me, peer, w);
    if (input.replyId != null) available(me, w, input.replyId, false);
    s.update(
        "insert into posts(channel,author,request_id,body,sent_at,reply_id,emoji_color,forwarded)"
            + " values(?,?,?,?,?,?,?,?)",
        w.channel,
        me,
        input.requestId.toString(),
        s.content.encrypt(input.body),
        s.now(),
        input.replyId,
        input.emojiColor,
        forwarded);
    long id =
        ((Number)
                s.one(
                        "select id from posts where channel=? and author=? and request_id=?",
                        w.channel,
                        me,
                        input.requestId.toString())
                    .get("id"))
            .longValue();
    if (group && !forwarded) mentions.save(peer, id, me, input.body);
    broadcast(peer, me);
    return id;
  }

  private Map<String, Object> available(String me, Window w, long id, boolean lock) {
    var row =
        s.one(
            "select p.* from posts p where id=? and channel=? and id>? and not exists(select 1 from"
                + " message_marks m where m.reader=? and m.post_id=p.id and m.hidden)"
                + (lock ? " for update" : ""),
            id,
            w.channel,
            w.since,
            me);
    check(!(boolean) row.get("recalled"), "This message was recalled.");
    return row;
  }

  private void broadcast(String peer, String me) {
    if (peer.startsWith("g-")) groups.broadcast(peer);
    else s.notifyUsers(me, peer);
  }

  @GetMapping("/emoji")
  List<Emoji.Symbol> savedEmoji() {
    return emoji.library(s.me());
  }

  @PostMapping("/emoji")
  void saveEmoji(@RequestBody Emoji.Symbol input) {
    emoji.save(s.me(), input);
  }

  @PostMapping("/emoji/remove")
  void removeEmoji(@RequestBody Emoji.Symbol input) {
    emoji.remove(s.me(), input);
  }

  @PostMapping("/threads/{peer}/messages/{id}/reactions")
  void react(@PathVariable String peer, @PathVariable long id, @RequestBody Emoji.Symbol input) {
    var me = s.me();
    var w = access(me, peer, true);
    requireMessaging(me, peer, w);
    available(me, w, id, true);
    emoji.toggle(id, me, input);
    broadcast(peer, me);
  }

  record MessageAction(String action, String body) {}

  @PostMapping("/threads/{peer}/messages/{id}/action")
  void action(@PathVariable String peer, @PathVariable long id, @RequestBody MessageAction input) {
    var me = s.me();
    var w = access(me, peer, true);
    check(input.action != null, "Choose a message action.");
    // Private deletion is also available for recalled messages and archived conversations.
    if (Set.of("delete", "pin", "unpin").contains(input.action)) {
      s.one("select id from posts where id=? and channel=? and id>?", id, w.channel, w.since);
      if (input.action.equals("pin")) {
        available(me, w, id, false);
        check(
            s.db.queryForObject(
                        "select count(*) from message_marks m join posts p on p.id=m.post_id where"
                            + " m.reader=? and p.channel=? and p.id>? and m.pinned and not m.hidden"
                            + " and not p.recalled",
                        Long.class,
                        me,
                        w.channel,
                        w.since)
                    < 100
                || s.exists("message_marks where reader=? and post_id=? and pinned", me, id),
            "Unpin a message first (limit 100).");
      }
      if (!s.exists("message_marks where reader=? and post_id=?", me, id))
        s.update("insert into message_marks(reader,post_id) values(?,?)", me, id);
      if (input.action.equals("delete"))
        s.update(
            "update message_marks set hidden=true,pinned=false where reader=? and post_id=?",
            me,
            id);
      else
        s.update(
            "update message_marks set pinned=? where reader=? and post_id=?",
            input.action.equals("pin"),
            me,
            id);
      s.notifyUsers(me);
      return;
    }
    check(Set.of("edit", "recall").contains(input.action), "Unknown message action.");
    requireMessaging(me, peer, w);
    var row = available(me, w, id, true);
    check(me.equals(row.get("author")), "Only the sender can change this message.");
    check(row.get("meeting_id") == null, "Manage the meeting from its event details.");
    if (input.action.equals("edit")) {
      check(row.get("emoji_color") == null, "Custom emoji cannot be edited.");
      check(input.body != null, "Message text required.");
      field(input.body, 4000, !s.exists("attachments where post_id=?", id));
      if (peer.startsWith("g-")) {
        s.update("delete from post_mentions where post_id=?", id);
        mentions.save(peer, id, me, input.body);
      }
      s.update(
          "update posts set body=?,edited_at=? where id=?",
          s.content.encrypt(input.body),
          s.now(),
          id);
    } else {
      s.update(
          "update posts set body=?,recalled=true,reply_id=null,emoji_color=null where id=?",
          s.content.encrypt(""),
          id);
      s.update("delete from attachments where post_id=?", id);
      s.update("delete from reactions where post_id=?", id);
      s.update("delete from post_mentions where post_id=?", id);
      s.update("update message_marks set pinned=false where post_id=?", id);
    }
    broadcast(peer, me);
  }

  record MessageIds(List<Long> ids) {}

  record BulkAction(List<Long> ids, String action, String body) {}

  @PostMapping("/threads/{peer}/messages/actions")
  void actions(@PathVariable String peer, @RequestBody BulkAction input) {
    check(
        input.ids != null
            && !input.ids.isEmpty()
            && input.ids.size() <= 100
            && !input.ids.contains(null),
        "Choose between 1 and 100 messages.");
    for (long id : new TreeSet<>(input.ids))
      action(peer, id, new MessageAction(input.action, input.body));
  }

  @PostMapping("/threads/{peer}/messages/lookup")
  List<Entry> lookup(@PathVariable String peer, @RequestBody MessageIds input) {
    var me = s.me();
    var w = access(me, peer, false);
    check(
        input.ids != null && input.ids.size() <= 1000 && !input.ids.contains(null),
        "Choose at most 1000 messages.");
    var result = new ArrayList<Map<String, Object>>();
    for (long id : new LinkedHashSet<>(input.ids)) {
      var rows =
          s.rows(
              "select p.*,a.display_name from posts p join accounts a on p.author=a.handle where"
                  + " p.id=? and p.channel=? and p.id>? and not exists(select 1 from message_marks"
                  + " m where m.reader=? and m.post_id=p.id and m.hidden)",
              id,
              w.channel,
              w.since,
              me);
      if (!rows.isEmpty()) result.add(rows.getFirst());
    }
    return entries(result, me, w);
  }

  @PostMapping("/threads/{peer}/messages/upload")
  long upload(
      @PathVariable String peer,
      @RequestParam UUID requestId,
      @RequestParam(defaultValue = "") String body,
      @RequestParam(required = false) Long replyId,
      @RequestParam("files") List<MultipartFile> files)
      throws IOException {
    var me = s.me();
    check(!files.isEmpty() && files.size() <= 100, "Choose between 1 and 100 files.");
    long total = 0;
    for (var file : files) {
      total += file.getSize();
      check(file.getSize() <= 10 * 1024 * 1024, "Each file must be 10 MB or smaller.");
      String name = field(file.getOriginalFilename(), 500, true).replace('\\', '/');
      check(
          !name.startsWith("/")
              && !name.contains(":")
              && Arrays.stream(name.split("/", -1))
                  .noneMatch(part -> part.isBlank() || part.equals("..") || part.equals("."))
              && name.chars().noneMatch(Character::isISOControl),
          "Invalid file path.");
    }
    check(total <= 25 * 1024 * 1024, "Attachments must total 25 MB or less.");
    if (!peer.startsWith("g-")) s.lockPeople(me);
    var w = access(me, peer, true);
    boolean existing =
        s.exists(
            "posts where channel=? and author=? and request_id=?",
            w.channel,
            me,
            requestId.toString());
    long id = submit(peer, new Submission(requestId, body, replyId, null), true);
    var previous = s.rows("select * from attachments where post_id=? order by name,id", id);
    if (existing) {
      var remaining = new ArrayList<>(previous);
      for (var file : files) {
        String name = file.getOriginalFilename().replace('\\', '/');
        String content = Base64.getEncoder().encodeToString(file.getBytes());
        var match =
            remaining.stream()
                .filter(
                    row ->
                        name.equals(row.get("name"))
                            && content.equals(s.content.decrypt((String) row.get("content"))))
                .findFirst();
        check(match.isPresent(), "Original attachments differ. Check the message status.");
        remaining.remove(match.get());
      }
      check(remaining.isEmpty(), "Original attachments differ. Check the message status.");
      return id;
    }
    for (var file : files) {
      String type = Objects.requireNonNullElse(file.getContentType(), "application/octet-stream");
      // Only raster images are previewed. All other types are downloaded as binary files.
      if (!Set.of("image/png", "image/jpeg", "image/gif", "image/webp", "image/avif")
          .contains(type)) type = "application/octet-stream";
      s.update(
          "insert into attachments(id,post_id,name,media_type,size_bytes,content)"
              + " values(?,?,?,?,?,?)",
          UUID.randomUUID().toString(),
          id,
          file.getOriginalFilename().replace('\\', '/'),
          type,
          file.getSize(),
          s.content.encrypt(Base64.getEncoder().encodeToString(file.getBytes())));
    }
    return id;
  }

  @GetMapping("/threads/{peer}/attachments/{id}")
  ResponseEntity<byte[]> download(@PathVariable String peer, @PathVariable UUID id) {
    var me = s.me();
    var w = access(me, peer, false);
    var file = s.one("select * from attachments where id=?", id.toString());
    available(me, w, ((Number) file.get("post_id")).longValue(), false);
    String name = (String) file.get("name");
    name = name.substring(name.lastIndexOf('/') + 1);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType((String) file.get("media_type")))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename(name, StandardCharsets.UTF_8)
                .build()
                .toString())
        .body(Base64.getDecoder().decode(s.content.decrypt((String) file.get("content"))));
  }

  record ForwardInput(UUID requestId, List<Long> ids, List<String> peers) {}

  @PostMapping("/threads/{peer}/messages/forward")
  void forward(@PathVariable String peer, @RequestBody ForwardInput input) {
    var me = s.me();
    check(
        input.requestId != null
            && input.ids != null
            && !input.ids.isEmpty()
            && input.ids.size() <= 100
            && !input.ids.contains(null)
            && input.peers != null
            && !input.peers.isEmpty()
            && input.peers.size() <= 20
            && input.peers.stream()
                .allMatch(destination -> destination != null && !destination.isBlank()),
        "Choose messages and recipients.");
    var source = access(me, peer, true);
    var ids = new TreeSet<>(input.ids);
    for (String destination : new TreeSet<>(input.peers)) {
      for (long id : ids) {
        var original = available(me, source, id, true);
        check(original.get("meeting_id") == null, "Meeting invitations cannot be forwarded.");
        var request =
            UUID.nameUUIDFromBytes(
                (input.requestId + ":" + destination + ":" + id).getBytes(StandardCharsets.UTF_8));
        long next =
            submit(
                destination,
                new Submission(
                    request,
                    s.content.decrypt((String) original.get("body")),
                    null,
                    (String) original.get("emoji_color")),
                s.exists("attachments where post_id=?", id),
                true);
        if (!s.exists("attachments where post_id=?", next))
          for (var file : s.rows("select * from attachments where post_id=?", id))
            s.update(
                "insert into attachments(id,post_id,name,media_type,size_bytes,content)"
                    + " values(?,?,?,?,?,?)",
                UUID.randomUUID().toString(),
                next,
                file.get("name"),
                file.get("media_type"),
                file.get("size_bytes"),
                file.get("content"));
      }
    }
  }

  record MuteInput(Boolean muted) {}

  @PostMapping("/threads/{peer}/mute")
  void mute(@PathVariable String peer, @RequestBody MuteInput input) {
    String me = s.me();
    check(peer.startsWith("g-"), "Choose a group.");
    check(input.muted != null, "Choose whether to mute this group.");
    var w = access(me, peer, true);
    requireMessaging(me, peer, w);
    if (s.update(
            "update participants set muted=? where room=? and member_id=? and ended is null and"
                + " muted<>?",
            input.muted,
            peer,
            me,
            input.muted)
        > 0) s.notifyUsers(me);
  }

  record PinInput(Boolean pinned) {}

  @PostMapping("/threads/{peer}/pin")
  void pin(@PathVariable String peer, @RequestBody PinInput input) {
    var me = s.me();
    check(input.pinned != null, "Choose whether to pin this conversation.");
    var w = access(me, peer, true);
    check(
        peer.startsWith("g-")
            || s.connected(me, peer)
            || s.exists("posts where channel=?", w.channel),
        "Conversation unavailable.");
    long at = input.pinned ? s.now() : 0;
    int changed =
        s.update(
            "update positions set pinned_at=? where reader=? and channel=? and "
                + (input.pinned ? "pinned_at=0" : "pinned_at>0"),
            at,
            me,
            w.channel);
    if (changed == 0) {
      if (!input.pinned || s.exists("positions where reader=? and channel=?", me, w.channel))
        return;
      s.update(
          "insert into positions(reader,channel,seen,pinned_at) values(?,?,0,?)",
          me,
          w.channel,
          at);
    }
    s.notifyUsers(me);
  }

  @PostMapping("/threads/{peer}/read/{id}")
  void read(@PathVariable String peer, @PathVariable long id) {
    String me = s.me();
    var w = access(me, peer, true);
    check(
        id > w.since && s.exists("posts where channel=? and id=?", w.channel, id),
        "Message unavailable.");
    if (s.exists("positions where reader=? and channel=?", me, w.channel)) {
      if (s.update(
              "update positions set seen=? where reader=? and channel=? and seen<?",
              id,
              me,
              w.channel,
              id)
          == 0) return;
    } else s.update("insert into positions(reader,channel,seen) values(?,?,?)", me, w.channel, id);
    if (peer.startsWith("g-")) s.notifyUsers(groups.members(peer).toArray(String[]::new));
    else s.notifyUsers(me);
  }
}
