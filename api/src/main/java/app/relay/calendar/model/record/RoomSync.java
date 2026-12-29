package app.relay.calendar.model.record;

import java.util.Map;
import java.util.UUID;

public record RoomSync(UUID session, Map<UUID, String> descriptions) {}
