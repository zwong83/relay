package app.relay.access.domain;

public class SessionRequiredException extends RuntimeException {
  public SessionRequiredException() {
    super("Sign in again.");
  }
}
