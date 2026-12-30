package app.relay.sdk;

/**
 * A stored notification, with its original application event ID and timestamp in Unix milliseconds.
 */
public record Receipt(long id, long sent, String channelId, String recipientId, String eventId) {}
