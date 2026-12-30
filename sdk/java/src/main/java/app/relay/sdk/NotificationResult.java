package app.relay.sdk;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** A broker confirmation does not report per-recipient results. */
public record NotificationResult(
    List<Delivery> delivered,
    List<Skipped> skipped,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean brokerConfirmed) {
  /** HTTP result. Retains the original constructor and supports existing outbox JSON. */
  public NotificationResult(List<Delivery> delivered, List<Skipped> skipped) {
    this(delivered, skipped, false);
  }

  public NotificationResult {
    delivered = List.copyOf(delivered);
    skipped = List.copyOf(skipped);
    if (brokerConfirmed && (!delivered.isEmpty() || !skipped.isEmpty()))
      throw new IllegalArgumentException("Broker confirmations have no delivery receipts.");
  }

  /** The sent timestamp is in Unix milliseconds. */
  public record Delivery(String recipientId, long id, long sent) {}

  /** The index is zero-based in the original recipientIds list. */
  public record Skipped(int index, String reason) {}
}
