package app.relay.notifications.application.service.impl;

import static app.relay.notifications.domain.Layout.string;
import static app.relay.shared.domain.Rules.check;

import app.relay.access.application.service.AccessService;
import app.relay.notifications.api.NotificationInbox;
import app.relay.notifications.application.service.NotificationService;
import app.relay.notifications.domain.Layout;
import app.relay.notifications.domain.StandardCard;
import app.relay.notifications.domain.repository.NotificationRepository;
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
  private static final int RECIPIENT_PAGE_SIZE = 50;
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
      app.put("sampleRecipient", repository.firstRecipient(id));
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
  public Object recipients(String appId, String query, int page) {
    requireEditor(access.me(), appId);
    check(page >= 1 && query.length() <= 100, "Invalid recipient search.");
    String term = query.strip();
    if (term.startsWith("@")) term = term.substring(1);
    int total = repository.recipientCount(appId, term);
    // A removal may have emptied the last page since the client loaded it.
    int current = Math.min(page, Math.max(1, Math.ceilDiv(total, RECIPIENT_PAGE_SIZE)));
    int offset = (current - 1) * RECIPIENT_PAGE_SIZE;
    return Map.of(
        "total",
        total,
        "page",
        current,
        "pageSize",
        RECIPIENT_PAGE_SIZE,
        "recipients",
        repository.recipients(appId, term, RECIPIENT_PAGE_SIZE, offset));
  }

  private String recipientHandle(JsonNode value) {
    check(
        value.isTextual() && value.asText().matches("[a-zA-Z0-9_.]{3,30}"),
        "Enter a valid Relay username.");
    return value.asText();
  }

  private Set<String> recipientHandles(JsonNode handles) {
    check(handles.isArray() && handles.size() <= 100, "Add up to 100 recipients per request.");
    var result = new LinkedHashSet<String>();
    for (var item : handles) result.add(recipientHandle(item));
    return result;
  }

  // Only check the requested names under the same lock used by publishing.
  private int addRecipients(String app, Set<String> requested) {
    if (requested.isEmpty()) return 0;
    var existing = repository.existingRecipients(app, List.copyOf(requested));
    var additions = requested.stream().filter(handle -> !existing.contains(handle)).toList();
    additions.forEach(access::active);
    additions.forEach(handle -> repository.grantRecipient(app, handle));
    return additions.size();
  }

  private Object editRecipients(String action, JsonNode input) {
    String actor = access.me();
    String id = managedApp(input);
    requireEditor(actor, id);
    int changed;
    if (action.equals("remove-recipient")) {
      changed = repository.removeRecipient(id, recipientHandle(input.path("handle")));
    } else {
      var handles =
          action.equals("add-recipient")
              ? Set.of(recipientHandle(input.path("handle")))
              : recipientHandles(input.path("recipients"));
      check(!handles.isEmpty(), "Choose at least one recipient.");
      changed = addRecipients(id, handles);
    }
    if (changed > 0) access.log(actor, "notification-" + action, id, false);
    return Map.of(
        "id",
        id,
        "changed",
        changed,
        "sampleRecipient",
        Objects.toString(repository.firstRecipient(id), ""));
  }

  @Override
  public Object configure(JsonNode input) {
    String action = string(input, "action", 20, true);
    if (Set.of("add-recipient", "add-recipients", "remove-recipient").contains(action))
      return editRecipients(action, input);
    String actor = access.admin();
    String id = action.equals("create") ? UUID.randomUUID().toString() : managedApp(input);
    String token = "";
    switch (action) {
      case "create" -> {
        repository.createApp(id, string(input, "name", 64, true));
        addRecipients(id, recipientHandles(input.path("recipients")));
      }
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

  @Override
  public Object publish(String bearer, JsonNode input) {
    // Locking the app serializes retries with token rotation and audience changes.
    String app = authenticate(bearer);
    String recipient = string(input, "recipientId", 30, true);
    String event = string(input, "eventId", 128, true);
    check(event.length() <= 128, "Event ID too long.");
    String fingerprint = Keys.hash(input.toString());
    var prior = repository.prior(app, event);
    if (prior != null) {
      check(prior.get("fingerprint").equals(fingerprint), "Event ID already used.");
      return Map.of("id", prior.get("id"), "sent", prior.get("sent"));
    }
    check(
        !repository.existingRecipients(app, List.of(recipient)).isEmpty(),
        "Recipient unavailable.");
    access.active(recipient);
    var snapshot = resolve(app, input);
    String channel = input.get("channelId").asText();
    long sent = clock.millis();
    repository.ensureThread(channel, recipient);
    repository.publish(
        app, channel, recipient, event, fingerprint, sent, content.encrypt(snapshot.toString()));
    var id = repository.prior(app, event).get("id");
    access.log(app, "notification-published", id.toString(), false);
    live.notifyUsers(recipient);
    return Map.of("id", id, "sent", sent);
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
