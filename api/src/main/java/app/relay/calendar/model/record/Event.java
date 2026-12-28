package app.relay.calendar.model.record;

import java.util.List;

public record Event(
    String id,
    String kind,
    String title,
    String description,
    String location,
    long start,
    long end,
    int alertMinutes,
    String organizer,
    List<Participant> participants) {}
