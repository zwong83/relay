package app.relay.chat.model.record;

import java.util.List;

public record BulkAction(List<Long> ids, String action, String body) {}
