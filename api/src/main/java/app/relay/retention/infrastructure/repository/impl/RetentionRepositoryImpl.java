package app.relay.retention.infrastructure.repository.impl;

import app.relay.retention.domain.repository.RetentionRepository;
import app.relay.retention.infrastructure.mapper.RetentionMapper;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
public class RetentionRepositoryImpl implements RetentionRepository {
  private final RetentionMapper mapper;

  public RetentionRepositoryImpl(RetentionMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public int expireProofs(long now) {
    return mapper.expireProofs(now);
  }

  @Override
  public int expireSessions(long cutoff) {
    return mapper.expireSessions(cutoff);
  }

  @Override
  public int expireInvitations(long now) {
    return mapper.expireInvitations(now);
  }

  @Override
  public int purgeTrail(long authCutoff, long cutoff) {
    return mapper.purgeTrail(authCutoff, cutoff);
  }

  @Override
  public int purgeTickets(long cutoff) {
    return mapper.purgeTickets(cutoff);
  }

  @Override
  public List<String> lockExpiredArchives(long cutoff) {
    return mapper.lockExpiredArchives(cutoff);
  }

  @Override
  public int deletePosts(String channel) {
    return mapper.deletePosts(channel);
  }

  @Override
  public int deletePositions(String channel) {
    return mapper.deletePositions(channel);
  }

  @Override
  public int deleteRoom(String id) {
    return mapper.deleteRoom(id);
  }

  @Override
  public List<String> lockExpiredAccounts(long now) {
    return mapper.lockExpiredAccounts(now);
  }

  @Override
  public int createTombstone(String tomb) {
    return mapper.createTombstone(tomb);
  }

  @Override
  public int deleteProofs(String handle) {
    return mapper.deleteProofs(handle);
  }

  @Override
  public int deleteReadPositions(String handle) {
    return mapper.deleteReadPositions(handle);
  }

  @Override
  public int deleteMarks(String handle) {
    return mapper.deleteMarks(handle);
  }

  @Override
  public int deleteReactions(String handle) {
    return mapper.deleteReactions(handle);
  }

  @Override
  public int deleteEmoji(String handle) {
    return mapper.deleteEmoji(handle);
  }

  @Override
  public int deleteBlocks(String handle) {
    return mapper.deleteBlocks(handle);
  }

  @Override
  public int deleteInvitations(String handle) {
    return mapper.deleteInvitations(handle);
  }

  @Override
  public int deleteJoinRequests(String handle) {
    return mapper.deleteJoinRequests(handle);
  }

  @Override
  public int removeSuccessor(String handle) {
    return mapper.removeSuccessor(handle);
  }

  @Override
  public int anonymizeOwnership(String tomb, String handle) {
    return mapper.anonymizeOwnership(tomb, handle);
  }

  @Override
  public int anonymizeMembership(String tomb, long now, String handle) {
    return mapper.anonymizeMembership(tomb, now, handle);
  }

  @Override
  public int anonymizeReports(String tomb, String handle) {
    return mapper.anonymizeReports(tomb, handle);
  }

  @Override
  public int anonymizeTargets(String tomb, String handle) {
    return mapper.anonymizeTargets(tomb, handle);
  }

  @Override
  public int releaseAssignments(String handle) {
    return mapper.releaseAssignments(handle);
  }

  @Override
  public int anonymizeAssignments(String tomb, String handle) {
    return mapper.anonymizeAssignments(tomb, handle);
  }

  @Override
  public int anonymizeTrail(String tomb, String handle) {
    return mapper.anonymizeTrail(tomb, handle);
  }

  @Override
  public int anonymizeAuthors(String tomb, String handle) {
    return mapper.anonymizeAuthors(tomb, handle);
  }

  @Override
  public List<String> peers(String handle) {
    return mapper.peers(handle);
  }

  @Override
  public int movePosts(String destination, String source) {
    return mapper.movePosts(destination, source);
  }

  @Override
  public int movePositions(String destination, String source) {
    return mapper.movePositions(destination, source);
  }

  @Override
  public boolean hasPosts(String channel) {
    return mapper.hasPosts(channel);
  }

  @Override
  public int insertLink(String first, String second) {
    return mapper.insertLink(first, second);
  }

  @Override
  public int deleteLinks(String handle) {
    return mapper.deleteLinks(handle);
  }

  @Override
  public int deleteAccount(String handle) {
    return mapper.deleteAccount(handle);
  }
}
