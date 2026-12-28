package app.relay.chat.infrastructure.repository.impl;

import app.relay.chat.domain.repository.ChatRepository;
import app.relay.chat.infrastructure.mapper.ChatMapper;
import app.relay.chat.model.record.Attachment;
import app.relay.chat.model.record.ReadPosition;
import app.relay.chat.model.record.ReceiptCount;
import app.relay.shared.infrastructure.persistence.RequiredRow;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class ChatRepositoryImpl implements ChatRepository {
  private final ChatMapper mapper;

  public ChatRepositoryImpl(ChatMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public Long membershipPeriod(String room, String member) {
    return RequiredRow.single(mapper.membershipPeriod(room, member));
  }

  @Override
  public List<Map<String, Object>> activeTypist(
      String handle, String token, long now, long cutoff) {
    return mapper.activeTypist(handle, token, now, cutoff);
  }

  @Override
  public boolean isCurrentMember(String room, String member, long period) {
    return mapper.isCurrentMember(room, member, period);
  }

  @Override
  public Long roomStatus(String room, boolean lock) {
    return RequiredRow.single(mapper.roomStatus(room, lock));
  }

  @Override
  public Long membershipStart(String member, String room) {
    return RequiredRow.single(mapper.membershipStart(member, room));
  }

  @Override
  public String directLink(String first, String second, boolean lock) {
    return RequiredRow.single(mapper.directLink(first, second, lock));
  }

  @Override
  public List<ReceiptCount> receiptCounts(Collection<Long> ids) {
    return mapper.receiptCounts(ids);
  }

  @Override
  public List<Map<String, Object>> quotedPost(long id, String channel, long since) {
    return mapper.quotedPost(id, channel, since);
  }

  @Override
  public List<Attachment> attachmentMetadata(long postId) {
    return mapper.attachmentMetadata(postId);
  }

  @Override
  public boolean isPinned(String reader, long postId) {
    return mapper.isPinned(reader, postId);
  }

  @Override
  public List<Map<String, Object>> history(String channel, long since, long before, String reader) {
    return mapper.history(channel, since, before, reader);
  }

  @Override
  public ReadPosition position(String reader, String channel) {
    return RequiredRow.single(mapper.position(reader, channel));
  }

  @Override
  public List<Map<String, Object>> pinnedPosts(String reader, String channel, long since) {
    return mapper.pinnedPosts(reader, channel, since);
  }

  @Override
  public long unreadCount(String channel, long after, String reader) {
    return mapper.unreadCount(channel, after, reader);
  }

  @Override
  public boolean hasUnreadMention(long period, long after, String reader) {
    return mapper.hasUnreadMention(period, after, reader);
  }

  @Override
  public Map<String, Object> account(String handle) {
    return RequiredRow.single(mapper.account(handle));
  }

  @Override
  public List<Map<String, Object>> contacts(String handle) {
    return mapper.contacts(handle);
  }

  @Override
  public boolean hasPosts(String channel) {
    return mapper.hasPosts(channel);
  }

  @Override
  public List<Map<String, Object>> rooms(String member, long cutoff) {
    return mapper.rooms(member, cutoff);
  }

  @Override
  public List<Map<String, Object>> members(String room) {
    return mapper.members(room);
  }

  @Override
  public List<Map<String, Object>> joinRequests(String room) {
    return mapper.joinRequests(room);
  }

  @Override
  public List<String> invitedHandles(String room, long now) {
    return mapper.invitedHandles(room, now);
  }

  @Override
  public List<Map<String, Object>> invitations(String handle, long now) {
    return mapper.invitations(handle, now);
  }

  @Override
  public boolean hasVisibleSubmission(String channel, String author, String requestId, long since) {
    return mapper.hasVisibleSubmission(channel, author, requestId, since);
  }

  @Override
  public List<Map<String, Object>> submission(String channel, String author, String requestId) {
    return mapper.submission(channel, author, requestId);
  }

  @Override
  public int insertPost(
      String channel,
      String author,
      String requestId,
      String body,
      long sentAt,
      Long replyId,
      String emojiColor,
      boolean forwarded) {
    return mapper.insertPost(
        channel, author, requestId, body, sentAt, replyId, emojiColor, forwarded);
  }

  @Override
  public Long submissionId(String channel, String author, String requestId) {
    return RequiredRow.single(mapper.submissionId(channel, author, requestId));
  }

  @Override
  public Map<String, Object> visiblePost(
      long id, String channel, long since, String reader, boolean lock) {
    return RequiredRow.single(mapper.visiblePost(id, channel, since, reader, lock));
  }

  @Override
  public Long requirePost(long id, String channel, long since) {
    return RequiredRow.single(mapper.requirePost(id, channel, since));
  }

  @Override
  public long pinnedCount(String reader, String channel, long since) {
    return mapper.pinnedCount(reader, channel, since);
  }

  @Override
  public boolean hasPin(String reader, long postId) {
    return mapper.hasPin(reader, postId);
  }

  @Override
  public boolean hasMark(String reader, long postId) {
    return mapper.hasMark(reader, postId);
  }

  @Override
  public int insertMark(String reader, long postId) {
    return mapper.insertMark(reader, postId);
  }

  @Override
  public int hidePost(String reader, long postId) {
    return mapper.hidePost(reader, postId);
  }

  @Override
  public int pinPost(boolean pinned, String reader, long postId) {
    return mapper.pinPost(pinned, reader, postId);
  }

  @Override
  public boolean hasAttachments(long postId) {
    return mapper.hasAttachments(postId);
  }

  @Override
  public int deleteMentions(long postId) {
    return mapper.deleteMentions(postId);
  }

  @Override
  public int editPost(String body, long editedAt, long id) {
    return mapper.editPost(body, editedAt, id);
  }

  @Override
  public int recallPost(String body, long id) {
    return mapper.recallPost(body, id);
  }

  @Override
  public int deleteAttachments(long postId) {
    return mapper.deleteAttachments(postId);
  }

  @Override
  public int deleteReactions(long postId) {
    return mapper.deleteReactions(postId);
  }

  @Override
  public int unpinForEveryone(long postId) {
    return mapper.unpinForEveryone(postId);
  }

  @Override
  public List<Map<String, Object>> lookupPost(long id, String channel, long since, String reader) {
    return mapper.lookupPost(id, channel, since, reader);
  }

  @Override
  public boolean hasSubmission(String channel, String author, String requestId) {
    return mapper.hasSubmission(channel, author, requestId);
  }

  @Override
  public List<Map<String, Object>> attachments(long postId) {
    return mapper.attachments(postId);
  }

  @Override
  public int insertAttachment(
      String id, long postId, String name, String mediaType, long size, String content) {
    return mapper.insertAttachment(id, postId, name, mediaType, size, content);
  }

  @Override
  public Map<String, Object> attachment(String id) {
    return RequiredRow.single(mapper.attachment(id));
  }

  @Override
  public int mute(boolean muted, String room, String member) {
    return mapper.mute(muted, room, member);
  }

  @Override
  public int pinThread(long at, String reader, String channel, boolean pinned) {
    return mapper.pinThread(at, reader, channel, pinned);
  }

  @Override
  public boolean hasPosition(String reader, String channel) {
    return mapper.hasPosition(reader, channel);
  }

  @Override
  public int insertPin(String reader, String channel, long at) {
    return mapper.insertPin(reader, channel, at);
  }

  @Override
  public boolean containsPost(String channel, long id) {
    return mapper.containsPost(channel, id);
  }

  @Override
  public int advancePosition(long id, String reader, String channel) {
    return mapper.advancePosition(id, reader, channel);
  }

  @Override
  public int insertPosition(String reader, String channel, long id) {
    return mapper.insertPosition(reader, channel, id);
  }
}
