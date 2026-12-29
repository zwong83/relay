package app.relay.notifications.application.service.impl;

import static app.relay.notifications.domain.Layout.string;
import static app.relay.shared.domain.Rules.check;

import app.relay.access.application.service.AccessService;
import app.relay.notifications.api.NotificationInbox;
import app.relay.notifications.application.service.NotificationService;
import app.relay.notifications.domain.Layout;
import app.relay.notifications.domain.StandardCard;
import app.relay.notifications.domain.repository.NotificationRepository;
import app.relay.shared.domain.ConflictException;
import app.relay.shared.domain.Keys;
import app.relay.updates.api.LiveUpdates;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(timeout = 12)
public class NotificationServiceImpl implements NotificationService, NotificationInbox {
  private final AccessService access;
  private final NotificationRepository repository;
  private final TextEncryptor content;
  private final ObjectMapper json;
  private final Clock clock;
  private final LiveUpdates live;

  public NotificationServiceImpl(
      AccessService access,
      NotificationRepository repository,
      TextEncryptor content,
      ObjectMapper json,
      Clock clock,
      LiveUpdates live) {
    this.access = access;
    this.repository = repository;
    this.content = content;
    this.json = json;
    this.clock = clock;
    this.live = live;
  }

  private JsonNode decrypt(Object encrypted) {
    try {
      return json.readTree(content.decrypt((String) encrypted));
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Invalid stored notification.");
    }
  }

  private String authenticate(String bearer) {
    String app =
        bearer.matches("Bearer relay_[0-9a-f]{64}")
            ? repository.authenticate(Keys.hash(bearer.substring(7)))
            : null;
    if (app == null)
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid application token.");
    return app;
  }

  private String managedApp(JsonNode input) {
    String app = string(input, "appId", 36, true);
    check(repository.lockApp(app) != null, "Application unavailable.");
    return app;
  }

  @Override
  public List<String> assignments(String me) {
    return repository.assignments(me);
  }

  @Override
  public Object studio() {
    String actor = access.me();
    boolean reviewer = access.isReviewer(actor);
    var apps = repository.apps(actor, reviewer);
    check(reviewer || !apps.isEmpty(), "Notification studio access required.");
    for (var app : apps) {
      String id = (String) app.get("id");
      if (!reviewer) app.remove("enabled");
      app.put("maintainers", repository.maintainers(id));
      app.put("channels", repository.channels(id));
      var templates = repository.templates(id);
      for (var t : templates) t.put("layout", decrypt(t.get("layout")));
      app.put("templates", templates);
    }
    return apps;
  }

  // The application lock serializes permission checks with membership changes.
  private boolean requireEditor(String actor, String app) {
    boolean reviewer = access.isReviewer(actor);
    check(reviewer || assignments(actor).contains(app), "Application unavailable.");
    return reviewer;
  }

  @Override
  public Object configure(JsonNode input) {
    String action = string(input, "action", 20, true);
    String actor = access.admin();
    String id = action.equals("create") ? UUID.randomUUID().toString() : managedApp(input);
    String token = "";
    switch (action) {
      case "create" -> repository.createApp(id, string(input, "name", 64, true));
      case "add-maintainer", "remove-maintainer" -> {
        String handle = string(input, "handle", 30, true);
        if (action.equals("add-maintainer")) {
          access.active(handle);
          check(repository.addMaintainer(id, handle) == 1, "This person already has access.");
        } else {
          check(repository.removeMaintainer(id, handle) == 1, "Maintainer unavailable.");
        }
        live.notifyUsers(handle);
        access.log(actor, "notification-" + action, id + "/" + handle, false);
        return Map.of("id", id);
      }
      case "issue" -> {
        token = "relay_" + Keys.randomKey();
        repository.token(id, Keys.hash(token));
      }
      case "revoke" -> repository.token(id, null);
      default -> check(false, "Unknown application action.");
    }
    access.log(actor, "notification-app-" + action, id, false);
    return Map.of("id", id, "token", token);
  }

  @Override
  public Object save(JsonNode input) {
    String actor = access.me();
    String app = managedApp(input);
    boolean reviewer = requireEditor(actor, app);
    String channelId = input.path("channelId").asText(null);
    if (channelId != null && (!reviewer || input.has("revision"))) {
      var current = owned(app, channelId);
      var revision = input.path("revision");
      check(
          revision.isIntegralNumber()
              && revision.canConvertToLong()
              && revision.longValue() == (long) current.get("revision"),
          "This channel changed. Reload the latest version before saving.");
    }
    var channel = saveChannel(app, channelId, input.path("profile"));
    var revision = owned(app, channel).get("revision");
    if (!input.has("template")) {
      check(!input.has("templateId"), "Template content required.");
      access.log(actor, "notification-channel", channel, false);
      return Map.of("channelId", channel, "revision", revision);
    }
    var id =
        saveTemplate(app, channel, input.path("templateId").asText(null), input.path("template"));
    access.log(actor, "notification-template", id, false);
    return Map.of("channelId", channel, "templateId", id, "revision", revision);
  }

