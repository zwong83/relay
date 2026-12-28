package app.relay.calendar.model.record;

import java.util.List;

public record Input(
    String kind,
    String title,
    String description,
    String location,
    Long start,
    Long end,
    String zone,
    Integer alertMinutes,
    List<String> participants) {}
