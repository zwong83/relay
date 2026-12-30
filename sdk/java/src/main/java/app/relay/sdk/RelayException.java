package app.relay.sdk;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/** A rejected request, transport failure, or malformed Relay response. */
public final class RelayException extends RuntimeException {
  private final int statusCode;
  private final Instant retryAfter;

  RelayException(int statusCode, String message, Throwable cause) {
    this(statusCode, message, cause, null);
  }

  RelayException(int statusCode, String message, Throwable cause, String retryHeader) {
    super(message, cause);
    this.statusCode = statusCode;
    retryAfter = parseRetryAfter(retryHeader);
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
