package app.relay.chat.infrastructure.repository.impl;

import app.relay.chat.domain.repository.MentionRepository;
import app.relay.chat.infrastructure.mapper.MentionMapper;
import app.relay.chat.model.record.EligibleMember;
import app.relay.chat.model.record.MentionRecipient;
import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
public class MentionRepositoryImpl implements MentionRepository {
  private final MentionMapper mapper;

  public MentionRepositoryImpl(MentionMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public List<EligibleMember> eligibleMembers(String room, String author, long postId) {
    return mapper.eligibleMembers(room, author, postId);
  }

  @Override
  public int insertMentions(long postId, Collection<Long> periods) {
    return mapper.insertMentions(postId, periods);
  }

  @Override
  public List<MentionRecipient> recipients(Collection<Long> ids) {
    return mapper.recipients(ids);
  }
}
