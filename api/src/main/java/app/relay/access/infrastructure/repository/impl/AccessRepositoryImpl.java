package app.relay.access.infrastructure.repository.impl;

import app.relay.access.domain.repository.AccessRepository;
import app.relay.access.infrastructure.mapper.AccessMapper;
import app.relay.access.model.record.SessionRecord;
import app.relay.shared.infrastructure.persistence.RequiredRow;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
public class AccessRepositoryImpl implements AccessRepository {
  private final AccessMapper mapper;

  public AccessRepositoryImpl(AccessMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public int audit(long now, String actor, String action, String subject, boolean auth) {
    return mapper.audit(now, actor, action, subject, auth);
  }

  @Override
  public List<SessionRecord> session(String token, long cutoff) {
    return mapper.session(token, cutoff);
  }

  @Override
  public int touch(long now, String token) {
    return mapper.touch(now, token);
  }

  @Override
  public String lockAccount(String handle) {
    return RequiredRow.single(mapper.lockAccount(handle));
  }

  @Override
  public boolean isReviewer(String handle) {
    return mapper.isReviewer(handle);
  }

  @Override
  public int revoke(String handle) {
    return mapper.revoke(handle);
  }

  @Override
  public boolean isActive(String handle, long now) {
    return mapper.isActive(handle, now);
  }

  @Override
  public boolean blocked(String first, String second) {
    return mapper.blocked(first, second);
  }

  @Override
  public boolean connected(String first, String second) {
    return mapper.connected(first, second);
  }
}
