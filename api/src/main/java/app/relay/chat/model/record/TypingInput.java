package app.relay.chat.model.record;

import java.util.UUID;

public record TypingInput(UUID clientId, Boolean active) {}