  @Override
  public Object channel(String bearer, String id, JsonNode input) {
    return Map.of("id", saveChannel(authenticate(bearer), id, input));
  }

  private Map<String, Object> owned(String app, String channel) {
    var row = repository.channel(app, channel);
    check(row != null, "Channel unavailable.");
    return row;
  }

  private String saveChannel(String app, String id, JsonNode input) {
    check(input.isObject(), "Profile required.");
    var current = id == null ? Map.<String, Object>of() : owned(app, id);
    String name =
        id == null || input.has("name")
            ? string(input, "name", 64, true)
            : (String) current.get("name");
    String description =
        input.has("description")
            ? string(input, "description", 300, false)
            : (String) current.getOrDefault("description", "");
    String avatar =
        input.has("avatar")
            ? Layout.image(string(input, "avatar", 64000, false))
            : (String) current.getOrDefault("avatar", "");
    if (id == null) {
      check(repository.channels(app).size() < 20, "Application channel limit reached.");
      id = "n-" + UUID.randomUUID();
      repository.createChannel(id, app, name, description, avatar);
    } else {
      repository.updateChannel(id, name, description, avatar);
      live.notifyUsers(repository.subscribers(id).toArray(String[]::new));
    }
    return id;
  }

  @Override
  public Object template(String bearer, String id, JsonNode input) {
    String app = authenticate(bearer);
    String channel = string(input, "channelId", 38, true);
    String template = saveTemplate(app, channel, id, input);
    repository.touchChannel(channel);
    return Map.of("id", template);
  }

  private String saveTemplate(String app, String channel, String id, JsonNode input) {
    owned(app, channel);
    String name = string(input, "name", 64, true);
    String layout = content.encrypt(Layout.render(input, null).toString());
    if (id == null) {
      check(repository.templates(app).size() < 100, "Application template limit reached.");
      id = UUID.randomUUID().toString();
      repository.createTemplate(id, channel, name, layout);
    } else {
      check(repository.template(channel, id) != null, "Template unavailable.");
      repository.updateTemplate(id, name, layout);
    }
    return id;
  }

  private JsonNode resolve(String app, JsonNode input) {
    String channel = string(input, "channelId", 38, true);
    owned(app, channel);
    if (StandardCard.requested(input)) return StandardCard.render(input);
    JsonNode source = input;
    if (input.has("templateId")) {
      check(!input.has("rows") && !input.has("components"), "Choose a template or inline content.");
      var template = repository.template(channel, string(input, "templateId", 36, true));
      check(template != null, "Template unavailable.");
      source = decrypt(template.get("layout"));
    }
    return Layout.render(source, input.has("data") ? input.get("data") : json.createObjectNode());
  }

  @Override
  public Object preview(String bearer, JsonNode input) {
    return resolve(authenticate(bearer), input);
  }

  private record RecipientPlan(List<String> accepted, List<Map<String, Object>> skipped) {}

  private RecipientPlan selectRecipients(
      String app, String event, JsonNode targets, List<Map<String, Object>> rows) {
    boolean retry = !rows.isEmpty();
    // A retry must never deliver to someone skipped on the first attempt.
    Set<String> delivered = new HashSet<>();
    for (var row : rows) delivered.add((String) row.get("recipient"));
    Set<String> seen = new HashSet<>();
    List<String> accepted = new ArrayList<>();
    List<Map<String, Object>> skipped = new ArrayList<>();
    for (int i = 0; i < targets.size(); i++) {
      String handle = targets.get(i).textValue();
      String reason;
      if (handle == null || !handle.matches("[a-zA-Z0-9_.]{3,30}")) reason = "invalid";
      else if (!seen.add(handle)) reason = "duplicate";
      else if (retry ? !delivered.contains(handle) : !access.isActive(handle))
        reason = "unavailable";
      else {
        accepted.add(handle);
        continue;
      }
      skipped.add(Map.of("index", i, "reason", reason));
      if (!retry) {
        var audit =
            json.createObjectNode().put("eventId", event).put("index", i).put("reason", reason);
        if (!reason.equals("invalid")) audit.put("recipientId", handle);
        access.log(app, "notification-recipient-skipped", audit.toString(), false);
      }
    }
    return new RecipientPlan(accepted, skipped);
  }

