package app.relay.calls.model.record;

import java.util.UUID;

public record State(UUID id, String peer, boolean video, boolean incoming, String answer) {}
