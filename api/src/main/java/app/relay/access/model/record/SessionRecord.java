package app.relay.access.model.record;

public record SessionRecord(String handle, long suspendedUntil, boolean limited, long lastUsed) {}
