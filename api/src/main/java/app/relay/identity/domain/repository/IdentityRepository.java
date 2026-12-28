package app.relay.identity.domain.repository;

import app.relay.identity.model.record.LoginRecord;
import java.util.List;
import java.util.Map;

public interface IdentityRepository {

  String lockCredentials(String handle);

  boolean hasAdmission(String email);

  int admit(String email);

  boolean emailTaken(String email);

  boolean registered(String email);

  int register(
      String handle,
      String email,
      String displayName,
      String secret,
      boolean reviewer,
      long created);

  int consumeAdmission(String email);

  List<LoginRecord> lockLogin(String login);

  int clearInvalidDevices(String handle, long cutoff, boolean limited);

  int clearBrowserSession(String token, String handle);

  int replaceDevice(String handle, String id);

  int createDevice(String id, String handle, String token, String label, long now, boolean limited);

  List<Map<String, Object>> devices(String token, String handle);

  int removeDevice(String id, String handle);

  List<String> sessionOwners(String token);

  int logout(String token);

  String lockByEmail(String email);

  int changePassword(String secret, String handle);

  int clearProofs(String handle);

  int clearRecovery(String handle);

  int changeEmail(String email, String handle);

  int updateProfile(String displayName, String bio, String handle);

  int setStatus(String status, String handle);

  List<String> statusRecipients(String handle, long cutoff);

  int setAvatar(String avatar, String handle);

  boolean ownsActiveRoom(String handle);

  int scheduleDeletion(long expires, String handle);

  int clearProposals(String handle);

  int restore(String email, long now);
}
