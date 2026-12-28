package app.relay.access.domain.repository;

import app.relay.access.model.record.SessionRecord;
import java.util.List;

public interface AccessRepository {

  int audit(long now, String actor, String action, String subject, boolean auth);

  List<SessionRecord> session(String token, long cutoff);

  int touch(long now, String token);

  String lockAccount(String handle);

  boolean isReviewer(String handle);

  int revoke(String handle);

  boolean isActive(String handle, long now);

  boolean blocked(String first, String second);

  boolean connected(String first, String second);
}
