package app.relay.chat.domain.repository;

import app.relay.chat.model.record.Attachment;
import app.relay.chat.model.record.ReadPosition;
import app.relay.chat.model.record.ReceiptCount;
import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface ChatRepository {

  Long membershipPeriod(String room, String member);

  List<Map<String, Object>> activeTypist(String handle, String token, long now, long cutoff);

  boolean isCurrentMember(String room, String member, long period);

  Long roomStatus(String room, boolean lock);

  Long membershipStart(String member, String room);

  String directLink(String first, String second, boolean lock);

  List<ReceiptCount> receiptCounts(Collection<Long> ids);

  List<Map<String, Object>> quotedPost(long id, String channel, long since);

  List<Attachment> attachmentMetadata(long postId);

  boolean isPinned(String reader, long postId);

  List<Map<String, Object>> history(String channel, long since, long before, String reader);

  ReadPosition position(String reader, String channel);

  List<Map<String, Object>> pinnedPosts(String reader, String channel, long since);

  long unreadCount(String channel, long after, String reader);

  boolean hasUnreadMention(long period, long after, String reader);

  Map<String, Object> account(String handle);

  List<Map<String, Object>> contacts(String handle);

  boolean hasPosts(String channel);

  List<Map<String, Object>> rooms(String member, long cutoff);

  List<Map<String, Object>> members(String room);

  List<Map<String, Object>> joinRequests(String room);

  List<String> invitedHandles(String room, long now);

  List<Map<String, Object>> invitations(String handle, long now);

  boolean hasVisibleSubmission(String channel, String author, String requestId, long since);

  List<Map<String, Object>> submission(String channel, String author, String requestId);

  int insertPost(
      String channel,
      String author,
      String requestId,
      String body,
      long sentAt,
      Long replyId,
      String emojiColor,
      boolean forwarded);

  Long submissionId(String channel, String author, String requestId);

  Map<String, Object> visiblePost(long id, String channel, long since, String reader, boolean lock);

  Long requirePost(long id, String channel, long since);

  long pinnedCount(String reader, String channel, long since);

  boolean hasPin(String reader, long postId);

  boolean hasMark(String reader, long postId);

  int insertMark(String reader, long postId);

  int hidePost(String reader, long postId);

  int pinPost(boolean pinned, String reader, long postId);

  boolean hasAttachments(long postId);

  int deleteMentions(long postId);

  int editPost(String body, long editedAt, long id);

  int recallPost(String body, long id);

  int deleteAttachments(long postId);

  int deleteReactions(long postId);

  int unpinForEveryone(long postId);

  List<Map<String, Object>> lookupPost(long id, String channel, long since, String reader);

  boolean hasSubmission(String channel, String author, String requestId);

  List<Map<String, Object>> attachments(long postId);

  int insertAttachment(
      String id, long postId, String name, String mediaType, long size, String content);

  Map<String, Object> attachment(String id);

  int mute(boolean muted, String room, String member);

  int pinThread(long at, String reader, String channel, boolean pinned);

  boolean hasPosition(String reader, String channel);

  int insertPin(String reader, String channel, long at);

  boolean containsPost(String channel, long id);

  int advancePosition(long id, String reader, String channel);

  int insertPosition(String reader, String channel, long id);
}
