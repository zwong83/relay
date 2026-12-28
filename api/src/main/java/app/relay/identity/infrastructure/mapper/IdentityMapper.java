package app.relay.identity.infrastructure.mapper;

import app.relay.identity.model.record.LoginRecord;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface IdentityMapper {

  List<String> lockCredentials(@Param("handle") String handle);

  boolean hasAdmission(@Param("email") String email);

  int admit(@Param("email") String email);

  boolean emailTaken(@Param("email") String email);

  boolean registered(@Param("email") String email);

  int register(
      @Param("handle") String handle,
      @Param("email") String email,
      @Param("displayName") String displayName,
      @Param("secret") String secret,
      @Param("reviewer") boolean reviewer,
      @Param("created") long created);

  int consumeAdmission(@Param("email") String email);

  List<LoginRecord> lockLogin(@Param("login") String login);

  int clearInvalidDevices(
      @Param("handle") String handle,
      @Param("cutoff") long cutoff,
      @Param("limited") boolean limited);

  int clearBrowserSession(@Param("token") String token, @Param("handle") String handle);

  int replaceDevice(@Param("handle") String handle, @Param("id") String id);

  int createDevice(
      @Param("id") String id,
      @Param("handle") String handle,
      @Param("token") String token,
      @Param("label") String label,
      @Param("now") long now,
      @Param("limited") boolean limited);

  List<Map<String, Object>> devices(@Param("token") String token, @Param("handle") String handle);

  int removeDevice(@Param("id") String id, @Param("handle") String handle);

  List<String> sessionOwners(@Param("token") String token);

  int logout(@Param("token") String token);

  List<String> lockByEmail(@Param("email") String email);

  int changePassword(@Param("secret") String secret, @Param("handle") String handle);

  int clearProofs(@Param("handle") String handle);

  int clearRecovery(@Param("handle") String handle);

  int changeEmail(@Param("email") String email, @Param("handle") String handle);

  int updateProfile(
      @Param("displayName") String displayName,
      @Param("bio") String bio,
      @Param("handle") String handle);

  int setStatus(@Param("status") String status, @Param("handle") String handle);

  List<String> statusRecipients(@Param("handle") String handle, @Param("cutoff") long cutoff);

  int setAvatar(@Param("avatar") String avatar, @Param("handle") String handle);

  boolean ownsActiveRoom(@Param("handle") String handle);

  int scheduleDeletion(@Param("expires") long expires, @Param("handle") String handle);

  int clearProposals(@Param("handle") String handle);

  int restore(@Param("email") String email, @Param("now") long now);
}
