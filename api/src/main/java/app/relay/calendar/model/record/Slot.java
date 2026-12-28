package app.relay.calendar.model.record;

import java.util.List;

public record Slot(List<String> participants, Long start, Long end, String zone) {}
