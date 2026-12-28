package app.relay.chat.model.record;

import java.util.UUID;

public record Submission(UUID requestId, String body, Long replyId, String emojiColor) {}
