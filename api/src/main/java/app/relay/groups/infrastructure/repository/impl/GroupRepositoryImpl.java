package app.relay.groups.infrastructure.repository.impl;

import app.relay.groups.domain.repository.GroupRepository;
import app.relay.groups.infrastructure.mapper.GroupMapper;
import app.relay.shared.infrastructure.persistence.RequiredRow;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class GroupRepositoryImpl implements GroupRepository {
  private final GroupMapper mapper;

  public GroupRepositoryImpl(GroupMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public int createRoom(
      String id, String title, String description, String owner, String visibility) {
    return mapper.createRoom(id, title, description, owner, visibility);
  }

  @Override
  public int removeRequest(String room, String applicant) {
    return mapper.removeRequest(room, applicant);
  }

  @Override
  public int removeInvitation(String room, String invited) {
    return mapper.removeInvitation(room, invited);
  }

  @Override
  public int joinRoom(String room, String member) {
    return mapper.joinRoom(room, member);
  }

  @Override
  public boolean isOwner(String room, String owner) {
    return mapper.isOwner(room, owner);
  }

  @Override
  public int setAvatar(String image, String room, String owner) {
    return mapper.setAvatar(image, room, owner);
  }

  @Override
  public Map<String, Object> lockShareKey(String room) {
    return RequiredRow.single(mapper.lockShareKey(room));
  }

  @Override
  public int setShareKey(String key, String room) {
    return mapper.setShareKey(key, room);
  }

  @Override
  public Map<String, Object> preview(String key) {
    return RequiredRow.single(mapper.preview(key));
  }

  @Override
  public boolean hasRequest(String room, String applicant) {
    return mapper.hasRequest(room, applicant);
  }

  @Override
  public Map<String, Object> lockSharedRoom(String key) {
    return RequiredRow.single(mapper.lockSharedRoom(key));
  }

  @Override
  public int requestAccess(String room, String applicant, long now) {
    return mapper.requestAccess(room, applicant, now);
  }

  @Override
  public List<String> members(String room) {
    return mapper.members(room);
  }

  @Override
  public boolean isMember(String room, String member) {
    return mapper.isMember(room, member);
  }

  @Override
  public List<String> invitees(String room) {
    return mapper.invitees(room);
  }

  @Override
  public int transferOwnership(String owner, String room) {
    return mapper.transferOwnership(owner, room);
  }

  @Override
  public int clearAdmin(String room, String member) {
    return mapper.clearAdmin(room, member);
  }

  @Override
  public int clearInvitations(String room) {
    return mapper.clearInvitations(room);
  }

  @Override
  public Map<String, Object> lockRoom(String room) {
    return RequiredRow.single(mapper.lockRoom(room));
  }

  @Override
  public int consumeInvitation(String room, String invited, long now, String inviter) {
    return mapper.consumeInvitation(room, invited, now, inviter);
  }

  @Override
  public boolean isAdmin(String room, String member) {
    return mapper.isAdmin(room, member);
  }

  @Override
  public int updateProfile(String title, String description, String visibility, String room) {
    return mapper.updateProfile(title, description, visibility, room);
  }

  @Override
  public int clearAvatar(String room) {
    return mapper.clearAvatar(room);
  }

  @Override
  public int resetShareKey(String room) {
    return mapper.resetShareKey(room);
  }

  @Override
  public List<String> admins(String room) {
    return mapper.admins(room);
  }

  @Override
  public int setAdmin(boolean promote, String room, String member) {
    return mapper.setAdmin(promote, room, member);
  }

  @Override
  public int expireInvitation(String room, String invited, long now) {
    return mapper.expireInvitation(room, invited, now);
  }

  @Override
  public boolean hasInvitation(String room, String invited) {
    return mapper.hasInvitation(room, invited);
  }

  @Override
  public int invite(String room, String invited, String inviter, long expires) {
    return mapper.invite(room, invited, inviter, expires);
  }

  @Override
  public int setSuccessor(String successor, String room) {
    return mapper.setSuccessor(successor, room);
  }

  @Override
  public int clearSuccessor(String room) {
    return mapper.clearSuccessor(room);
  }

  @Override
  public int endMembership(long now, String room, String member) {
    return mapper.endMembership(now, room, member);
  }

  @Override
  public int removeSuccessor(String room, String successor) {
    return mapper.removeSuccessor(room, successor);
  }

  @Override
  public int deletePosition(String reader, String room) {
    return mapper.deletePosition(reader, room);
  }

  @Override
  public int closeRoom(long now, String room) {
    return mapper.closeRoom(now, room);
  }

  @Override
  public int clearRequests(String room) {
    return mapper.clearRequests(room);
  }
}
