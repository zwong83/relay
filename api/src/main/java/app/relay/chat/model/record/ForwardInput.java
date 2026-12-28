package app.relay.chat.model.record;

import java.util.List;
import java.util.UUID;

public record ForwardInput(UUID requestId, List<Long> ids, List<String> peers) {}
