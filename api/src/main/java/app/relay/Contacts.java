package app.relay;

import static app.relay.Store.*;

import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/contacts")
@Transactional
class Contacts {
  final Store s;

  Contacts(Store s) {
    this.s = s;
  }

  static String first(String me, String peer) {
    return me.compareTo(peer) < 0 ? me : peer;
  }

  static String last(String me, String peer) {
    return me.compareTo(peer) < 0 ? peer : me;
  }

  static String channel(String me, String peer) {
    return first(me, peer) + ":" + last(me, peer);
  }

  String state(String me, String peer, Map<String, Object> link) {
    if (s.exists("blocks where holder=? and peer=?", me, peer)) return "blocked";
    if (link == null) return "none";
    long age = s.now() - (long) link.get("changed");
    boolean mine = me.equals(link.get("actor"));
    return switch ((String) link.get("state")) {
      case "pending" -> age >= 30 * DAY ? "none" : mine ? "sent" : "received";
      case "declined" -> !mine && age < 7 * DAY ? "cooldown" : "none";
      default -> (String) link.get("state");
    };
  }

  @GetMapping
  Object lookup(@RequestParam String handle) {
    String me = s.me();
    check(handle.matches("[A-Za-z0-9_.]{3,30}"), "Enter an exact username.");
    String peer = handle.toLowerCase(Locale.ROOT);
    check(!me.equals(peer), "Choose another person.");
    var profile =
        s.one(
            "select handle,display_name,avatar from accounts where handle=? and deletion=0 and not"
                + " deleted",
            peer);
    var links = s.rows("select * from links where a=? and b=?", first(peer, me), last(peer, me));
    profile.put("state", state(me, peer, links.isEmpty() ? null : links.getFirst()));
    return profile;
  }

  int count(String me) {
    return s.db.queryForObject(
        "select count(*) from links where state='connected' and (a=? or b=?)",
        Integer.class,
        me,
        me);
  }

  @PostMapping("/{peer}/{action}")
  void change(@PathVariable String peer, @PathVariable String action) {
    String me = s.me();
    check(!me.equals(peer), "Choose a different person.");
    if (Set.of("remove", "block", "unblock", "cancel", "decline").contains(action))
      s.lockPeople(me);
    else s.lockPeople(me, peer);
    String a = first(me, peer), b = last(me, peer);
    if (!s.exists("links where a=? and b=?", a, b)) {
      check(action.equals("request") || action.equals("block"), "No request found.");
      s.active(peer);
      s.update("insert into links(a,b) values (?,?)", a, b);
    }
    var link = s.one("select * from links where a=? and b=? for update", a, b);
    String view = state(me, peer, link);
    if (action.equals("request") && view.equals("sent")
        || action.equals("accept") && view.equals("connected")) return;
    String next =
        switch (action) {
          case "request" -> view.equals("none") && !s.blocked(me, peer) ? "pending" : null;
          case "accept" -> {
            check(count(me) < 1000 && count(peer) < 1000, "Contact limit reached.");
            yield view.equals("received") && !s.blocked(me, peer) ? "connected" : null;
          }
          case "decline" -> view.equals("received") ? "declined" : null;
          case "cancel" -> view.equals("sent") ? "none" : null;
          case "remove" -> view.equals("connected") ? "none" : null;
          case "block" -> {
            if (!view.equals("blocked")) s.update("insert into blocks values(?,?)", me, peer);
            yield "none";
          }
          case "unblock" -> {
            check(
                s.update("delete from blocks where holder=? and peer=?", me, peer) == 1,
                "No block found.");
            yield "none";
          }
          default -> null;
        };
    check(next != null, "Action unavailable. Refresh the contact.");
    s.update(
        "update links set state=?,actor=?,changed=? where a=? and b=?", next, me, s.now(), a, b);
    if (next.equals("none"))
      s.update(
          "delete from invitations where (inviter=? and invited=?) or (inviter=? and invited=?)",
          a,
          b,
          b,
          a);
    s.notifyUsers(me, peer);
  }
}
