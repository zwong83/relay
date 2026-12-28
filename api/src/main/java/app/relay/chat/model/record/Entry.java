package app.relay.chat.model.record;

import app.relay.calendar.model.record.Card;
import app.relay.emoji.model.record.Reaction;
import java.util.List;
import java.util.UUID;

public record Entry(
    long id,
    String author,
    String name,
    UUID requestId,
    String body,
    String emojiColor,
    long time,
    long editedAt,
    boolean recalled,
    boolean pinned,
    boolean forwarded,
    Quote reply,
    List<Attachment> attachments,
    List<Reaction> reactions,
    List<Span> mentions,
    Receipt receipt,
    Card meeting) {}
