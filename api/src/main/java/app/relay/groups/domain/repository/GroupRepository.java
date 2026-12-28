package app.relay.groups.domain.repository;

import java.util.List;
import java.util.Map;

public interface GroupRepository {

  int createRoom(String id, String title, String description, String owner, String visibility);

  int removeRequest(String room, String applicant);

  int removeInvitation(String room, String invited);

  int joinRoom(String room, String member);

  boolean isOwner(String room, String owner);

  int setAvatar(String image, String room, String owner);

  Map<String, Object> lockShareKey(String room);

  int setShareKey(String key, String room);

  Map<String, Object> preview(String key);

  boolean hasRequest(String room, String applicant);

  Map<String, Object> lockSharedRoom(String key);

  int requestAccess(String room, String applicant, long now);

  List<String> members(String room);

  boolean isMember(String room, String member);

  List<String> invitees(String room);

  int transferOwnership(String owner, String room);

  int clearAdmin(String room, String member);

  int clearInvitations(String room);

  Map<String, Object> lockRoom(String room);

  int consumeInvitation(String room, String invited, long now, String inviter);

  boolean isAdmin(String room, String member);

  int updateProfile(String title, String description, String visibility, String room);

  int clearAvatar(String room);

  int resetShareKey(String room);

  List<String> admins(String room);

  int setAdmin(boolean promote, String room, String member);

  int expireInvitation(String room, String invited, long now);

  boolean hasInvitation(String room, String invited);

  int invite(String room, String invited, String inviter, long expires);

  int setSuccessor(String successor, String room);

  int clearSuccessor(String room);

  int endMembership(long now, String room, String member);

  int removeSuccessor(String room, String successor);

  int deletePosition(String reader, String room);

  int closeRoom(long now, String room);

  int clearRequests(String room);
}
