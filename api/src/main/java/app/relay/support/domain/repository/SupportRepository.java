package app.relay.support.domain.repository;

import java.util.List;
import java.util.Map;

public interface SupportRepository {

  boolean reportable(String handle);

  boolean hasSanction(String handle, String sanction);

  boolean canSucceed(String room, String handle);

  int submit(
      String ref,
      String kind,
      String reporter,
      String target,
      String category,
      String evidence,
      String severity,
      long opened,
      long dueAt,
      String email);

  int escalate(long now, String ref);

  List<String> pendingEscalations();

  List<Map<String, Object>> myTickets(String reporter, long now);

  List<Map<String, Object>> queue(String reviewer);

  Map<String, Object> assignedTicket(String ref, String assignee);

  List<String> owner(String room);

  List<Map<String, Object>> trail(String ref);

  Map<String, Object> lockForReview(String ref, String reviewer);

  int assign(String assignee, long now, String ref);

  Map<String, Object> ownerDetails(String room);

  int close(long now, String ref);

  int suspend(long until, String reason, String ref, String handle);

  int liftRestriction(String handle, String sanction);

  Map<String, Object> lockOwner(String room);

  boolean hasActivity(String ref, String activity);

  Map<String, Object> email(String handle);

  int changeEmail(String email, String handle);

  int clearProofs(String email, String handle);

  int clearProposals(String handle);

  int deletePost(String author, long id);

  int resolve(String stage, String outcome, String ref);
}
