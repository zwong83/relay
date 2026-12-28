package app.relay.emoji.infrastructure.repository.impl;

import app.relay.emoji.domain.repository.EmojiRepository;
import app.relay.emoji.infrastructure.mapper.EmojiMapper;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class EmojiRepositoryImpl implements EmojiRepository {
  private final EmojiMapper mapper;

  public EmojiRepositoryImpl(EmojiMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public List<Map<String, Object>> library(String owner) {
    return mapper.library(owner);
  }

  @Override
  public int insertBadge(String owner, String emoji, String color) {
    return mapper.insertBadge(owner, emoji, color);
  }

  @Override
  public List<Map<String, Object>> badgesByColor(String owner, String color) {
    return mapper.badgesByColor(owner, color);
  }

  @Override
  public int deleteBadge(String owner, long id) {
    return mapper.deleteBadge(owner, id);
  }

  @Override
  public List<Map<String, Object>> reactionsByActor(long postId, String actor) {
    return mapper.reactionsByActor(postId, actor);
  }

  @Override
  public int deleteReaction(long id) {
    return mapper.deleteReaction(id);
  }

  @Override
  public int addReaction(long postId, String actor, String emoji, String color) {
    return mapper.addReaction(postId, actor, emoji, color);
  }

  @Override
  public List<Map<String, Object>> reactions(Collection<Long> ids) {
    return mapper.reactions(ids);
  }
}
