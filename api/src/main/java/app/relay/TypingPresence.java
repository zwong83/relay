package app.relay;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class TypingPresence {
  record Key(String channel, String token, UUID client) {}

  record Activity(String handle, long period, long until) {}

  private final Map<Key, Activity> entries = new ConcurrentHashMap<>();
  private final Store s;

  TypingPresence(Store s) {
    this.s = s;
  }

  void update(Key key, String handle, long period, boolean active) {
    if (!active) {
      entries.remove(key);
      return;
    }
    sweep();
    Store.check(entries.size() < 10000 || entries.containsKey(key), "Typing status unavailable.");
    entries.put(key, new Activity(handle, period, s.now() + 4000));
  }

  Map<Key, Activity> current(String channel) {
    var result = new HashMap<Key, Activity>();
    entries.forEach(
        (key, value) -> {
          if (key.channel().equals(channel) && value.until() > s.now()) result.put(key, value);
        });
    return result;
  }

  @Scheduled(fixedDelay = 5000)
  void sweep() {
    entries.values().removeIf(value -> value.until() <= s.now());
  }
}