  // Preserve the single-recipient 409 response while committing its skip audit entry.
  private static final class InvalidRecipient extends ConflictException {
    InvalidRecipient() {
      super("Recipient unavailable.");
    }
  }

  @Override
  @Transactional(timeout = 12, noRollbackFor = InvalidRecipient.class)
  public Object publish(String bearer, JsonNode input) {
    // The application lock serializes identical retries and token rotation.
    String app = authenticate(bearer);
    String event = string(input, "eventId", 128, true);
    check(event.length() <= 128, "Event ID too long.");
    boolean batch = input.has("recipientIds");
    check(!batch || !input.has("recipientId"), "Use recipientId or recipientIds, not both.");
    JsonNode targets =
        batch ? input.get("recipientIds") : json.createArrayNode().add(input.get("recipientId"));
    check(
        targets.isArray() && targets.size() >= 1 && targets.size() <= 100,
        "Provide 1 to 100 recipient IDs.");

    String fingerprint = Keys.hash(input.toString());
    var rows = repository.prior(app, event);
    boolean retry = !rows.isEmpty();
    if (retry)
      check(rows.getFirst().get("fingerprint").equals(fingerprint), "Event ID already used.");

    var plan = selectRecipients(app, event, targets, rows);
    if (!batch && plan.accepted().isEmpty()) throw new InvalidRecipient();
    if (!retry) {
      var snapshot = resolve(app, input);
      if (plan.accepted().isEmpty())
        return Map.of("delivered", List.of(), "skipped", plan.skipped());
      String channel = input.get("channelId").asText();
      long sent = clock.millis();
      String encrypted = content.encrypt(snapshot.toString());
      for (String recipient : plan.accepted()) {
        repository.ensureThread(channel, recipient);
        // A private delivery key preserves the existing unique constraint on (app, event_id).
        repository.publish(
            app,
            channel,
            recipient,
            batch ? UUID.randomUUID().toString() : event,
            batch ? event : null,
            fingerprint,
            sent,
            encrypted);
      }
      rows = repository.prior(app, event);
      for (var row : rows)
        access.log(app, "notification-published", row.get("id").toString(), false);
      live.notifyUsers(plan.accepted().toArray(String[]::new));
    }

    if (!batch) {
      var receipt = rows.getFirst();
      return Map.of("id", receipt.get("id"), "sent", receipt.get("sent"));
    }
    var receipts =
        rows.stream()
            .map(
                row ->
                    Map.of(
                        "recipientId",
                        row.get("recipient"),
                        "id",
                        row.get("id"),
                        "sent",
                        row.get("sent")))
            .toList();
    return Map.of("delivered", receipts, "skipped", plan.skipped());
  }

  @Override
  public Object receipt(String bearer, long id) {
    var row = repository.receipt(authenticate(bearer), id);
    check(row != null, "Notification unavailable.");
    return Map.of(
        "id",
        id,
        "sent",
        row.get("sent"),
        "eventId",
        row.get("event_id"),
        "channelId",
        row.get("channel"),
        "recipientId",
        row.get("recipient"));
  }

  @Override
  public List<Map<String, Object>> inbox(String me) {
    var threads = repository.threads(me);
    for (var thread : threads) {
      thread.put("kind", "notification");
      thread.put("state", "connected");
      thread.put("pinnedAt", thread.remove("pinned_at"));
      thread.put("messages", history(me, (String) thread.get("peer"), Long.MAX_VALUE));
    }
    return threads;
  }

  @Override
  public List<Map<String, Object>> history(String me, String channel, long before) {
    var messages = repository.history(channel, me, before);
    Collections.reverse(messages);
    for (var message : messages) {
      var snapshot = decrypt(message.remove("snapshot"));
      message.put("notification", snapshot);
      message.put(
          "body",
          "standard".equals(snapshot.path("kind").asText())
              ? StandardCard.preview(snapshot)
              : Layout.preview(snapshot));
      message.put("time", message.remove("sent"));
      message.put("author", channel);
      message.put("requestId", "notification-" + message.get("id"));
    }
    return messages;
  }

  private void changed(String me, int count) {
    check(count == 1, "Notification unavailable.");
    live.notifyUsers(me);
  }

  @Override
  public void read(String me, String channel, long id) {
    changed(me, repository.read(channel, me, id));
  }

  @Override
  public void mute(String me, String channel, boolean muted) {
    changed(me, repository.mute(channel, me, muted));
  }

  @Override
  public void pin(String me, String channel, boolean pinned) {
    changed(me, repository.pin(channel, me, pinned ? clock.millis() : 0));
  }
}
