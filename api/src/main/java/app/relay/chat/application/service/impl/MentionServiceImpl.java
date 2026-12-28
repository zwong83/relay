package app.relay.chat.application.service.impl;

import app.relay.chat.application.service.MentionService;
import app.relay.chat.domain.repository.MentionRepository;
import app.relay.chat.model.record.Span;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class MentionServiceImpl implements MentionService {
  private final MentionRepository repository;

  public MentionServiceImpl(MentionRepository repository) {
    this.repository = repository;
  }

  // A trailing period can be punctuation or part of a Relay handle.
  // @{all} addresses an individual whose actual username is "all".
  private static final Pattern TOKEN =
      Pattern.compile(
          "(?U)(?:^|[\\s(\\[{'\"“‘,:;!?])@([a-zA-Z0-9_.]++|\\{(?i:all)\\})(?![\\p{L}\\p{N}_@])");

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
  @Override
  public void save(String room, long id, String author, String body) {
    if (!body.contains("@")) return;
    var eligible = new HashMap<String, Long>();
    for (var row : repository.eligibleMembers(room, author, id))
      eligible.put(row.handle(), row.periodId());
    var targets = new HashSet<Long>();
    for (var token : tokens(body, eligible.keySet())) {
      if (token.everyone()) {
        targets.addAll(eligible.values());
        break;
      }
      targets.add(eligible.get(token.handle()));
    }
    if (!targets.isEmpty()) repository.insertMentions(id, targets);
  }

  @Override
  public Map<Long, Set<String>> recipients(List<Long> ids) {
    var result = new HashMap<Long, Set<String>>();
    if (ids.isEmpty()) return result;
    for (var row : repository.recipients(ids))
      result.computeIfAbsent(row.postId(), key -> new HashSet<>()).add(row.handle());
    return result;
  }

  @Override
  public List<Span> spans(String body, String me, Set<String> recipients) {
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
