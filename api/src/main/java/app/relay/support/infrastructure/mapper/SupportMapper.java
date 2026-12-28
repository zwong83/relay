package app.relay.support.infrastructure.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface SupportMapper {

  boolean reportable(@Param("handle") String handle);

  boolean hasSanction(@Param("handle") String handle, @Param("sanction") String sanction);

  boolean canSucceed(@Param("room") String room, @Param("handle") String handle);

  int submit(
      @Param("ref") String ref,
      @Param("kind") String kind,
      @Param("reporter") String reporter,
      @Param("target") String target,
      @Param("category") String category,
      @Param("evidence") String evidence,
      @Param("severity") String severity,
      @Param("opened") long opened,
      @Param("dueAt") long dueAt,
      @Param("email") String email);

  int escalate(@Param("now") long now, @Param("ref") String ref);

  List<String> pendingEscalations();

  List<Map<String, Object>> myTickets(@Param("reporter") String reporter, @Param("now") long now);

  List<Map<String, Object>> queue(@Param("reviewer") String reviewer);

  List<Map<String, Object>> assignedTicket(
      @Param("ref") String ref, @Param("assignee") String assignee);

  List<String> owner(@Param("room") String room);

  List<Map<String, Object>> trail(@Param("ref") String ref);

  List<Map<String, Object>> lockForReview(
      @Param("ref") String ref, @Param("reviewer") String reviewer);

  int assign(@Param("assignee") String assignee, @Param("now") long now, @Param("ref") String ref);

  List<Map<String, Object>> ownerDetails(@Param("room") String room);

  int close(@Param("now") long now, @Param("ref") String ref);

  int suspend(
      @Param("until") long until,
      @Param("reason") String reason,
      @Param("ref") String ref,
      @Param("handle") String handle);

  int liftRestriction(@Param("handle") String handle, @Param("sanction") String sanction);

  List<Map<String, Object>> lockOwner(@Param("room") String room);

  boolean hasActivity(@Param("ref") String ref, @Param("activity") String activity);

  List<Map<String, Object>> email(@Param("handle") String handle);

  int changeEmail(@Param("email") String email, @Param("handle") String handle);

  int clearProofs(@Param("email") String email, @Param("handle") String handle);

  int clearProposals(@Param("handle") String handle);

  int deletePost(@Param("author") String author, @Param("id") long id);

  int resolve(
      @Param("stage") String stage, @Param("outcome") String outcome, @Param("ref") String ref);
}
