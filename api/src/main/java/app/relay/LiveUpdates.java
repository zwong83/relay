package app.relay;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

// The live service receives opaque refresh topics only, never conversation content.
@Component
class LiveUpdates {
    record Changed(String... handles) {}
    private final String base;
    private final ConcurrentHashMap<String, UUID> topics = new ConcurrentHashMap<>();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();

    LiveUpdates(@Value("${relay.events}") String base) {
        this.base = base;
    }

    UUID topic(String handle) {
        return topics.computeIfAbsent(handle, ignored -> UUID.randomUUID());
    }

    @TransactionalEventListener
    public void committed(Changed event) {
        if (base.isBlank()) return;
        for (String handle : event.handles()) {
            var request = HttpRequest.newBuilder(URI.create(base + "/refresh/" + topic(handle)))
                .timeout(Duration.ofSeconds(2)).POST(HttpRequest.BodyPublishers.noBody()).build();
            client.sendAsync(request, HttpResponse.BodyHandlers.discarding());
        }
    }
}
