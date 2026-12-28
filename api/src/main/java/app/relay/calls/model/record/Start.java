package app.relay.calls.model.record;

import java.util.UUID;

public record Start(UUID client, String peer, boolean video, String offer) {}
