package app.relay;

import static app.relay.Store.*;

import java.util.*;
import org.springframework.stereotype.Component;

@Component
class Emoji {
  private final Store s;

  Emoji(Store s) {
    this.s = s;
  }

  record Symbol(String emoji, String color) {
    Symbol badge() {
      check(color != null && color.matches("#[0-9a-fA-F]{6}"), "Choose a badge color.");
      String text = emoji == null ? "" : emoji.strip();
      check(
          text.codePointCount(0, text.length()) <= 16
              && text.matches("[\\p{L}\\p{N}](?:[\\p{L}\\p{N}\\p{Mn}\\p{Mc}]| [\\p{L}\\p{N}])*"),
          "Use words or numbers up to 16 characters, separated by single spaces.");
      return new Symbol(text, color.toLowerCase(Locale.ROOT));
    }

    Symbol validated() {
      if (color != null) return badge();
      check(isEmoji(emoji), "Choose a single emoji.");
      return this;
    }

    private static boolean isEmoji(String value) {
      if (value == null || value.length() > 64 || !GRAPHEME.matcher(value).matches()) return false;
      if (value.matches("[0-9#*]\uFE0F?\u20E3")) return true;
      int first = value.codePointAt(0);
      if (first >= 0x1F1E6 && first <= 0x1F1FF) return value.matches("[\\x{1F1E6}-\\x{1F1FF}]{2}");
      return Character.isEmoji(first)
          && Character.isExtendedPictographic(first)
          && value
              .codePoints()
              .allMatch(c -> Character.isEmoji(c) || Character.isEmojiComponent(c));
    }
  }

  record User(String handle, String name) {}

  record Reaction(String emoji, String color, List<User> users) {}

  private Symbol read(Map<String, Object> row) {
    return new Symbol(s.content.decrypt((String) row.get("emoji")), (String) row.get("color"));
  }

  List<Symbol> library(String me) {
    return s
        .rows("select emoji,color from custom_emoji where owner_id=? order by id desc", me)
        .stream()
        .map(this::read)
        .toList();
  }

  void save(String me, Symbol input) {
    var badge = input.badge();
    s.lockPeople(me);
    if (!library(me).contains(badge))
      s.update(
          "insert into custom_emoji(owner_id,emoji,color) values(?,?,?)",
          me,
          s.content.encrypt(badge.emoji),
          badge.color);
  }

  void remove(String me, Symbol input) {
    var badge = input.badge();
    s.lockPeople(me);
    for (var row :
        s.rows(
            "select id,emoji,color from custom_emoji where owner_id=? and color=?",
            me, badge.color)) {
      if (badge.equals(read(row))) {
        s.update("delete from custom_emoji where owner_id=? and id=?", me, row.get("id"));
        return;
      }
    }
  }

  // The caller locks the post through commit. Match decrypted values so we don't need a
  // searchable fingerprint of the small set of possible reactions.
  void toggle(long postId, String me, Symbol input) {
    var symbol = input.validated();
    for (var row : s.rows("select * from reactions where post_id=? and actor=?", postId, me)) {
      if (symbol.equals(read(row))) {
        s.update("delete from reactions where id=?", row.get("id"));
        return;
      }
    }
    s.update(
        "insert into reactions(post_id,actor,emoji,color) values(?,?,?,?)",
        postId,
        me,
        s.content.encrypt(symbol.emoji),
        symbol.color);
  }

  Map<Long, List<Reaction>> forPosts(List<Long> ids) {
    var result = new HashMap<Long, List<Reaction>>();
    if (ids.isEmpty()) return result;
    var grouped = new HashMap<Long, Map<Symbol, Reaction>>();
    var placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
    for (var row :
        s.rows(
            "select r.post_id,r.emoji,r.color,r.actor,a.display_name from reactions r"
                + " join accounts a on a.handle=r.actor where r.post_id in ("
                + placeholders
                + ") order by r.id",
            ids.toArray())) {
      long id = (long) row.get("post_id");
      var reaction =
          grouped
              .computeIfAbsent(id, unused -> new LinkedHashMap<>())
              .computeIfAbsent(
                  read(row), key -> new Reaction(key.emoji, key.color, new ArrayList<>()));
      reaction.users.add(new User((String) row.get("actor"), (String) row.get("display_name")));
    }
    grouped.forEach((id, groups) -> result.put(id, List.copyOf(groups.values())));
    return result;
  }
}
