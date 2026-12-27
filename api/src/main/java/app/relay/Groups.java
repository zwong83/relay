package app.relay;

import static app.relay.Store.*;

import java.io.IOException;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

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
        "insert into rooms(id,title,description,owner_id,visibility) values(?,?,?,?,?)",
        id,
        field(fields.get("title"), 80, true),
        field(fields.get("description"), 500, false),
        me,
        visibility(fields.getOrDefault("visibility", "private")));
    join(id, me);
    broadcast(id, me);
    return Map.of("id", id);
  }

  void join(String id, String member) {
    check(!member(id, member), "Already a member.");
    check(members(id).size() < 100, "This group is full.");
    s.update("delete from join_requests where room=? and applicant=?", id, member);
    s.update("delete from invitations where room=? and invited=?", id, member);
    s.update(
        """
        insert into participants(room,member_id,since_id)
        values(?,?,(select coalesce(max(id),0) from posts where channel=?))
        """,
        id,
        member,
        id);
  }

  private String visibility(String value) {
    check("private".equals(value) || "public".equals(value), "Choose private or public.");
    return value;
  }

  @PostMapping("/{id}/picture")
  void picture(@PathVariable String id, @RequestParam MultipartFile file) throws IOException {
    String me = s.me();
    check(
        s.exists("rooms where id=? and owner_id=? and closed=0", id, me),
        "Only the owner of an active group can change its photo.");
    String image = Identity.thumbnail(file);
    check(
        s.update("update rooms set avatar=? where id=? and owner_id=? and closed=0", image, id, me)
            == 1,
        "Only the owner of an active group can change its photo.");
    broadcast(id);
  }

  @PostMapping("/{id}/share")
  Object share(@PathVariable String id) {
    String me = s.me();
    var room = s.one("select share_key from rooms where id=? and closed=0 for update", id);
    check(member(id, me), "You no longer have access.");
    String key = (String) room.get("share_key");
    if (key == null) {
      key = randomKey();
      s.update("update rooms set share_key=? where id=?", key, id);
    }
    return Map.of("key", key);
  }

  @GetMapping("/access/{key}")
  Object preview(@PathVariable String key) {
    String me = s.me();
    var room =
        s.one(
            "select id,title,description,avatar,visibility,owner_id from rooms"
                + " where share_key=? and closed=0",
            key);
    String id = (String) room.get("id");
    check(member(id, me) || !s.blocked(me, (String) room.get("owner_id")), "Group unavailable.");
    room.remove("owner_id");
    room.put("count", members(id).size());
    room.put("requested", s.exists("join_requests where room=? and applicant=?", id, me));
    return room;
  }

  @PostMapping("/access/{key}")
  Object enter(@PathVariable String key) {
    String me = s.me();
    var room =
        s.one(
            "select id,owner_id,visibility from rooms where share_key=? and closed=0 for update",
            key);
    String id = (String) room.get("id"), owner = (String) room.get("owner_id");
    if (member(id, me)) return Map.of("joined", true, "id", id);
    s.lockPeople(me, owner);
    check(!s.blocked(me, owner), "Group unavailable.");
    boolean direct = "public".equals(room.get("visibility"));
    if (direct) join(id, me);
    else if (!s.exists("join_requests where room=? and applicant=?", id, me)) {
      check(members(id).size() < 100, "This group is full.");
      s.update("insert into join_requests values(?,?,?)", id, me, s.now());
    }
    broadcast(id, me);
    return Map.of("joined", direct, "id", id);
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
    s.update("update participants set is_admin=false where room=? and member_id=?", id, target);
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
        join(id, me);
      }
      broadcast(id, me);
      return;
    }

    check(member(id, me), "You no longer have access.");
    if (Set.of(
            "edit",
            "invite",
            "remove",
            "offer",
            "close",
            "promote",
            "demote",
            "reset-link",
            "remove-picture")
        .contains(action)) check(mine, "Only the group owner can do that.");
    if (Set.of("approve", "reject").contains(action))
      check(
          mine
              || s.exists(
                  "participants where room=? and member_id=? and ended is null and is_admin",
                  id,
                  me),
          "Only the owner or an admin can review requests.");
    if (action.equals("approve")) s.lockPeople(me, owner, target);
    else if (Set.of("invite", "offer", "promote").contains(action)) s.lockPeople(me, target);
    else s.lockPeople(me);
    switch (action) {
      case "edit" ->
          s.update(
              "update rooms set title=?,description=?,visibility=? where id=?",
              field(fields.get("title"), 80, true),
              field(fields.get("description"), 500, false),
              visibility(fields.getOrDefault("visibility", (String) room.get("visibility"))),
              id);
      case "remove-picture" -> s.update("update rooms set avatar='' where id=?", id);
      case "reset-link" -> s.update("update rooms set share_key=null where id=?", id);
      case "promote", "demote" -> {
        boolean promote = action.equals("promote");
        check(!target.equals(owner) && member(id, target), "Choose another current member.");
        if (promote)
          check(
              s.strings(
                          "select member_id from participants where room=? and ended is null and"
                              + " is_admin",
                          id)
                      .size()
                  < 3,
              "A group can have up to three admins.");
        s.update(
            "update participants set is_admin=? where room=? and member_id=? and ended is null",
            promote,
            id,
            target);
      }
      case "approve", "reject" -> {
        check(
            s.update("delete from join_requests where room=? and applicant=?", id, target) == 1,
            "This request has already been handled.");
        if (action.equals("approve")) {
          check(!s.blocked(owner, target), "This account is unavailable.");
          join(id, target);
        }
      }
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
    s.update("delete from join_requests where room=?", id);
  }
}
