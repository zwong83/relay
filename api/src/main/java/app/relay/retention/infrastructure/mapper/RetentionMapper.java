package app.relay.retention.infrastructure.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RetentionMapper {

  int expireProofs(@Param("now") long now);

  int expireSessions(@Param("cutoff") long cutoff);

  int expireInvitations(@Param("now") long now);

  int purgeTrail(@Param("authCutoff") long authCutoff, @Param("cutoff") long cutoff);

  int purgeTickets(@Param("cutoff") long cutoff);

  List<String> lockExpiredArchives(@Param("cutoff") long cutoff);

  int deletePosts(@Param("channel") String channel);

  int deletePositions(@Param("channel") String channel);

  int deleteRoom(@Param("id") String id);

  List<String> lockExpiredAccounts(@Param("now") long now);

  int createTombstone(@Param("tomb") String tomb);

  int deleteProofs(@Param("handle") String handle);

  int deleteReadPositions(@Param("handle") String handle);

  int deleteMarks(@Param("handle") String handle);

  int deleteReactions(@Param("handle") String handle);

  int deleteEmoji(@Param("handle") String handle);

  int deleteBlocks(@Param("handle") String handle);

  int deleteInvitations(@Param("handle") String handle);

  int deleteJoinRequests(@Param("handle") String handle);

  int removeSuccessor(@Param("handle") String handle);

  int anonymizeOwnership(@Param("tomb") String tomb, @Param("handle") String handle);

  int anonymizeMembership(
      @Param("tomb") String tomb, @Param("now") long now, @Param("handle") String handle);

  int anonymizeReports(@Param("tomb") String tomb, @Param("handle") String handle);

  int anonymizeTargets(@Param("tomb") String tomb, @Param("handle") String handle);

  int releaseAssignments(@Param("handle") String handle);

  int anonymizeAssignments(@Param("tomb") String tomb, @Param("handle") String handle);

  int anonymizeTrail(@Param("tomb") String tomb, @Param("handle") String handle);

  int anonymizeAuthors(@Param("tomb") String tomb, @Param("handle") String handle);

  List<String> peers(@Param("handle") String handle);

  int movePosts(@Param("destination") String destination, @Param("source") String source);

  int movePositions(@Param("destination") String destination, @Param("source") String source);

  boolean hasPosts(@Param("channel") String channel);

  int insertLink(@Param("first") String first, @Param("second") String second);

  int deleteLinks(@Param("handle") String handle);

  int deleteAccount(@Param("handle") String handle);
}
