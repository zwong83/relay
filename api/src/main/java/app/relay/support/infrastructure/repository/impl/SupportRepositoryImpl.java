package app.relay.support.infrastructure.repository.impl;

import app.relay.shared.infrastructure.persistence.RequiredRow;
import app.relay.support.domain.repository.SupportRepository;
import app.relay.support.infrastructure.mapper.SupportMapper;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class SupportRepositoryImpl implements SupportRepository {
  private final SupportMapper mapper;

  public SupportRepositoryImpl(SupportMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public boolean reportable(String handle) {
    return mapper.reportable(handle);
  }

  @Override
  public boolean hasSanction(String handle, String sanction) {
    return mapper.hasSanction(handle, sanction);
  }

  @Override
  public boolean canSucceed(String room, String handle) {
    return mapper.canSucceed(room, handle);
  }

  @Override
  public int submit(
      String ref,
      String kind,
      String reporter,
      String target,
      String category,
      String evidence,
      String severity,
      long opened,
      long dueAt,
      String email) {
    return mapper.submit(
        ref, kind, reporter, target, category, evidence, severity, opened, dueAt, email);
  }

  @Override
  public int escalate(long now, String ref) {
    return mapper.escalate(now, ref);
  }

  @Override
  public List<String> pendingEscalations() {
    return mapper.pendingEscalations();
  }

  @Override
  public List<Map<String, Object>> myTickets(String reporter, long now) {
    return mapper.myTickets(reporter, now);
  }

  @Override
  public List<Map<String, Object>> queue(String reviewer) {
    return mapper.queue(reviewer);
  }

  @Override
  public Map<String, Object> assignedTicket(String ref, String assignee) {
    return RequiredRow.single(mapper.assignedTicket(ref, assignee));
  }

  @Override
  public List<String> owner(String room) {
    return mapper.owner(room);
  }

  @Override
  public List<Map<String, Object>> trail(String ref) {
    return mapper.trail(ref);
  }

  @Override
  public Map<String, Object> lockForReview(String ref, String reviewer) {
    return RequiredRow.single(mapper.lockForReview(ref, reviewer));
  }

  @Override
  public int assign(String assignee, long now, String ref) {
    return mapper.assign(assignee, now, ref);
  }

  @Override
  public Map<String, Object> ownerDetails(String room) {
    return RequiredRow.single(mapper.ownerDetails(room));
  }

  @Override
  public int close(long now, String ref) {
    return mapper.close(now, ref);
  }

  @Override
  public int suspend(long until, String reason, String ref, String handle) {
    return mapper.suspend(until, reason, ref, handle);
  }

  @Override
  public int liftRestriction(String handle, String sanction) {
    return mapper.liftRestriction(handle, sanction);
  }

  @Override
  public Map<String, Object> lockOwner(String room) {
    return RequiredRow.single(mapper.lockOwner(room));
  }

  @Override
  public boolean hasActivity(String ref, String activity) {
    return mapper.hasActivity(ref, activity);
  }

  @Override
  public Map<String, Object> email(String handle) {
    return RequiredRow.single(mapper.email(handle));
  }

  @Override
  public int changeEmail(String email, String handle) {
    return mapper.changeEmail(email, handle);
  }

  @Override
  public int clearProofs(String email, String handle) {
    return mapper.clearProofs(email, handle);
  }

  @Override
  public int clearProposals(String handle) {
    return mapper.clearProposals(handle);
  }

  @Override
  public int deletePost(String author, long id) {
    return mapper.deletePost(author, id);
  }

  @Override
  public int resolve(String stage, String outcome, String ref) {
    return mapper.resolve(stage, outcome, ref);
  }
}
