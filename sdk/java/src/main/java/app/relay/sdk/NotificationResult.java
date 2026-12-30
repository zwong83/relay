package app.relay.sdk;

import java.util.List;

/** Single sends and batches share the same result. An all-skipped batch is a successful request. */
public record NotificationResult(List<Delivery> delivered, List<Skipped> skipped) {
  public NotificationResult {
    delivered = List.copyOf(delivered);
    skipped = List.copyOf(skipped);
  }

  /** The sent timestamp is in Unix milliseconds. */
  public record Delivery(String recipientId, long id, long sent) {}

  /** The index is zero-based in the original recipientIds list. */
  public record Skipped(int index, String reason) {}
}
