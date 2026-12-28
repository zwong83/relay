package app.relay.retention.domain.repository;

import java.util.List;

public interface RetentionRepository {

  int expireProofs(long now);

  int expireSessions(long cutoff);

  int expireInvitations(long now);

  int purgeTrail(long authCutoff, long cutoff);

  int purgeTickets(long cutoff);

  List<String> lockExpiredArchives(long cutoff);

  int deletePosts(String channel);

  int deletePositions(String channel);

  int deleteRoom(String id);

  List<String> lockExpiredAccounts(long now);

  int createTombstone(String tomb);

  int deleteProofs(String handle);

  int deleteReadPositions(String handle);

  int deleteMarks(String handle);

  int deleteReactions(String handle);

  int deleteEmoji(String handle);

  int deleteBlocks(String handle);

  int deleteInvitations(String handle);

  int deleteJoinRequests(String handle);

  int removeSuccessor(String handle);

  int anonymizeOwnership(String tomb, String handle);

  int anonymizeMembership(String tomb, long now, String handle);

  int anonymizeReports(String tomb, String handle);

  int anonymizeTargets(String tomb, String handle);

  int releaseAssignments(String handle);

  int anonymizeAssignments(String tomb, String handle);

  int anonymizeTrail(String tomb, String handle);

  int anonymizeAuthors(String tomb, String handle);

  List<String> peers(String handle);

  int movePosts(String destination, String source);

  int movePositions(String destination, String source);

  boolean hasPosts(String channel);

  int insertLink(String first, String second);

  int deleteLinks(String handle);

  int deleteAccount(String handle);
}
