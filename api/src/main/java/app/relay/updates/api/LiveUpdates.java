package app.relay.updates.api;

import java.util.UUID;

public interface LiveUpdates {
  record Changed(String... handles) {}

  record Revoked(String handle) {}

  record Typing(String... handles) {}

  UUID topic(String handle);

  void notifyUsers(String... handles);

  void revoked(String handle);

  void typing(String... handles);
}
