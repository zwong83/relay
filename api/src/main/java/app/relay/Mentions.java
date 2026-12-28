package app.relay;

import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
class Mentions {
  private final Store s;

  Mentions(Store s) {
    this.s = s;
  }

  // A trailing period can be punctuation or part of a Relay handle.
  // @{all} addresses an individual whose actual username is "all".
  private static final Pattern TOKEN =
      Pattern.compile(
          "(?U)(?:^|[\\s(\\[{'\"“‘,:;!?])@([a-zA-Z0-9_.]++|\\{(?i:all)\\})(?![\\p{L}\\p{N}_@])");

  record Span(int start, int end, boolean you) {}

  private record Token(int start, String text) {
    boolean everyone() {
      return text.equals("all");
    }

    String handle() {
      return text.equals("{all}") ? "all" : text;
    }
  }

  private static List<Token> tokens(String body, Set<String> handles) {
    var result = new ArrayList<Token>();
    var matcher = TOKEN.matcher(body);
    while (matcher.find()) {
      String name = matcher.group(1).toLowerCase(Locale.ROOT);
      if (!handles.contains(name) && name.endsWith(".")) {
        int end = name.length();
        while (end > 0 && name.charAt(end - 1) == '.') end--;
        name = name.substring(0, end);
      }
      var token = new Token(matcher.start(1) - 1, name);
      if (token.everyone() || handles.contains(token.handle())) result.add(token);
    }
    return result;
  }

  // Bind recipients to the membership period that can actually see this post.
  void save(String room, long id, String author, String body) {
    if (!body.contains("@")) return;
    var eligible = new HashMap<String, Long>();
    for (var row :
        s.rows(
            "select member_id,period_id from participants where room=? and ended is null"
                + " and member_id<>? and since_id<?",
            room,
            author,
            id)) eligible.put((String) row.get("member_id"), (Long) row.get("period_id"));
    var targets = new HashSet<Long>();
    for (var token : tokens(body, eligible.keySet())) {
      if (token.everyone()) {
        targets.addAll(eligible.values());
        break;
      }
      targets.add(eligible.get(token.handle()));
    }
    if (!targets.isEmpty())
      s.db.batchUpdate(
          "insert into post_mentions(post_id,period_id) values(?,?)",
          targets.stream().map(period -> new Object[] {id, period}).toList());
  }

  Map<Long, Set<String>> recipients(List<Long> ids) {
    var result = new HashMap<Long, Set<String>>();
    if (ids.isEmpty()) return result;
    String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
    for (var row :
        s.rows(
            "select m.post_id,p.member_id from post_mentions m join participants p"
                + " on p.period_id=m.period_id where m.post_id in ("
                + placeholders
                + ")",
            ids.toArray()))
      result
          .computeIfAbsent((Long) row.get("post_id"), key -> new HashSet<>())
          .add((String) row.get("member_id"));
    return result;
  }

  static List<Span> spans(String body, String me, Set<String> recipients) {
    if (recipients.isEmpty()) return List.of();
    return tokens(body, recipients).stream()
        .map(
            t ->
                new Span(
                    t.start,
                    t.start + 1 + t.text.length(),
                    t.everyone() ? recipients.contains(me) : t.handle().equals(me)))
        .toList();
  }
}
