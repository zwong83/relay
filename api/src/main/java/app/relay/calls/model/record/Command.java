package app.relay.calls.model.record;

import java.util.UUID;

public record Command(UUID client, UUID id, String answer) {}
