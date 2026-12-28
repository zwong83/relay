package app.relay.emoji.infrastructure.mapper;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface EmojiMapper {

  List<Map<String, Object>> library(@Param("owner") String owner);

  int insertBadge(
      @Param("owner") String owner, @Param("emoji") String emoji, @Param("color") String color);

  List<Map<String, Object>> badgesByColor(
      @Param("owner") String owner, @Param("color") String color);

  int deleteBadge(@Param("owner") String owner, @Param("id") long id);

  List<Map<String, Object>> reactionsByActor(
      @Param("postId") long postId, @Param("actor") String actor);

  int deleteReaction(@Param("id") long id);

  int addReaction(
      @Param("postId") long postId,
      @Param("actor") String actor,
      @Param("emoji") String emoji,
      @Param("color") String color);

  List<Map<String, Object>> reactions(@Param("ids") Collection<Long> ids);
}
