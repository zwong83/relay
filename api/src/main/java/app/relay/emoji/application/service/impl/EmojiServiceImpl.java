package app.relay.emoji.application.service.impl;

import app.relay.access.application.service.AccessService;
import app.relay.emoji.application.service.EmojiService;
import app.relay.emoji.domain.repository.EmojiRepository;
import app.relay.emoji.model.record.Reaction;
import app.relay.emoji.model.record.Symbol;
import app.relay.emoji.model.record.User;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class EmojiServiceImpl implements EmojiService {
  private final EmojiRepository repository;
  private final TextEncryptor content;
  private final AccessService access;

  public EmojiServiceImpl(EmojiRepository repository, TextEncryptor content, AccessService access) {
    this.repository = repository;
    this.content = content;
    this.access = access;
  }

  private Symbol read(Map<String, Object> row) {
    return new Symbol(content.decrypt((String) row.get("emoji")), (String) row.get("color"));
  }

  @Override
  public List<Symbol> savedEmoji() {
    return library(access.me());
  }

  private List<Symbol> library(String me) {
    return repository.library(me).stream().map(this::read).toList();
  }

  @Override
  public void saveEmoji(Symbol input) {
    String me = access.me();
    var badge = input.badge();
    access.lockPeople(me);
    if (!library(me).contains(badge))
      repository.insertBadge(me, content.encrypt(badge.emoji()), badge.color());
  }

  @Override
  public void removeEmoji(Symbol input) {
    String me = access.me();
    var badge = input.badge();
    access.lockPeople(me);
    for (var row : repository.badgesByColor(me, badge.color())) {
      if (badge.equals(read(row))) {
        repository.deleteBadge(me, (Long) row.get("id"));
        return;
      }
    }
  }

  // The caller locks the post through commit. Match decrypted values so we don't need a
  // searchable fingerprint of the small set of possible reactions.
  @Override
  public void toggle(long postId, String me, Symbol input) {
    var symbol = input.validated();
    for (var row : repository.reactionsByActor(postId, me)) {
      if (symbol.equals(read(row))) {
        repository.deleteReaction((Long) row.get("id"));
        return;
      }
    }
    repository.addReaction(postId, me, content.encrypt(symbol.emoji()), symbol.color());
  }

  @Override
  public Map<Long, List<Reaction>> forPosts(List<Long> ids) {
    var result = new HashMap<Long, List<Reaction>>();
    if (ids.isEmpty()) return result;
    var grouped = new HashMap<Long, Map<Symbol, Reaction>>();
    for (var row : repository.reactions(ids)) {
      long id = (long) row.get("post_id");
      var reaction =
          grouped
              .computeIfAbsent(id, unused -> new LinkedHashMap<>())
              .computeIfAbsent(
                  read(row), key -> new Reaction(key.emoji(), key.color(), new ArrayList<>()));
      reaction.users().add(new User((String) row.get("actor"), (String) row.get("display_name")));
    }
    grouped.forEach((id, groups) -> result.put(id, List.copyOf(groups.values())));
    return result;
  }
}
