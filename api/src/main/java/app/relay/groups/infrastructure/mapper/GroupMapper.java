package app.relay.groups.infrastructure.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface GroupMapper {

  int createRoom(
      @Param("id") String id,
      @Param("title") String title,
      @Param("description") String description,
      @Param("owner") String owner,
      @Param("visibility") String visibility);

  int removeRequest(@Param("room") String room, @Param("applicant") String applicant);

  int removeInvitation(@Param("room") String room, @Param("invited") String invited);

  int joinRoom(@Param("room") String room, @Param("member") String member);

  boolean isOwner(@Param("room") String room, @Param("owner") String owner);

  int setAvatar(
      @Param("image") String image, @Param("room") String room, @Param("owner") String owner);

  List<Map<String, Object>> lockShareKey(@Param("room") String room);

  int setShareKey(@Param("key") String key, @Param("room") String room);

  List<Map<String, Object>> preview(@Param("key") String key);

  boolean hasRequest(@Param("room") String room, @Param("applicant") String applicant);

  List<Map<String, Object>> lockSharedRoom(@Param("key") String key);

  int requestAccess(
      @Param("room") String room, @Param("applicant") String applicant, @Param("now") long now);

  List<String> members(@Param("room") String room);

  boolean isMember(@Param("room") String room, @Param("member") String member);

  List<String> invitees(@Param("room") String room);

  int transferOwnership(@Param("owner") String owner, @Param("room") String room);

  int clearAdmin(@Param("room") String room, @Param("member") String member);

  int clearInvitations(@Param("room") String room);

  List<Map<String, Object>> lockRoom(@Param("room") String room);

  int consumeInvitation(
      @Param("room") String room,
      @Param("invited") String invited,
      @Param("now") long now,
      @Param("inviter") String inviter);

  boolean isAdmin(@Param("room") String room, @Param("member") String member);

  int updateProfile(
      @Param("title") String title,
      @Param("description") String description,
      @Param("visibility") String visibility,
      @Param("room") String room);

  int clearAvatar(@Param("room") String room);

  int resetShareKey(@Param("room") String room);

  List<String> admins(@Param("room") String room);

  int setAdmin(
      @Param("promote") boolean promote,
      @Param("room") String room,
      @Param("member") String member);

  int expireInvitation(
      @Param("room") String room, @Param("invited") String invited, @Param("now") long now);

  boolean hasInvitation(@Param("room") String room, @Param("invited") String invited);

  int invite(
      @Param("room") String room,
      @Param("invited") String invited,
      @Param("inviter") String inviter,
      @Param("expires") long expires);

  int setSuccessor(@Param("successor") String successor, @Param("room") String room);

  int clearSuccessor(@Param("room") String room);

  int endMembership(
      @Param("now") long now, @Param("room") String room, @Param("member") String member);

  int removeSuccessor(@Param("room") String room, @Param("successor") String successor);

  int deletePosition(@Param("reader") String reader, @Param("room") String room);

  int closeRoom(@Param("now") long now, @Param("room") String room);

  int clearRequests(@Param("room") String room);
}
