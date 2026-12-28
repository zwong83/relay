package app.relay.chat.infrastructure.mapper;

import app.relay.chat.model.record.Attachment;
import app.relay.chat.model.record.ReadPosition;
import app.relay.chat.model.record.ReceiptCount;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ChatMapper {

  List<Long> membershipPeriod(@Param("room") String room, @Param("member") String member);

  List<Map<String, Object>> activeTypist(
      @Param("handle") String handle,
      @Param("token") String token,
      @Param("now") long now,
      @Param("cutoff") long cutoff);

  boolean isCurrentMember(
      @Param("room") String room, @Param("member") String member, @Param("period") long period);

  List<Long> roomStatus(@Param("room") String room, @Param("lock") boolean lock);

  List<Long> membershipStart(@Param("member") String member, @Param("room") String room);

  List<String> directLink(
      @Param("first") String first, @Param("second") String second, @Param("lock") boolean lock);

  List<ReceiptCount> receiptCounts(@Param("ids") Collection<Long> ids);

  List<Map<String, Object>> quotedPost(
      @Param("id") long id, @Param("channel") String channel, @Param("since") long since);

  List<Attachment> attachmentMetadata(@Param("postId") long postId);

  boolean isPinned(@Param("reader") String reader, @Param("postId") long postId);

  List<Map<String, Object>> history(
      @Param("channel") String channel,
      @Param("since") long since,
      @Param("before") long before,
      @Param("reader") String reader);

  List<ReadPosition> position(@Param("reader") String reader, @Param("channel") String channel);

  List<Map<String, Object>> pinnedPosts(
      @Param("reader") String reader, @Param("channel") String channel, @Param("since") long since);

  long unreadCount(
      @Param("channel") String channel, @Param("after") long after, @Param("reader") String reader);

  boolean hasUnreadMention(
      @Param("period") long period, @Param("after") long after, @Param("reader") String reader);

  List<Map<String, Object>> account(@Param("handle") String handle);

  List<Map<String, Object>> contacts(@Param("handle") String handle);

  boolean hasPosts(@Param("channel") String channel);

  List<Map<String, Object>> rooms(@Param("member") String member, @Param("cutoff") long cutoff);

  List<Map<String, Object>> members(@Param("room") String room);

  List<Map<String, Object>> joinRequests(@Param("room") String room);

  List<String> invitedHandles(@Param("room") String room, @Param("now") long now);

  List<Map<String, Object>> invitations(@Param("handle") String handle, @Param("now") long now);

  boolean hasVisibleSubmission(
      @Param("channel") String channel,
      @Param("author") String author,
      @Param("requestId") String requestId,
      @Param("since") long since);

  List<Map<String, Object>> submission(
      @Param("channel") String channel,
      @Param("author") String author,
      @Param("requestId") String requestId);

  int insertPost(
      @Param("channel") String channel,
      @Param("author") String author,
      @Param("requestId") String requestId,
      @Param("body") String body,
      @Param("sentAt") long sentAt,
      @Param("replyId") Long replyId,
      @Param("emojiColor") String emojiColor,
      @Param("forwarded") boolean forwarded);

  List<Long> submissionId(
      @Param("channel") String channel,
      @Param("author") String author,
      @Param("requestId") String requestId);

  List<Map<String, Object>> visiblePost(
      @Param("id") long id,
      @Param("channel") String channel,
      @Param("since") long since,
      @Param("reader") String reader,
      @Param("lock") boolean lock);

  List<Long> requirePost(
      @Param("id") long id, @Param("channel") String channel, @Param("since") long since);

  long pinnedCount(
      @Param("reader") String reader, @Param("channel") String channel, @Param("since") long since);

  boolean hasPin(@Param("reader") String reader, @Param("postId") long postId);

  boolean hasMark(@Param("reader") String reader, @Param("postId") long postId);

  int insertMark(@Param("reader") String reader, @Param("postId") long postId);

  int hidePost(@Param("reader") String reader, @Param("postId") long postId);

  int pinPost(
      @Param("pinned") boolean pinned,
      @Param("reader") String reader,
      @Param("postId") long postId);

  boolean hasAttachments(@Param("postId") long postId);

  int deleteMentions(@Param("postId") long postId);

  int editPost(@Param("body") String body, @Param("editedAt") long editedAt, @Param("id") long id);

  int recallPost(@Param("body") String body, @Param("id") long id);

  int deleteAttachments(@Param("postId") long postId);

  int deleteReactions(@Param("postId") long postId);

  int unpinForEveryone(@Param("postId") long postId);

  List<Map<String, Object>> lookupPost(
      @Param("id") long id,
      @Param("channel") String channel,
      @Param("since") long since,
      @Param("reader") String reader);

  boolean hasSubmission(
      @Param("channel") String channel,
      @Param("author") String author,
      @Param("requestId") String requestId);

  List<Map<String, Object>> attachments(@Param("postId") long postId);

  int insertAttachment(
      @Param("id") String id,
      @Param("postId") long postId,
      @Param("name") String name,
      @Param("mediaType") String mediaType,
      @Param("size") long size,
      @Param("content") String content);

  List<Map<String, Object>> attachment(@Param("id") String id);

  int mute(
      @Param("muted") boolean muted, @Param("room") String room, @Param("member") String member);

  int pinThread(
      @Param("at") long at,
      @Param("reader") String reader,
      @Param("channel") String channel,
      @Param("pinned") boolean pinned);

  boolean hasPosition(@Param("reader") String reader, @Param("channel") String channel);

  int insertPin(
      @Param("reader") String reader, @Param("channel") String channel, @Param("at") long at);

  boolean containsPost(@Param("channel") String channel, @Param("id") long id);

  int advancePosition(
      @Param("id") long id, @Param("reader") String reader, @Param("channel") String channel);

  int insertPosition(
      @Param("reader") String reader, @Param("channel") String channel, @Param("id") long id);
}
