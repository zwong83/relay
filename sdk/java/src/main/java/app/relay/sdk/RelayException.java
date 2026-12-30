package app.relay.sdk;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/** A rejected request, transport failure, or malformed Relay response. */
public final class RelayException extends RuntimeException {
  private final int statusCode;
  private final Instant retryAfter;
  private final BrokerFailure brokerFailure;

  RelayException(int statusCode, String message, Throwable cause) {
    this(statusCode, message, cause, null);
  }

  RelayException(int statusCode, String message, Throwable cause, String retryHeader) {
    super(message, cause);
    this.statusCode = statusCode;
    retryAfter = parseRetryAfter(retryHeader);
    brokerFailure = null;
  }

  RelayException(BrokerFailure failure, Throwable cause) {
    super(failure.message(), cause);
    brokerFailure = failure;
    statusCode = 0;
    retryAfter = null;
  }

  /** Present only for RabbitMQ failures. No HTTP status is assigned to broker errors. */
  public Optional<BrokerFailure> brokerFailure() {
    return Optional.ofNullable(brokerFailure);
  }

  public enum BrokerFailure {
    CONNECTION(7201, "RabbitMQ connection failed", true),
    TIMEOUT(7202, "RabbitMQ confirmation or connection timed out", true),
    NACK(7203, "RabbitMQ rejected the publish", true),
    UNROUTABLE(7204, "RabbitMQ could not route the notification", false),
    ACCESS(7205, "RabbitMQ authentication or permission denied", false),
    EXCHANGE(7206, "RabbitMQ exchange unavailable or misconfigured", false),
    TLS(7207, "RabbitMQ TLS verification failed", false),
    INTERRUPTED(7208, "RabbitMQ publish interrupted", true);

    private final int code;
    private final String message;
    private final boolean retryable;

    BrokerFailure(int code, String message, boolean retryable) {
      this.code = code;
      this.message = message;
      this.retryable = retryable;
    }

    public int code() {
      return code;
    }

    public String message() {
      return message;
    }

    public boolean retryable() {
      return retryable;
    }
  }

  /** Earliest server-requested retry time, if a valid Retry-After header was present. */
  public Optional<Instant> retryAfter() {
    return Optional.ofNullable(retryAfter);
  }

  private static Instant parseRetryAfter(String value) {
    if (value == null) return null;
    try {
      if (value.matches("[0-9]+")) return Instant.now().plusSeconds(Long.parseLong(value));
      return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
    } catch (DateTimeException | NumberFormatException | ArithmeticException ignored) {
      return null;
    }
  }

  /** HTTP status, or zero when the request failed before receiving a response. */
  public int statusCode() {
    return statusCode;
  }
}
