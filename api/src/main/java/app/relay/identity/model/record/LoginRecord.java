package app.relay.identity.model.record;

public record LoginRecord(String handle, String secret, long deletion, long suspendedUntil) {}
