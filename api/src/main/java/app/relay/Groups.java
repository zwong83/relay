package app.relay;

import static app.relay.Store.*;

import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/groups")
@Transactional
class Groups {
  final Store s;

  Groups(Store s) {
    this.s = s;
  }

  @PostMapping
  Object create(@RequestBody Map<String, String> fields) {
    var me = s.me();
    s.lockPeople(me);
    String id = "g-" + UUID.randomUUID();
    s.update(
        "insert into rooms(id,title,description,owner_id) values(?,?,?,?)",
        id,
        field(fields.get("title"), 80, true),
        field(fields.get("description"), 500, false),
        me);
    join(id, me);
    broadcast(id, me);
    return Map.of("id", id);
  }

  void join(String id, String member) {
    s.update(
        """
        insert into participants(room,member_id,since_id)
        values(?,?,(select coalesce(max(id),0) from posts where channel=?))
        """,
        id,
        member,
        id);
  }

  List<String> members(String id) {
    return s.strings("select member_id from participants where room=? and ended is null", id);
  }

  boolean member(String id, String who) {
    return s.exists("participants where room=? and member_id=? and ended is null", id, who);
  }

  void broadcast(String id, String... extra) {
    var affected = new HashSet<>(members(id));
    affected.addAll(Arrays.asList(extra));
    affected.addAll(s.strings("select invited from invitations where room=?", id));
    s.notifyUsers(affected.toArray(String[]::new));
  }

  void transfer(String id, String target) {
    check(member(id, target), "The successor must still be a member.");
    s.active(target);
    broadcast(id);
    s.update("update rooms set owner_id=?,successor=null where id=?", target, id);
    s.update("delete from invitations where room=?", id);
  }

  @PostMapping("/{id}/{action}")
  void act(
      @PathVariable String id,
      @PathVariable String action,
      @RequestBody Map<String, String> fields) {
    String me = s.me(), target = fields.getOrDefault("target", me);
    var room = s.one("select * from rooms where id=? and closed=0 for update", id);
    String owner = (String) room.get("owner_id");
    boolean mine = me.equals(owner);
    if (action.equals("accept") || action.equals("decline")) {
      s.lockPeople(me, owner);
      check(
          s.update(
                  "delete from invitations where room=? and invited=? and expires>? and inviter=?",
                  id,
                  me,
                  s.now(),
                  owner)
              == 1,
          "Invitation unavailable.");
      if (action.equals("accept")) {
        check(
            !member(id, me) && s.connected(owner, me) && !s.blocked(owner, me),
            "Invitation no longer valid.");
        check(members(id).size() < 100, "This group is full.");
        join(id, me);
      }
      broadcast(id, me);
      return;
    }

    check(member(id, me), "You no longer have access.");
    if (Set.of("edit", "invite", "remove", "offer", "close").contains(action))
      check(mine, "Only the group owner can do that.");
    if (Set.of("invite", "offer").contains(action)) s.lockPeople(me, target);
    else s.lockPeople(me);
    switch (action) {
      case "edit" ->
          s.update(
              "update rooms set title=?,description=? where id=?",
              field(fields.get("title"), 80, true),
              field(fields.get("description"), 500, false),
              id);
      case "invite" -> {
        check(
            !member(id, target) && s.connected(me, target) && !s.blocked(me, target),
            "Invite a current contact.");
        s.update(
            "delete from invitations where room=? and invited=? and expires<=?",
            id,
            target,
            s.now());
        if (!s.exists("invitations where room=? and invited=?", id, target))
          s.update("insert into invitations values(?,?,?,?)", id, target, me, s.now() + 7 * DAY);
      }
      case "offer" -> {
        check(!me.equals(target) && member(id, target), "Choose another member.");
        s.update("update rooms set successor=? where id=?", target, id);
      }
      case "take", "refuse" -> {
        check(me.equals(room.get("successor")), "This offer is no longer available.");
        if (action.equals("take")) transfer(id, me);
        else s.update("update rooms set successor=null where id=?", id);
      }
      case "leave", "remove" -> {
        if (action.equals("leave")) {
          target = me;
          check(!mine || members(id).size() == 1, "Transfer ownership before leaving.");
        } else check(!target.equals(me), "Choose a different member.");
        check(
            s.update(
                    "update participants set ended=? where room=? and member_id=? and ended is"
                        + " null",
                    s.now(),
                    id,
                    target)
                == 1,
            "Member no longer present.");
        s.update("update rooms set successor=null where id=? and successor=?", id, target);
        s.update("delete from positions where reader=? and channel=?", target, id);
        if (mine && target.equals(me)) close(id);
      }
      case "close" -> close(id);
      default -> check(false, "Unknown group action.");
    }
    broadcast(id, me, target);
  }

  void close(String id) {
    broadcast(id);
    s.update("update rooms set closed=?,successor=null where id=?", s.now(), id);
    s.update("delete from invitations where room=?", id);
  }
}
