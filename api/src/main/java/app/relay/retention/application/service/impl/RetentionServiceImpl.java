package app.relay.retention.application.service.impl;

import static app.relay.shared.domain.DirectChannel.channel;
import static app.relay.shared.domain.DirectChannel.first;
import static app.relay.shared.domain.DirectChannel.last;
import static app.relay.shared.domain.Keys.randomKey;
import static app.relay.shared.domain.Rules.DAY;

import app.relay.access.application.service.AccessService;
import app.relay.retention.application.service.RetentionService;
import app.relay.retention.domain.repository.RetentionRepository;
import app.relay.updates.api.LiveUpdates;
import java.time.Clock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RetentionServiceImpl implements RetentionService {
  private final RetentionRepository repository;
  private final Clock clock;
  private final LiveUpdates live;

  private final AccessService access;

  public RetentionServiceImpl(
      RetentionRepository repository, Clock clock, LiveUpdates live, AccessService access) {
    this.repository = repository;
    this.clock = clock;
    this.live = live;
    this.access = access;
  }

  @Scheduled(fixedDelay = 60000)
  @Transactional
  @Override
  public void sweep() {
    long now = clock.millis();
    repository.expireProofs(now);
    repository.expireSessions(now - 30 * DAY);
    repository.expireInvitations(now);
    repository.purgeTrail(now - 90 * DAY, now - 180 * DAY);
    repository.purgeTickets(now - 180 * DAY);
    for (String id : repository.lockExpiredArchives(now - 30 * DAY)) {
      repository.deletePosts(id);
      repository.deletePositions(id);
      repository.deleteRoom(id);
    }
    for (String handle : repository.lockExpiredAccounts(now)) erase(handle);
  }

  // Keep historical relationships on an opaque tombstone so a new identity
  // cannot inherit any direct thread, membership period or author credit.
  private void erase(String id) {
    String tomb = "~" + randomKey().substring(0, 24);
    repository.createTombstone(tomb);
    access.revoke(id);
    repository.deleteProofs(id);
    repository.deleteReadPositions(id);
    repository.deleteMarks(id);
    repository.deleteReactions(id);
    repository.deleteEmoji(id);
    repository.deleteBlocks(id);
    repository.deleteInvitations(id);
    repository.deleteJoinRequests(id);
    repository.removeSuccessor(id);
    repository.anonymizeOwnership(tomb, id);
    repository.anonymizeMembership(tomb, clock.millis(), id);
    repository.anonymizeReports(tomb, id);
    repository.anonymizeTargets(tomb, id);
    repository.releaseAssignments(id);
    repository.anonymizeAssignments(tomb, id);
    repository.anonymizeTrail(tomb, id);
    repository.anonymizeAuthors(tomb, id);
    for (String peer : repository.peers(id)) {
      String old = channel(id, peer), next = channel(tomb, peer);
      repository.movePosts(next, old);
      repository.movePositions(next, old);
      if (repository.hasPosts(next)) repository.insertLink(first(tomb, peer), last(tomb, peer));
      live.notifyUsers(peer);
    }
    repository.deleteLinks(id);
    repository.deleteAccount(id);
  }
}
