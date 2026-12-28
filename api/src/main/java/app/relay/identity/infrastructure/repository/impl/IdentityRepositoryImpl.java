package app.relay.identity.infrastructure.repository.impl;

import app.relay.identity.domain.repository.IdentityRepository;
import app.relay.identity.infrastructure.mapper.IdentityMapper;
import app.relay.identity.model.record.LoginRecord;
import app.relay.shared.infrastructure.persistence.RequiredRow;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class IdentityRepositoryImpl implements IdentityRepository {
  private final IdentityMapper mapper;

  public IdentityRepositoryImpl(IdentityMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public String lockCredentials(String handle) {
    return RequiredRow.single(mapper.lockCredentials(handle));
  }

  @Override
  public boolean hasAdmission(String email) {
    return mapper.hasAdmission(email);
  }

  @Override
  public int admit(String email) {
    return mapper.admit(email);
  }

  @Override
  public boolean emailTaken(String email) {
    return mapper.emailTaken(email);
  }

  @Override
  public boolean registered(String email) {
    return mapper.registered(email);
  }

  @Override
  public int register(
      String handle,
      String email,
      String displayName,
      String secret,
      boolean reviewer,
      long created) {
    return mapper.register(handle, email, displayName, secret, reviewer, created);
  }

  @Override
  public int consumeAdmission(String email) {
    return mapper.consumeAdmission(email);
  }

  @Override
  public List<LoginRecord> lockLogin(String login) {
    return mapper.lockLogin(login);
  }

  @Override
  public int clearInvalidDevices(String handle, long cutoff, boolean limited) {
    return mapper.clearInvalidDevices(handle, cutoff, limited);
  }

  @Override
  public int clearBrowserSession(String token, String handle) {
    return mapper.clearBrowserSession(token, handle);
  }

  @Override
  public int replaceDevice(String handle, String id) {
    return mapper.replaceDevice(handle, id);
  }

  @Override
  public int createDevice(
      String id, String handle, String token, String label, long now, boolean limited) {
    return mapper.createDevice(id, handle, token, label, now, limited);
  }

  @Override
  public List<Map<String, Object>> devices(String token, String handle) {
    return mapper.devices(token, handle);
  }

  @Override
  public int removeDevice(String id, String handle) {
    return mapper.removeDevice(id, handle);
  }

  @Override
  public List<String> sessionOwners(String token) {
    return mapper.sessionOwners(token);
  }

  @Override
  public int logout(String token) {
    return mapper.logout(token);
  }

  @Override
  public String lockByEmail(String email) {
    return RequiredRow.single(mapper.lockByEmail(email));
  }

  @Override
  public int changePassword(String secret, String handle) {
    return mapper.changePassword(secret, handle);
  }

  @Override
  public int clearProofs(String handle) {
    return mapper.clearProofs(handle);
  }

  @Override
  public int clearRecovery(String handle) {
    return mapper.clearRecovery(handle);
  }

  @Override
  public int changeEmail(String email, String handle) {
    return mapper.changeEmail(email, handle);
  }

  @Override
  public int updateProfile(String displayName, String bio, String handle) {
    return mapper.updateProfile(displayName, bio, handle);
  }

  @Override
  public int setStatus(String status, String handle) {
    return mapper.setStatus(status, handle);
  }

  @Override
  public List<String> statusRecipients(String handle, long cutoff) {
    return mapper.statusRecipients(handle, cutoff);
  }

  @Override
  public int setAvatar(String avatar, String handle) {
    return mapper.setAvatar(avatar, handle);
  }

  @Override
  public boolean ownsActiveRoom(String handle) {
    return mapper.ownsActiveRoom(handle);
  }

  @Override
  public int scheduleDeletion(long expires, String handle) {
    return mapper.scheduleDeletion(expires, handle);
  }

  @Override
  public int clearProposals(String handle) {
    return mapper.clearProposals(handle);
  }

  @Override
  public int restore(String email, long now) {
    return mapper.restore(email, now);
  }
}
