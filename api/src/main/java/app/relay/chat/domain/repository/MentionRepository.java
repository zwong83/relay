package app.relay.chat.domain.repository;

import app.relay.chat.model.record.EligibleMember;
import app.relay.chat.model.record.MentionRecipient;
import java.util.Collection;
import java.util.List;

public interface MentionRepository {

  List<EligibleMember> eligibleMembers(String room, String author, long postId);

  int insertMentions(long postId, Collection<Long> periods);

  List<MentionRecipient> recipients(Collection<Long> ids);
}
