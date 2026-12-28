package app.relay.emoji.domain.repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface EmojiRepository {

  List<Map<String, Object>> library(String owner);

  int insertBadge(String owner, String emoji, String color);

  List<Map<String, Object>> badgesByColor(String owner, String color);

  int deleteBadge(String owner, long id);

  List<Map<String, Object>> reactionsByActor(long postId, String actor);

  int deleteReaction(long id);

  int addReaction(long postId, String actor, String emoji, String color);

  List<Map<String, Object>> reactions(Collection<Long> ids);
}
