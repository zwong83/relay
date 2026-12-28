package app.relay.chat.application.service;

import static app.relay.shared.domain.Rules.check;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class TypingPresence {
  public record Key(String channel, String token, UUID client) {}

  public record Activity(String handle, long period, long until) {}

  private final Map<Key, Activity> entries = new ConcurrentHashMap<>();
  private final Clock clock;

  public TypingPresence(Clock clock) {
    this.clock = clock;
  }

  public void update(Key key, String handle, long period, boolean active) {
    if (!active) {
      entries.remove(key);
      return;
    }
    sweep();
    check(entries.size() < 10000 || entries.containsKey(key), "Typing status unavailable.");
    entries.put(key, new Activity(handle, period, clock.millis() + 4000));
  }

  public Map<Key, Activity> current(String channel) {
    var result = new HashMap<Key, Activity>();
    entries.forEach(
        (key, value) -> {
          if (key.channel().equals(channel) && value.until() > clock.millis())
            result.put(key, value);
        });
    return result;
  }

  @Scheduled(fixedDelay = 5000)
  public void sweep() {
    entries.values().removeIf(value -> value.until() <= clock.millis());
  }
}
