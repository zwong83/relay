package app.relay.updates.infrastructure;

import app.relay.updates.api.LiveUpdates;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

// The live service receives opaque refresh topics only, never conversation content.
@Component
public class HttpLiveUpdates implements LiveUpdates {
  private final ApplicationEventPublisher events;

  @Override
  public void notifyUsers(String... handles) {
    events.publishEvent(new Changed(handles));
  }

  @Override
  public void revoked(String handle) {
    events.publishEvent(new Revoked(handle));
  }

  @Override
  public void typing(String... handles) {
    events.publishEvent(new Typing(handles));
  }

  private final String base;
  private final ConcurrentHashMap<String, UUID> topics = new ConcurrentHashMap<>();
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();

  public HttpLiveUpdates(ApplicationEventPublisher events, @Value("${relay.events}") String base) {
    this.base = base;
    this.events = events;
  }

  @Override
  public UUID topic(String handle) {
    return topics.computeIfAbsent(handle, ignored -> UUID.randomUUID());
  }

  @TransactionalEventListener
  public void rotate(Revoked event) {
    UUID previous = topics.remove(event.handle());
    if (previous != null && !base.isBlank()) signal(previous);
  }

  @TransactionalEventListener
  public void committed(Changed event) {
    if (base.isBlank()) return;
    for (String handle : event.handles()) {
      UUID active = topics.get(handle);
      if (active != null) signal(active);
    }
  }

  private void signal(UUID active) {
    signal(active, "refresh");
  }

  @TransactionalEventListener
  public void typing(Typing event) {
    if (base.isBlank()) return;
    for (String handle : event.handles()) {
      UUID active = topics.get(handle);
      if (active != null) signal(active, "typing");
    }
  }

  private void signal(UUID active, String kind) {
    var request =
        HttpRequest.newBuilder(URI.create(base + "/" + kind + "/" + active))
            .timeout(Duration.ofSeconds(2))
            .POST(HttpRequest.BodyPublishers.noBody())
            .build();
    client.sendAsync(request, HttpResponse.BodyHandlers.discarding());
  }
}
