package app.relay.shared.domain.exception;

public class UnavailableException extends RuntimeException {
  public UnavailableException() {
    super("This item is unavailable or has changed.");
  }
}
