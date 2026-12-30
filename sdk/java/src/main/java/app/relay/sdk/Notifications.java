package app.relay.sdk;

import static app.relay.sdk.RelayHttp.*;

import app.relay.sdk.NotificationResult.Delivery;
import app.relay.sdk.NotificationResult.Skipped;
import com.fasterxml.jackson.core.type.TypeReference;
import java.util.*;

public final class Notifications {
  private final RelayHttp http;
  private final RelayRabbit rabbit;

  Notifications(RelayHttp http, RelayRabbit rabbit) {
    this.http = http;
    this.rabbit = rabbit;
  }

  RelayHttp requireHttp() {
    if (http == null)
      throw new IllegalStateException("Configure baseUrl and token for this HTTP operation.");
    return http;
  }

  /** Stable outbox routing key, independent of credentials. */
  public String destination() {
    return rabbit == null ? "http" : rabbit.exchange();
  }

  /** Waits for an HTTP result or for RabbitMQ to confirm routing. */
  public NotificationResult send(Notification message) {
    return send(message, true);
  }

  /** Use when the caller owns retry scheduling, such as a persistent outbox. */
  public NotificationResult sendOnce(Notification message) {
    return send(message, false);
  }

  private NotificationResult send(Notification message, boolean retryable) {
    if (rabbit != null) return rabbit.publish(message.body, retryable);
    var body = http.request("POST", "notifications", message.body, retryable);
    if (message.recipient != null) {
      return new NotificationResult(
          List.of(new Delivery(message.recipient, number(body, "id"), number(body, "sent"))),
          List.of());
    }
    var delivered = body.path("delivered");
    var skipped = body.path("skipped");
    if (!delivered.isArray()
        || !skipped.isArray()
        || delivered.size() + skipped.size() != message.count) throw malformed();
    var receipts = new ArrayList<Delivery>();
    var failures = new ArrayList<Skipped>();
    var indexes = new HashSet<Integer>();
    for (var row : delivered) {
      receipts.add(new Delivery(text(row, "recipientId"), number(row, "id"), number(row, "sent")));
    }
    for (var row : skipped) {
      long index = number(row, "index");
      if (index >= message.count || !indexes.add((int) index)) throw malformed();
      failures.add(new Skipped((int) index, text(row, "reason")));
    }
    return new NotificationResult(receipts, failures);
  }

  /** Resolve a standard card or custom layout without publishing it. */
  public Map<String, Object> preview(Notification message) {
    var body = requireHttp().request("POST", "templates/preview", message.body, false);
    return RelayJson.MAPPER.convertValue(body, new TypeReference<>() {});
  }

  public Receipt receipt(long id) {
    if (id <= 0) throw new IllegalArgumentException("Use a positive delivery ID.");
    var row = requireHttp().request("GET", "notifications/" + id, null, true);
    if (number(row, "id") != id) throw malformed();
    return new Receipt(
        id,
        number(row, "sent"),
        text(row, "channelId"),
        text(row, "recipientId"),
        text(row, "eventId"));
  }
}
