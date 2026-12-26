package app.relay;

import static app.relay.Contacts.*;
import static app.relay.Store.*;

import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@Transactional
class Chat {
  private final Store s;
  private final LiveUpdates live;
  private final Groups groups;
  private final Contacts contacts;
  private final TypingPresence typing;

  Chat(Store s, LiveUpdates live, Groups groups, Contacts contacts, TypingPresence typing) {
    this.s = s;
    this.live = live;
    this.groups = groups;
    this.contacts = contacts;
    this.typing = typing;
  }

  record Entry(long id, String author, String name, UUID requestId, String body, long time) {}

  record Window(String channel, long since, boolean closed) {}

  record Submission(UUID requestId, String body) {}

  record TypingInput(UUID clientId, Boolean active) {}

  record Typist(String handle, String name, long ttl) {}

  private Window typingAccess(String me, String peer) {
    var w = access(me, peer, false);
    check(!w.closed, "This group is archived.");
    if (!peer.startsWith("g-")) {
      s.active(peer);
      check(s.connected(me, peer) && !s.blocked(me, peer), "Messaging unavailable.");
    }
    return w;
  }

  @PostMapping("/threads/{peer}/typing")
  void typing(@PathVariable String peer, @RequestBody TypingInput input) {
    var me = s.me();
    var w = typingAccess(me, peer);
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
    var w = typingAccess(me, peer);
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

  List<Entry> page(Window w, long before) {
    var rows =
        s.db.query(
            """
            select p.*,a.display_name from posts p join accounts a on p.author=a.handle
            where channel=? and id>? and id<? order by id desc limit 50
            """,
            (r, i) ->
                new Entry(
                    r.getLong("id"),
                    r.getString("author"),
                    r.getString("display_name"),
                    UUID.fromString(r.getString("request_id")),
                    s.content.decrypt(r.getString("body")),
                    r.getLong("sent_at")),
            w.channel,
            w.since,
            before);
    Collections.reverse(rows);
    return rows;
  }

  @GetMapping("/threads/{peer}")
  List<Entry> older(@PathVariable String peer, @RequestParam long before) {
    return page(access(s.me(), peer, false), before);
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
    var messages = page(w, Long.MAX_VALUE);
    view.put("seen", seen);
    view.put("messages", messages);
    view.put(
        "unread",
        s.db.queryForObject(
            "select count(*) from posts where channel=? and id>? and author<>?",
            Long.class,
            w.channel,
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
select handle,email,display_name,bio,avatar,reviewer,suspended_until,sanction,reason from accounts where handle=?
""",
            me);
    if ((long) self.get("suspended_until") > s.now())
      return Map.of("self", self, "restricted", true);
    var threads = new ArrayList<Map<String, Object>>();
    var profiles =
        s.rows(
            """
            select l.*,p.handle,p.display_name,p.avatar,p.bio from links l join accounts p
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
      view.put("avatar", p.get("avatar"));
      view.put("description", p.get("bio"));
      load(view, me, w);
      threads.add(view);
    }
    for (var view :
        s.rows(
            """
select r.id as peer,r.title,r.description,r.closed,r.owner_id,r.successor,p.since_id,p.period_id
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
select a.handle,a.display_name from participants p join accounts a on a.handle=p.member_id
where p.room=? and p.ended is null order by a.handle
""",
              id));
      if (me.equals(view.get("owner_id")))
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
    return Map.of("self", self, "threads", threads, "invites", invites, "topic", live.topic(me));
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
  void send(@PathVariable String peer, @RequestBody Submission input) {
    String me = s.me();
    field(input.body, 4000, true);
    check(input.requestId != null, "Message identity required.");
    boolean group = peer.startsWith("g-");
    if (!group) s.lockPeople(me);
    Window w = access(me, peer, true);
    if (group) s.lockPeople(me);
    var previous =
        s.rows(
            "select id,body from posts where channel=? and author=? and request_id=?",
            w.channel,
            me,
            input.requestId.toString());
    if (!previous.isEmpty()) {
      check(
          (long) previous.getFirst().get("id") > w.since
              && input.body.equals(s.content.decrypt((String) previous.getFirst().get("body"))),
          "Original submission unavailable.");
      return;
    }
    check(!w.closed, "This group is archived.");
    if (!group) {
      s.active(peer);
      check(s.connected(me, peer) && !s.blocked(me, peer), "Messaging unavailable.");
    }
    s.update(
        "insert into posts(channel,author,request_id,body,sent_at) values(?,?,?,?,?)",
        w.channel,
        me,
        input.requestId.toString(),
        s.content.encrypt(input.body),
        s.now());
    if (group) groups.broadcast(peer);
    else s.notifyUsers(me, peer);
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
      if (!input.pinned || s.exists("positions where reader=? and channel=?", me, w.channel)) return;
      s.update(
          "insert into positions(reader,channel,seen,pinned_at) values(?,?,0,?)", me, w.channel, at);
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
    s.notifyUsers(me);
  }
}
