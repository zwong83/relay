package app.relay.access.application.service.impl;

import static app.relay.shared.domain.DirectChannel.first;
import static app.relay.shared.domain.DirectChannel.last;
import static app.relay.shared.domain.Rules.DAY;
import static app.relay.shared.domain.Rules.check;

import app.relay.access.application.service.AccessService;
import app.relay.access.domain.SessionCookie;
import app.relay.access.domain.SessionRequiredException;
import app.relay.access.domain.repository.AccessRepository;
import app.relay.updates.api.LiveUpdates;
import java.time.Clock;
import java.util.Arrays;
import org.springframework.stereotype.Service;

@Service
public class AccessServiceImpl implements AccessService {
  private final AccessRepository repository;
  private final Clock clock;
  private final LiveUpdates live;

  private final SessionCookie cookies;

  public AccessServiceImpl(
      AccessRepository repository, Clock clock, LiveUpdates live, SessionCookie cookies) {
    this.repository = repository;
    this.clock = clock;
    this.live = live;
    this.cookies = cookies;
  }

  @Override
  public String token() {
    return cookies.token();
  }

  @Override
  public void cookie(String value) {
    cookies.cookie(value);
  }

  @Override
  public void log(String actor, String action, String subject, boolean auth) {
    repository.audit(clock.millis(), actor, action, subject, auth);
  }

  @Override
  public String session(boolean restricted) {
    var rows = repository.session(token(), clock.millis() - 30 * DAY);
    if (!rows.isEmpty()) {
      var r = rows.getFirst();
      boolean blocked = r.suspendedUntil() > clock.millis();
      if (blocked == r.limited() && (!blocked || restricted)) {
        if (clock.millis() - r.lastUsed() > 60000) repository.touch(clock.millis(), token());
        return r.handle();
      }
    }
    throw new SessionRequiredException();
  }

  @Override
  public String me() {
    return session(false);
  }

  @Override
  public void lockPeople(String... people) {
    Arrays.stream(people).distinct().sorted().forEach(id -> repository.lockAccount(id));
    for (String id : people) active(id);
    me();
  }

  @Override
  public boolean isReviewer(String handle) {
    return repository.isReviewer(handle);
  }

  @Override
  public String admin() {
    var me = me();
    check(isReviewer(me), "Reviewer access required.");
    return me;
  }

  @Override
  public void revoke(String handle) {
    repository.revoke(handle);
    live.revoked(handle);
  }

  @Override
  public boolean isActive(String handle) {
    return repository.isActive(handle, clock.millis());
  }

  @Override
  public void active(String handle) {
    check(isActive(handle), "This participant is unavailable.");
  }

  @Override
  public boolean blocked(String a, String b) {
    return repository.blocked(a, b);
  }

  @Override
  public boolean connected(String a, String b) {
    return repository.connected(first(a, b), last(a, b));
  }
}
