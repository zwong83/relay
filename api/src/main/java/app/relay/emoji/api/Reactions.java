package app.relay.emoji.api;

import app.relay.emoji.model.record.Reaction;
import app.relay.emoji.model.record.Symbol;
import java.util.List;
import java.util.Map;

public interface Reactions {
  /** The caller must authorize and lock the post in the current transaction. */
  void toggle(long postId, String me, Symbol input);

  Map<Long, List<Reaction>> forPosts(List<Long> ids);
}
