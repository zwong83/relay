package app.relay.chat.infrastructure.mapper;

import app.relay.chat.model.record.EligibleMember;
import app.relay.chat.model.record.MentionRecipient;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MentionMapper {

  List<EligibleMember> eligibleMembers(
      @Param("room") String room, @Param("author") String author, @Param("postId") long postId);

  int insertMentions(@Param("postId") long postId, @Param("periods") Collection<Long> periods);

  List<MentionRecipient> recipients(@Param("ids") Collection<Long> ids);
}
