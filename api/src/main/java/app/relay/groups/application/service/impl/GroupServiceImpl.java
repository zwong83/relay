package app.relay.groups.application.service.impl;

import static app.relay.shared.domain.Keys.randomKey;
import static app.relay.shared.domain.Rules.DAY;
import static app.relay.shared.domain.Rules.check;
import static app.relay.shared.domain.Rules.field;

import app.relay.access.application.service.AccessService;
import app.relay.groups.application.service.GroupService;
import app.relay.groups.domain.repository.GroupRepository;
import app.relay.shared.application.Thumbnails;
import app.relay.shared.application.Upload;
import app.relay.updates.api.LiveUpdates;
import java.io.IOException;
import java.time.Clock;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class GroupServiceImpl implements GroupService {
  private final GroupRepository repository;
  private final Clock clock;
  private final LiveUpdates live;

  private final AccessService access;

  public GroupServiceImpl(
      GroupRepository repository, Clock clock, LiveUpdates live, AccessService access) {
    this.repository = repository;
    this.clock = clock;
    this.live = live;
    this.access = access;
  }

  @Override
  public Object create(Map<String, String> fields) {
    var me = access.me();
    access.lockPeople(me);
    String id = "g-" + UUID.randomUUID();
    repository.createRoom(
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
    repository.removeRequest(id, member);
    repository.removeInvitation(id, member);
    repository.joinRoom(id, member);
  }

  private String visibility(String value) {
    check("private".equals(value) || "public".equals(value), "Choose private or public.");
    return value;
  }

  @Override
  public void picture(String id, Upload file) throws IOException {
    String me = access.me();
    check(repository.isOwner(id, me), "Only the owner of an active group can change its photo.");
    String image = Thumbnails.thumbnail(file);
    check(
        repository.setAvatar(image, id, me) == 1,
        "Only the owner of an active group can change its photo.");
    broadcast(id);
  }

  @Override
  public Object share(String id) {
    String me = access.me();
    var room = repository.lockShareKey(id);
    check(member(id, me), "You no longer have access.");
    String key = (String) room.get("share_key");
    if (key == null) {
      key = randomKey();
      repository.setShareKey(key, id);
    }
    return Map.of("key", key);
  }

  @Override
  public Object preview(String key) {
    String me = access.me();
    var room = repository.preview(key);
    String id = (String) room.get("id");
    check(
        member(id, me) || !access.blocked(me, (String) room.get("owner_id")), "Group unavailable.");
    room.remove("owner_id");
    room.put("count", members(id).size());
    room.put("requested", repository.hasRequest(id, me));
    return room;
  }

  @Override
  public Object enter(String key) {
    String me = access.me();
    var room = repository.lockSharedRoom(key);
    String id = (String) room.get("id"), owner = (String) room.get("owner_id");
    if (member(id, me)) return Map.of("joined", true, "id", id);
    access.lockPeople(me, owner);
    check(!access.blocked(me, owner), "Group unavailable.");
    boolean direct = "public".equals(room.get("visibility"));
    if (direct) join(id, me);
    else if (!repository.hasRequest(id, me)) {
      check(members(id).size() < 100, "This group is full.");
      repository.requestAccess(id, me, clock.millis());
    }
    broadcast(id, me);
    return Map.of("joined", direct, "id", id);
  }

  @Override
  public List<String> members(String id) {
    return repository.members(id);
  }

  @Override
  public boolean member(String id, String who) {
    return repository.isMember(id, who);
  }

  @Override
  public void broadcast(String id, String... extra) {
    var affected = new HashSet<>(members(id));
    affected.addAll(Arrays.asList(extra));
    affected.addAll(repository.invitees(id));
    live.notifyUsers(affected.toArray(String[]::new));
  }

  @Override
  public void transfer(String id, String target) {
    check(member(id, target), "The successor must still be a member.");
    access.active(target);
    broadcast(id);
    repository.transferOwnership(target, id);
    repository.clearAdmin(id, target);
    repository.clearInvitations(id);
  }

  @Override
  public void act(String id, String action, Map<String, String> fields) {
    String me = access.me(), target = fields.getOrDefault("target", me);
    var room = repository.lockRoom(id);
    String owner = (String) room.get("owner_id");
    boolean mine = me.equals(owner);
    if (action.equals("accept") || action.equals("decline")) {
      access.lockPeople(me, owner);
      check(
          repository.consumeInvitation(id, me, clock.millis(), owner) == 1,
          "Invitation unavailable.");
      if (action.equals("accept")) {
        check(
            !member(id, me) && access.connected(owner, me) && !access.blocked(owner, me),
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
      check(mine || repository.isAdmin(id, me), "Only the owner or an admin can review requests.");
    if (action.equals("approve")) access.lockPeople(me, owner, target);
    else if (Set.of("invite", "offer", "promote").contains(action)) access.lockPeople(me, target);
    else access.lockPeople(me);
    switch (action) {
      case "edit" ->
          repository.updateProfile(
              field(fields.get("title"), 80, true),
              field(fields.get("description"), 500, false),
              visibility(fields.getOrDefault("visibility", (String) room.get("visibility"))),
              id);
      case "remove-picture" -> repository.clearAvatar(id);
      case "reset-link" -> repository.resetShareKey(id);
      case "promote", "demote" -> {
        boolean promote = action.equals("promote");
        check(!target.equals(owner) && member(id, target), "Choose another current member.");
        if (promote)
          check(repository.admins(id).size() < 3, "A group can have up to three admins.");
        repository.setAdmin(promote, id, target);
      }
      case "approve", "reject" -> {
        check(repository.removeRequest(id, target) == 1, "This request has already been handled.");
        if (action.equals("approve")) {
          check(!access.blocked(owner, target), "This account is unavailable.");
          join(id, target);
        }
      }
      case "invite" -> {
        check(
            !member(id, target) && access.connected(me, target) && !access.blocked(me, target),
            "Invite a current contact.");
        repository.expireInvitation(id, target, clock.millis());
        if (!repository.hasInvitation(id, target))
          repository.invite(id, target, me, clock.millis() + 7 * DAY);
      }
      case "offer" -> {
        check(!me.equals(target) && member(id, target), "Choose another member.");
        repository.setSuccessor(target, id);
      }
      case "take", "refuse" -> {
        check(me.equals(room.get("successor")), "This offer is no longer available.");
        if (action.equals("take")) transfer(id, me);
        else repository.clearSuccessor(id);
      }
      case "leave", "remove" -> {
        if (action.equals("leave")) {
          target = me;
          check(!mine || members(id).size() == 1, "Transfer ownership before leaving.");
        } else check(!target.equals(me), "Choose a different member.");
        check(
            repository.endMembership(clock.millis(), id, target) == 1, "Member no longer present.");
        repository.removeSuccessor(id, target);
        repository.deletePosition(target, id);
        if (mine && target.equals(me)) close(id);
      }
      case "close" -> close(id);
      default -> check(false, "Unknown group action.");
    }
    broadcast(id, me, target);
  }

  void close(String id) {
    broadcast(id);
    repository.closeRoom(clock.millis(), id);
    repository.clearInvitations(id);
    repository.clearRequests(id);
  }
}
