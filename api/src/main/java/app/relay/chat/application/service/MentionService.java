package app.relay.chat.application.service;

import app.relay.chat.model.record.Span;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface MentionService {
  void save(String room, long id, String author, String body);

  Map<Long, Set<String>> recipients(List<Long> ids);

  List<Span> spans(String body, String me, Set<String> recipients);
}
