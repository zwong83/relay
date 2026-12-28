package app.relay.calendar.model.record;

public record InvitationPost(
    String channel, String author, String requestId, String body, long sentAt, String eventId) {}
