package app.relay.sdk.outbox;

import app.relay.sdk.NotificationResult;
import java.time.Instant;

/** A snapshot without the message body. Times and failure details are null until applicable. */
public record OutboxEntry(
    String eventId,
    State state,
    int attempts,
    int cycleAttempts,
    Instant createdAt,
    Instant updatedAt,
    Instant availableAt,
    Instant retryUntil,
    Instant lastFailureAt,
    Integer lastStatus,
    String lastError,
    NotificationResult result) {
  public enum State {
    PENDING,
    IN_FLIGHT,
    RETRY_WAIT,
    SENT,
    PARTIAL,
    SKIPPED,
    FAILED,
    /** RabbitMQ confirmed routing. Relay has not reported a delivery outcome. */
    PUBLISHED
  }
}
