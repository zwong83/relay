package app.relay.chat.application.service.impl;

import static app.relay.shared.domain.DirectChannel.channel;
import static app.relay.shared.domain.DirectChannel.first;
import static app.relay.shared.domain.DirectChannel.last;
import static app.relay.shared.domain.Rules.DAY;
import static app.relay.shared.domain.Rules.check;
import static app.relay.shared.domain.Rules.field;

import app.relay.access.application.service.AccessService;
import app.relay.calendar.api.MeetingQueries;
import app.relay.calendar.model.record.Card;
import app.relay.chat.application.service.ChatService;
import app.relay.chat.application.service.MentionService;
import app.relay.chat.application.service.TypingPresence;
import app.relay.chat.domain.repository.ChatRepository;
import app.relay.chat.model.record.Attachment;
import app.relay.chat.model.record.BulkAction;
import app.relay.chat.model.record.Download;
import app.relay.chat.model.record.Entry;
import app.relay.chat.model.record.ForwardInput;
import app.relay.chat.model.record.MessageAction;
import app.relay.chat.model.record.MessageIds;
import app.relay.chat.model.record.MuteInput;
import app.relay.chat.model.record.PinInput;
import app.relay.chat.model.record.Quote;
import app.relay.chat.model.record.Receipt;
import app.relay.chat.model.record.Submission;
import app.relay.chat.model.record.TypingInput;
import app.relay.chat.model.record.Typist;
import app.relay.contacts.api.ContactQueries;
import app.relay.emoji.api.Reactions;
import app.relay.emoji.model.record.Reaction;
import app.relay.emoji.model.record.Symbol;
import app.relay.groups.api.GroupAccess;
import app.relay.notifications.api.NotificationInbox;
import app.relay.shared.application.Upload;
import app.relay.updates.api.LiveUpdates;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ChatServiceImpl implements ChatService {
  private final ChatRepository repository;
  private final Clock clock;
  private final TextEncryptor content;
  private final AccessService access;
  private final LiveUpdates live;
  private final GroupAccess groups;
  private final ContactQueries contacts;
  private final TypingPresence typing;
  private final Reactions emoji;
  private final MentionService mentions;
  private final MeetingQueries schedule;
  private final NotificationInbox notifications;

  public ChatServiceImpl(
      ChatRepository repository,
      Clock clock,
      TextEncryptor content,
      AccessService access,
      LiveUpdates live,
      GroupAccess groups,
      ContactQueries contacts,
      TypingPresence typing,
      Reactions emoji,
      MentionService mentions,
      MeetingQueries schedule,
      NotificationInbox notifications) {
    this.notifications = notifications;
    this.repository = repository;
    this.clock = clock;
    this.content = content;
    this.access = access;
    this.live = live;
    this.groups = groups;
    this.contacts = contacts;
    this.typing = typing;
    this.emoji = emoji;
    this.mentions = mentions;
    this.schedule = schedule;
  }

  record Window(String channel, long since, boolean closed) {}

  private void requireMessaging(String me, String peer, Window w) {
    check(!w.closed, "This group is archived.");
    if (!peer.startsWith("g-")) {
      access.active(peer);
      check(access.connected(me, peer) && !access.blocked(me, peer), "Messaging unavailable.");
    }
  }

  @Override
  public void typing(String peer, TypingInput input) {
    var me = access.me();
    var w = access(me, peer, false);
    requireMessaging(me, peer, w);
    check(input.clientId() != null && input.active() != null, "Typing identity required.");
    long period = peer.startsWith("g-") ? repository.membershipPeriod(peer, me) : 0;
    typing.update(
        new TypingPresence.Key(w.channel, access.token(), input.clientId()),
        me,
        period,
        input.active());
    var recipients = peer.startsWith("g-") ? groups.members(peer) : List.of(peer);
    live.typing(recipients.toArray(String[]::new));
  }

  @Override
  public List<Typist> typists(String peer) {
    var me = access.me();
    var w = access(me, peer, false);
    requireMessaging(me, peer, w);
    var result = new TreeMap<String, Typist>();
    typing
        .current(w.channel)
        .forEach(
            (key, activity) -> {
              if (activity.handle().equals(me)) return;
              var accounts =
                  repository.activeTypist(
                      activity.handle(), key.token(), clock.millis(), clock.millis() - 30 * DAY);
              if (accounts.isEmpty()) return;
              if (peer.startsWith("g-")
                  && !repository.isCurrentMember(peer, activity.handle(), activity.period()))
                return;
              var person = accounts.getFirst();
              result.put(
                  activity.handle(),
                  new Typist(
                      activity.handle(),
                      (String) person.get("display_name"),
                      Math.max(0, activity.until() - clock.millis())));
            });
    return new ArrayList<>(result.values());
  }

  private Window access(String me, String peer, boolean lock) {
    check(!peer.startsWith("n-"), "Notifications are read-only.");
    if (peer.startsWith("g-")) {
      long closed = repository.roomStatus(peer, lock);
      check(closed == 0 || closed > clock.millis() - 30 * DAY, "Archive expired.");
      return new Window(peer, repository.membershipStart(me, peer), closed != 0);
    }
    repository.directLink(first(me, peer), last(me, peer), lock);
    return new Window(channel(me, peer), 0, false);
  }

  private Map<Long, Receipt> receipts(List<Long> ids) {
    if (ids.isEmpty()) return Map.of();
    var result = new HashMap<Long, Receipt>();
    for (var row : repository.receiptCounts(ids)) {
      int read = Math.toIntExact(row.readers());
      result.put(row.postId(), new Receipt(read, Math.toIntExact(row.total()) - read));
    }
    return result;
  }

  private List<Entry> entries(List<Map<String, Object>> rows, String me, Window w) {
    var ids = rows.stream().map(row -> (Long) row.get("id")).toList();
    var reactions = emoji.forPosts(ids);
    boolean group = w.channel.startsWith("g-");
    Map<Long, Set<String>> recipients = group ? mentions.recipients(ids) : Map.of();
    Map<Long, Receipt> counts = group ? receipts(ids) : Map.of();
    var cards =
        schedule.cards(
            me,
            w.channel,
            rows.stream()
                .map(row -> (String) row.get("meeting_id"))
                .filter(Objects::nonNull)
                .toList());
    return rows.stream()
        .map(
            row ->
                entry(
                    row,
                    me,
                    w,
                    reactions.getOrDefault(row.get("id"), List.of()),
                    recipients.getOrDefault(row.get("id"), Set.of()),
                    counts.get(row.get("id")),
                    row.get("meeting_id") instanceof String meeting
                        ? cards.getOrDefault(meeting, Card.inactive("cancelled"))
                        : null))
        .toList();
  }

  private Entry entry(
      Map<String, Object> row,
      String me,
      Window w,
      List<Reaction> reactions,
      Set<String> recipients,
      Receipt receipt,
      Card meeting) {
    long id = ((Number) row.get("id")).longValue();
    boolean recalled = (boolean) row.get("recalled");
    Quote quote = null;
    if (row.get("reply_id") instanceof Number ref) {
      var replies = repository.quotedPost(ref.longValue(), w.channel, w.since);
      if (!replies.isEmpty()) {
        var reply = replies.getFirst();
        boolean removed = (boolean) reply.get("recalled");
        quote =
            new Quote(
                ref.longValue(),
                (String) reply.get("display_name"),
                removed ? "Message recalled" : content.decrypt((String) reply.get("body")),
                removed);
      }
    }
    List<Attachment> files = recalled ? List.of() : repository.attachmentMetadata(id);
    String body = recalled ? "" : content.decrypt((String) row.get("body"));
    return new Entry(
        id,
        (String) row.get("author"),
        (String) row.get("display_name"),
        UUID.fromString((String) row.get("request_id")),
        body,
        recalled ? null : (String) row.get("emoji_color"),
        ((Number) row.get("sent_at")).longValue(),
        ((Number) row.get("edited_at")).longValue(),
        recalled,
        repository.isPinned(me, id),
        (boolean) row.get("forwarded"),
        recalled ? null : quote,
        files,
        recalled ? List.of() : reactions,
        mentions.spans(body, me, recipients),
        receipt,
        recalled ? null : meeting);
  }

  List<Entry> page(Window w, long before, String me) {
    var rows = repository.history(w.channel, w.since, before, me);
    Collections.reverse(rows);
    return entries(rows, me, w);
  }

  @Override
  public List<?> older(String peer, long before) {
    var me = access.me();
    if (peer.startsWith("n-")) return notifications.history(me, peer, before);
    return page(access(me, peer, false), before, me);
  }

  private void load(Map<String, Object> view, String me, Window w) {
    var position = repository.position(me, w.channel);
    long seen = position.seen();
    view.put("pinnedAt", position.pinnedAt());
    var messages = page(w, Long.MAX_VALUE, me);
    view.put("seen", seen);
    view.put("messages", messages);
    view.put("pinnedMessages", entries(repository.pinnedPosts(me, w.channel, w.since), me, w));
    view.put("unread", repository.unreadCount(w.channel, Math.max(w.since, seen), me));
    if (view.get("period_id") instanceof Long period)
      view.put("unreadMention", repository.hasUnreadMention(period, Math.max(w.since, seen), me));
  }

  @Transactional(isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  @Override
  public Object inbox() {
    var me = access.session(true);
    var self = repository.account(me);
    if ((long) self.get("suspended_until") > clock.millis())
      return Map.of("self", self, "restricted", true);
    var threads = new ArrayList<Map<String, Object>>();
    var profiles = repository.contacts(me);
    for (var p : profiles) {
      String peer = (String) p.get("handle");
      String state = contacts.state(me, peer, p);
      var w = new Window(channel(me, peer), 0, false);
      if (state.equals("none") && !repository.hasPosts(w.channel)) continue;
      var view = new HashMap<String, Object>();
      view.put("peer", peer);
      view.put("state", state);
      view.put("title", p.get("display_name"));
      if (state.equals("connected")) view.put("status", p.get("status"));
      view.put("avatar", p.get("avatar"));
      view.put("description", p.get("bio"));
      load(view, me, w);
      threads.add(view);
    }
    for (var view : repository.rooms(me, clock.millis() - 30 * DAY)) {
      String id = (String) view.get("peer");
      boolean closed = (long) view.get("closed") != 0;
      view.put("state", closed ? "archived" : "connected");
      view.put("members", repository.members(id));
      boolean owner = me.equals(view.get("owner_id"));
      if (!closed && (owner || Boolean.TRUE.equals(view.get("is_admin"))))
        view.put("requests", repository.joinRequests(id));
      if (owner) view.put("pending", repository.invitedHandles(id, clock.millis()));
      load(view, me, new Window(id, (long) view.get("since_id"), closed));
      threads.add(view);
    }
    self.put("notificationApps", notifications.assignments(me));
    threads.addAll(notifications.inbox(me));
    var invites = repository.invitations(me, clock.millis());
    return Map.of(
        "self",
        self,
        "threads",
        threads,
        "invites",
        invites,
        "topic",
        live.topic(me),
        "invitationCount",
        schedule.invitationCount(me),
        "meetingWindows",
        schedule.meetingWindows(me),
        "calendarAlerts",
        schedule.alerts(me));
  }

  @Override
  public Map<String, Boolean> receipt(String peer, UUID requestId) {
    var me = access.me();
    var w = access(me, peer, false);
    return Map.of(
        "accepted", repository.hasVisibleSubmission(w.channel, me, requestId.toString(), w.since));
  }

  @Override
  public long send(String peer, Submission input) {
    return submit(peer, input, false);
  }

  private long submit(String peer, Submission input, boolean files) {
    return submit(peer, input, files, false);
  }

  private long submit(String peer, Submission input, boolean files, boolean forwarded) {
    String me = access.me();
    check(input.body() != null, "Message text required.");
    field(input.body(), 4000, !files);
    if (input.emojiColor() != null) {
      var badge = new Symbol(input.body(), input.emojiColor()).badge();
      input = new Submission(input.requestId(), badge.emoji(), input.replyId(), badge.color());
    }
    check(input.requestId() != null, "Message identity required.");
    boolean group = peer.startsWith("g-");
    if (!group) access.lockPeople(me);
    Window w = access(me, peer, true);
    if (group) access.lockPeople(me);
    var previous = repository.submission(w.channel, me, input.requestId().toString());
    if (!previous.isEmpty()) {
      check(
          (long) previous.getFirst().get("id") > w.since
              && input.body().equals(content.decrypt((String) previous.getFirst().get("body")))
              && Objects.equals(previous.getFirst().get("emoji_color"), input.emojiColor())
              && Objects.equals(previous.getFirst().get("reply_id"), input.replyId()),
          "Original submission unavailable.");
      return (long) previous.getFirst().get("id");
    }
    requireMessaging(me, peer, w);
    if (input.replyId() != null) available(me, w, input.replyId(), false);
    repository.insertPost(
        w.channel,
        me,
        input.requestId().toString(),
        content.encrypt(input.body()),
        clock.millis(),
        input.replyId(),
        input.emojiColor(),
        forwarded);
    long id = repository.submissionId(w.channel, me, input.requestId().toString());
    if (group && !forwarded) mentions.save(peer, id, me, input.body());
    broadcast(peer, me);
    return id;
  }

  private Map<String, Object> available(String me, Window w, long id, boolean lock) {
    var row = repository.visiblePost(id, w.channel, w.since, me, lock);
    check(!(boolean) row.get("recalled"), "This message was recalled.");
    return row;
  }

  private void broadcast(String peer, String me) {
    if (peer.startsWith("g-")) groups.broadcast(peer);
    else live.notifyUsers(me, peer);
  }

  @Override
  public void react(String peer, long id, Symbol input) {
    var me = access.me();
    var w = access(me, peer, true);
    requireMessaging(me, peer, w);
    available(me, w, id, true);
    emoji.toggle(id, me, input);
    broadcast(peer, me);
  }

  @Override
  public void action(String peer, long id, MessageAction input) {
    var me = access.me();
    var w = access(me, peer, true);
    check(input.action() != null, "Choose a message action.");
    // Private deletion is also available for recalled messages and archived conversations.
    if (Set.of("delete", "pin", "unpin").contains(input.action())) {
      repository.requirePost(id, w.channel, w.since);
      if (input.action().equals("pin")) {
        available(me, w, id, false);
        check(
            repository.pinnedCount(me, w.channel, w.since) < 100 || repository.hasPin(me, id),
            "Unpin a message first (limit 100).");
      }
      if (!repository.hasMark(me, id)) repository.insertMark(me, id);
      if (input.action().equals("delete")) repository.hidePost(me, id);
      else repository.pinPost(input.action().equals("pin"), me, id);
      live.notifyUsers(me);
      return;
    }
    check(Set.of("edit", "recall").contains(input.action()), "Unknown message action.");
    requireMessaging(me, peer, w);
    var row = available(me, w, id, true);
    check(me.equals(row.get("author")), "Only the sender can change this message.");
    check(row.get("meeting_id") == null, "Manage the meeting from its event details.");
    if (input.action().equals("edit")) {
      check(row.get("emoji_color") == null, "Custom emoji cannot be edited.");
      check(input.body() != null, "Message text required.");
      field(input.body(), 4000, !repository.hasAttachments(id));
      if (peer.startsWith("g-")) {
        repository.deleteMentions(id);
        mentions.save(peer, id, me, input.body());
      }
      repository.editPost(content.encrypt(input.body()), clock.millis(), id);
    } else {
      repository.recallPost(content.encrypt(""), id);
      repository.deleteAttachments(id);
      repository.deleteReactions(id);
      repository.deleteMentions(id);
      repository.unpinForEveryone(id);
    }
    broadcast(peer, me);
  }

  @Override
  public void actions(String peer, BulkAction input) {
    check(
        input.ids() != null
            && !input.ids().isEmpty()
            && input.ids().size() <= 100
            && !input.ids().contains(null),
        "Choose between 1 and 100 messages.");
    for (long id : new TreeSet<>(input.ids()))
      action(peer, id, new MessageAction(input.action(), input.body()));
  }

  @Override
  public List<Entry> lookup(String peer, MessageIds input) {
    var me = access.me();
    var w = access(me, peer, false);
    check(
        input.ids() != null && input.ids().size() <= 1000 && !input.ids().contains(null),
        "Choose at most 1000 messages.");
    var result = new ArrayList<Map<String, Object>>();
    for (long id : new LinkedHashSet<>(input.ids())) {
      var rows = repository.lookupPost(id, w.channel, w.since, me);
      if (!rows.isEmpty()) result.add(rows.getFirst());
    }
    return entries(result, me, w);
  }

  @Override
  public long upload(String peer, UUID requestId, String body, Long replyId, List<Upload> files)
      throws IOException {
    var me = access.me();
    check(!files.isEmpty() && files.size() <= 100, "Choose between 1 and 100 files.");
    long total = 0;
    for (var file : files) {
      total += file.size();
      check(file.size() <= 10 * 1024 * 1024, "Each file must be 10 MB or smaller.");
      String name = field(file.name(), 500, true).replace('\\', '/');
      check(
          !name.startsWith("/")
              && !name.contains(":")
              && Arrays.stream(name.split("/", -1))
                  .noneMatch(part -> part.isBlank() || part.equals("..") || part.equals("."))
              && name.chars().noneMatch(Character::isISOControl),
          "Invalid file path.");
    }
    check(total <= 25 * 1024 * 1024, "Attachments must total 25 MB or less.");
    if (!peer.startsWith("g-")) access.lockPeople(me);
    var w = access(me, peer, true);
    boolean existing = repository.hasSubmission(w.channel, me, requestId.toString());
    long id = submit(peer, new Submission(requestId, body, replyId, null), true);
    var previous = repository.attachments(id);
    if (existing) {
      var remaining = new ArrayList<>(previous);
      for (var file : files) {
        String name = file.name().replace('\\', '/');
        String encoded = Base64.getEncoder().encodeToString(file.bytes());
        var match =
            remaining.stream()
                .filter(
                    row ->
                        name.equals(row.get("name"))
                            && encoded.equals(content.decrypt((String) row.get("content"))))
                .findFirst();
        check(match.isPresent(), "Original attachments differ. Check the message status.");
        remaining.remove(match.get());
      }
      check(remaining.isEmpty(), "Original attachments differ. Check the message status.");
      return id;
    }
    for (var file : files) {
      String type = Objects.requireNonNullElse(file.contentType(), "application/octet-stream");
      // Only raster images are previewed. All other types are downloaded as binary files.
      if (!Set.of("image/png", "image/jpeg", "image/gif", "image/webp", "image/avif")
          .contains(type)) type = "application/octet-stream";
      repository.insertAttachment(
          UUID.randomUUID().toString(),
          id,
          file.name().replace('\\', '/'),
          type,
          file.size(),
          content.encrypt(Base64.getEncoder().encodeToString(file.bytes())));
    }
    return id;
  }

  @Override
  public Download download(String peer, UUID id) {
    var me = access.me();
    var w = access(me, peer, false);
    var file = repository.attachment(id.toString());
    available(me, w, ((Number) file.get("post_id")).longValue(), false);
    String name = (String) file.get("name");
    name = name.substring(name.lastIndexOf('/') + 1);
    return new Download(
        name,
        (String) file.get("media_type"),
        Base64.getDecoder().decode(content.decrypt((String) file.get("content"))));
  }

  @Override
  public void forward(String peer, ForwardInput input) {
    var me = access.me();
    check(
        input.requestId() != null
            && input.ids() != null
            && !input.ids().isEmpty()
            && input.ids().size() <= 100
            && !input.ids().contains(null)
            && input.peers() != null
            && !input.peers().isEmpty()
            && input.peers().size() <= 20
            && input.peers().stream()
                .allMatch(destination -> destination != null && !destination.isBlank()),
        "Choose messages and recipients.");
    var source = access(me, peer, true);
    var ids = new TreeSet<>(input.ids());
    for (String destination : new TreeSet<>(input.peers())) {
      for (long id : ids) {
        var original = available(me, source, id, true);
        check(original.get("meeting_id") == null, "Meeting invitations cannot be forwarded.");
        var request =
            UUID.nameUUIDFromBytes(
                (input.requestId() + ":" + destination + ":" + id)
                    .getBytes(StandardCharsets.UTF_8));
        long next =
            submit(
                destination,
                new Submission(
                    request,
                    content.decrypt((String) original.get("body")),
                    null,
                    (String) original.get("emoji_color")),
                repository.hasAttachments(id),
                true);
        if (!repository.hasAttachments(next))
          for (var file : repository.attachments(id))
            repository.insertAttachment(
                UUID.randomUUID().toString(),
                next,
                (String) file.get("name"),
                (String) file.get("media_type"),
                (Long) file.get("size_bytes"),
                (String) file.get("content"));
      }
    }
  }

  @Override
  public void mute(String peer, MuteInput input) {
    String me = access.me();
    if (peer.startsWith("n-")) {
      check(input.muted() != null, "Choose whether to mute.");
      notifications.mute(me, peer, input.muted());
      return;
    }
    check(peer.startsWith("g-"), "Choose a group.");
    check(input.muted() != null, "Choose whether to mute this group.");
    var w = access(me, peer, true);
    requireMessaging(me, peer, w);
    if (repository.mute(input.muted(), peer, me) > 0) live.notifyUsers(me);
  }

  @Override
  public void pin(String peer, PinInput input) {
    var me = access.me();
    check(input.pinned() != null, "Choose whether to pin this conversation.");
    if (peer.startsWith("n-")) {
      notifications.pin(me, peer, input.pinned());
      return;
    }
    var w = access(me, peer, true);
    check(
        peer.startsWith("g-") || access.connected(me, peer) || repository.hasPosts(w.channel),
        "Conversation unavailable.");
    long at = input.pinned() ? clock.millis() : 0;
    int changed = repository.pinThread(at, me, w.channel, input.pinned());
    if (changed == 0) {
      if (!input.pinned() || repository.hasPosition(me, w.channel)) return;
      repository.insertPin(me, w.channel, at);
    }
    live.notifyUsers(me);
  }

  @Override
  public void read(String peer, long id) {
    String me = access.me();
    if (peer.startsWith("n-")) {
      notifications.read(me, peer, id);
      return;
    }
    var w = access(me, peer, true);
    check(id > w.since && repository.containsPost(w.channel, id), "Message unavailable.");
    if (repository.hasPosition(me, w.channel)) {
      if (repository.advancePosition(id, me, w.channel) == 0) return;
    } else repository.insertPosition(me, w.channel, id);
    if (peer.startsWith("g-")) live.notifyUsers(groups.members(peer).toArray(String[]::new));
    else live.notifyUsers(me);
  }
}
