package app.relay.calendar.model.record;

import java.util.UUID;

public record Attendee(String handle, UUID session, String description) {}
