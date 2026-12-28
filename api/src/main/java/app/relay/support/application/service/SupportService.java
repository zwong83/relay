package app.relay.support.application.service;

import java.util.Map;

public interface SupportService {
  Object submit(Map<String, String> input);

  Object mine();

  Object queue();

  Object inspect(String ref);

  void review(String ref, Map<String, String> input);
}
