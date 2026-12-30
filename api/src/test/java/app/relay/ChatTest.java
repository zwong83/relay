package app.relay;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import app.relay.access.application.service.AccessService;
import app.relay.chat.application.service.MentionService;
import app.relay.chat.application.service.TypingPresence;
import app.relay.chat.model.record.Span;
import app.relay.identity.application.service.IdentityService;
import app.relay.retention.application.service.RetentionService;
import app.relay.shared.domain.Keys;
import app.relay.shared.domain.Rules;
import app.relay.updates.api.LiveUpdates;
import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.*;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;LOCK_TIMEOUT=10000",
      "RELAY_CONTENT_KEY=${random.uuid}",
      "relay.events=",
      "relay.rabbitmq.enabled=false",
      "relay.holidays=2031-01-01,2031-01-03",
      "relay.password-denylist="
    })
@AutoConfigureMockMvc
@RecordApplicationEvents
class ChatTest {
  @Autowired MentionService mentions;
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired JdbcTemplate db;
  @Autowired AccessService access;
  @Autowired Clock clock;
  @Autowired IdentityService auth;
  @Autowired RetentionService retention;
  @MockitoBean MailSender sender;
  static final String PASS = "Long test phrase mango blossom 9!";
  static final String A = "alf", B = "ben", C = "cam";

  private boolean exists(String clause, Object... args) {
    return Boolean.TRUE.equals(
        db.queryForObject("select exists(select 1 from " + clause + ")", Boolean.class, args));
  }

  private List<String> strings(String sql, Object... args) {
    return db.queryForList(sql, String.class, args);
  }

  @BeforeEach
  void users() {
    for (String table :
        List.of(
            "devices",
            "tickets",
            "trail",
            "proofs",
            "positions",
            "posts",
            "rooms",
            "links",
            "blocks",
            "accounts")) db.update("delete from " + table);
    String secret = auth.password(Map.of("password", PASS, "confirm", PASS));
    for (String user : List.of(A, B, C)) {
      db.update(
          "insert into accounts(handle,email,secret,display_name,created,reviewer)"
              + " values(?,?,?,?,?,?)",
          user,
          user + "@relay.test",
          secret,
          user,
          clock.millis(),
          user.equals(C));
      device(user, user);
    }
  }

  void device(String user, String token) {
    db.update(
        "insert into devices values(?,?,?,?,?,false)",
        token,
        user,
        Keys.hash(token),
        "Browser",
        clock.millis());
  }

  JsonNode api(String me, String path, Object input, int expected) throws Exception {
    var request =
        input == null
            ? get("/api/" + path)
            : post("/api/" + path)
                .contentType("application/json")
                .content(json.writeValueAsString(input));
    var response =
        mvc.perform(request.header("X-Relay", "1").cookie(new Cookie("relay_session", me)))
            .andReturn()
            .getResponse();
    assertEquals(expected, response.getStatus(), path + " " + response.getContentAsString());
    return json.readTree(response.getContentAsByteArray());
  }

  JsonNode postAs(String me, String path, Object input) throws Exception {
    return api(me, path, input, 200);
  }

  JsonNode publisher(String token, String path, Object input, int status) throws Exception {
    var request =
        input == null
            ? get("/api/v1/" + path)
            : post("/api/v1/" + path)
                .contentType("application/json")
                .content(json.writeValueAsBytes(input));
    var response =
        mvc.perform(request.header("Authorization", "Bearer " + token)).andReturn().getResponse();
    assertEquals(status, response.getStatus(), response.getContentAsString());
    return json.readTree(response.getContentAsByteArray());
  }

  @Test
  void notificationAppIdsAreReadableUniqueAndSafeForRouting() throws Exception {
    String path = "notification-studio/application";
    var create = Map.of("action", "create", "name", "Payroll & HR");
    long prior = db.queryForObject("select nextval('notification_app_seq')", Long.class);
    String legacy =
        "payroll-hr-" + String.format("%6s", Long.toString(prior + 1, 36)).replace(' ', '0');
    db.update("insert into notification_apps(id,name) values(?, 'Old app')", legacy);
    String id = postAs(C, path, create).path("id").asText();
    assertTrue(id.matches("payroll-hr-[0-9a-z]{6}"));
    assertEquals(prior + 2, Long.parseLong(id.substring("payroll-hr-".length()), 36));
    assertEquals(
        "Old app",
        db.queryForObject("select name from notification_apps where id=?", String.class, legacy));
    for (String key : List.of("id", "appId")) {
      api(C, path, Map.of("action", "create", "name", "Rejected", key, "people-ops"), 409);
    }
    api(A, path, Map.of("action", "issue-rabbit", "appId", id), 409);
  }

  @Test
  void simultaneousApplicationsWithTheSameNameHaveDifferentIds() throws Exception {
    var create = Map.of("action", "create", "name", "Shared Service");
    try (var pool = Executors.newFixedThreadPool(4)) {
      var start = new CountDownLatch(1);
      var requests = new ArrayList<Future<String>>();
      for (int i = 0; i < 4; i++)
        requests.add(
            pool.submit(
                () -> {
                  start.await();
                  return postAs(C, "notification-studio/application", create).path("id").asText();
                }));
      start.countDown();
      var ids = new HashSet<String>();
      for (var request : requests) {
        String id = request.get(10, TimeUnit.SECONDS);
        assertTrue(id.matches("shared-service-[0-9a-z]{6}"));
        assertTrue(ids.add(id));
      }
    }
  }

  @Test
  void notificationsAreIsolatedImmutableAndReadOnly() throws Exception {
    String studio = "notification-studio/application";
    var create = Map.of("action", "create", "name", "Deploy");
    api(A, studio, create, 409);
    String app = postAs(C, studio, create).get("id").asText();
    String token = postAs(C, studio, Map.of("action", "issue", "appId", app)).get("token").asText();
    String other = postAs(C, studio, create).get("id").asText();
    String second =
        postAs(C, studio, Map.of("action", "issue", "appId", other)).get("token").asText();
    publisher("invalid", "channels", Map.of(), 401);
    String channel = publisher(token, "channels", Map.of("name", "Builds"), 200).get("id").asText();
    var template =
        Map.of(
            "name",
            "Release",
            "channelId",
            channel,
            "components",
            List.of(
                Map.of("type", "heading", "text", "Release {{name}}"),
                Map.of("type", "progress", "value", "{{percent}}")));
    publisher(second, "templates", template, 409);
    String id = publisher(token, "templates", template, 200).get("id").asText();
    var send =
        new HashMap<String, Object>(
            Map.of(
                "eventId", "deploy-1", "channelId", channel, "recipientId", A, "templateId", id));
    publisher(token, "notifications", send, 409);
    send.put("data", Map.of("name", "V1", "percent", 90));
    JsonNode receipt;
    try (var pool = Executors.newFixedThreadPool(2)) {
      var first = pool.submit(() -> publisher(token, "notifications", send, 200));
      var retry = pool.submit(() -> publisher(token, "notifications", send, 200));
      receipt = first.get(10, TimeUnit.SECONDS);
      assertEquals(receipt, retry.get(10, TimeUnit.SECONDS));
    }
    assertEquals(receipt, publisher(token, "notifications", send, 200));
    long event = receipt.path("id").asLong();
    assertEquals(
        A, publisher(token, "notifications/" + event, null, 200).path("recipientId").asText());
    publisher(second, "notifications/" + event, null, 409);
    send.put("data", Map.of("name", "another", "percent", 100));
    publisher(token, "notifications", send, 409);
    publisher(
        token,
        "templates/preview",
        Map.of("channelId", channel, "components", List.of(Map.of("type", "html"))),
        409);
    assertFalse(exists("notifications where snapshot like '%Release%'"));
    var saved = api(C, "notification-studio", null, 200);
    assertFalse(saved.toString().contains(token));
    postAs(
        C,
        "notification-studio/save",
        Map.of(
            "appId",
            app,
            "channelId",
            channel,
            "profile",
            Map.of("name", "Release team"),
            "templateId",
            id,
            "template",
            Map.of(
                "name", "New", "components", List.of(Map.of("type", "text", "text", "Changed")))));
    var thread = api(A, "inbox", null, 200).at("/threads/0");
    assertEquals("Release team", thread.path("title").asText());
    assertEquals("Release V1", thread.at("/messages/0/body").asText());
    assertEquals(
        90, thread.at("/messages/0/notification/rows/1/columns/0/component/value").asInt());
    assertEquals(1, thread.path("unread").asInt());
    assertTrue(api(B, "inbox", null, 200).path("threads").isEmpty());
    String path = "threads/" + channel;
    assertTrue(api(B, path + "?before=999999", null, 200).isEmpty());
    api(B, path + "/pin", Map.of("pinned", true), 409);
    api(A, path + "/messages", Map.of("requestId", UUID.randomUUID(), "body", "Reply"), 409);
    api(A, path + "/messages/" + event + "/action", Map.of("action", "delete"), 409);
    api(A, path + "/typing", Map.of("active", true, "clientId", UUID.randomUUID()), 409);
    postAs(A, path + "/mute", Map.of("muted", true));
    postAs(A, path + "/pin", Map.of("pinned", true));
    postAs(A, path + "/read/" + event, Map.of());
    var updated = api(A, "inbox", null, 200).at("/threads/0");
    assertEquals(0, updated.path("unread").asInt());
    assertTrue(updated.path("muted").asBoolean());
    assertTrue(updated.path("pinnedAt").asLong() > 0);
    postAs(C, studio, Map.of("appId", app, "action", "revoke"));
    publisher(token, "notifications/" + event, null, 401);
  }

  @Test
  void applicationLayoutsAndDeliveryWindows() throws Exception {
    String studio = "notification-studio/application";
    String app = postAs(C, studio, Map.of("action", "create", "name", "CI")).path("id").asText();
    String token =
        postAs(C, studio, Map.of("action", "issue", "appId", app)).path("token").asText();
    String channel = publisher(token, "channels", Map.of("name", "CI"), 200).path("id").asText();
    var layout = new HashMap<String, Object>();
    layout.put("channelId", channel);
    layout.put("name", "Build");
    layout.put("rowGap", 24);
    layout.put(
        "rows",
        List.of(
            Map.of(
                "gap",
                0,
                "columns",
                List.of(
                    Map.of("span", 4, "component", Map.of("type", "progress", "value", 100)),
                    Map.of(
                        "span",
                        8,
                        "component",
                        Map.of(
                            "type",
                            "field",
                            "width",
                            30,
                            "padding",
                            0,
                            "align",
                            "right",
                            "label",
                            "Status",
                            "text",
                            "{{result}}"))))));
    String template = publisher(token, "templates", layout, 200).path("id").asText();
    layout.put("rowGap", 12);
    for (var update :
        Map.of(
                "channels/" + channel,
                Map.of("description", "Build alerts"),
                "templates/" + template,
                layout)
            .entrySet()) {
      var response =
          mvc.perform(
                  patch("/api/v1/" + update.getKey())
                      .header("Authorization", "Bearer " + token)
                      .contentType("application/json")
                      .content(json.writeValueAsBytes(update.getValue())))
              .andReturn()
              .getResponse();
      assertEquals(200, response.getStatus(), response.getContentAsString());
    }
    var preview =
        Map.of(
            "channelId",
            channel,
            "templateId",
            template,
            "data",
            Map.of("result", "$1 <b>done</b>"));
    assertEquals(12, publisher(token, "templates/preview", preview, 200).path("rowGap").asInt());
    assertEquals(
        "$1 <b>done</b>",
        publisher(token, "templates/preview", preview, 200)
            .at("/rows/0/columns/1/component/text")
            .asText());
    assertTrue(api(A, "inbox", null, 200).path("threads").isEmpty());
    layout.put("rowGap", 25);
    publisher(token, "templates/preview", layout, 409);
    var invalid =
        List.of(
            Map.of("type", "progress", "value", 101),
            Map.of("type", "image", "text", "test", "src", "https://example.org/image.png"),
            Map.of("type", "text", "text", "content", "width", 29),
            Map.of("type", "divider"));
    for (var component : invalid)
      publisher(
          token,
          "templates/preview",
          Map.of("channelId", channel, "components", List.of(component)),
          409);
    for (int i = 0; i < 51; i++) {
      publisher(
          token,
          "notifications",
          Map.of(
              "channelId",
              channel,
              "eventId",
              "job" + i,
              "recipientId",
              A,
              "components",
              List.of(Map.of("type", "text", "text", "Job " + i))),
          200);
    }
    var thread = api(A, "inbox", null, 200).at("/threads/0");
    assertEquals(51, thread.path("unread").asInt());
    assertEquals(50, thread.path("messages").size());
    var before = thread.at("/messages/0/id").asLong();
    var older = api(A, "threads/" + channel + "?before=" + before, null, 200);
    assertEquals(1, older.size());
    assertEquals("Job 0", older.at("/0/body").asText());
    var delivery = new HashMap<String, Object>(preview);
    delivery.put("eventId", "job52");
    delivery.put("recipientId", B);
    publisher(token, "notifications", delivery, 200);
    api(B, "threads/" + channel + "/read/" + before, Map.of(), 409);
    assertEquals(1, api(B, "inbox", null, 200).at("/threads/0/unread").asInt());
  }

  @Test
  void standardCardsNeedOnlyAChannelAndTitleAndKeepLiteralContent() throws Exception {
    String studio = "notification-studio/application";
    String app =
        postAs(C, studio, Map.of("action", "create", "name", "DevFlow")).path("id").asText();
    var profile =
        postAs(
            C,
            "notification-studio/save",
            Map.of("appId", app, "profile", Map.of("name", "DevFlow")));
    String channel = profile.path("channelId").asText();
    assertFalse(profile.has("templateId"));
    assertFalse(exists("notification_templates where channel=?", channel));
    String token =
        postAs(C, studio, Map.of("action", "issue", "appId", app)).path("token").asText();
    var send =
        new HashMap<String, Object>(
            Map.of(
                "channelId",
                channel,
                "recipientId",
                A,
                "eventId",
                "assigned-1",
                "title",
                "New issue assigned"));
    var minimal = publisher(token, "notifications", send, 200);
    assertEquals(minimal, publisher(token, "notifications", send, 200));
    send.put("eventId", "assigned-2");
    send.put("description", "Fix {{literal}} <em>email</em>");
    send.put(
        "fields",
        List.of(
            Map.of("label", "Issue", "value", "DEV-1024"),
            Map.of("label", "Assigned by", "value", "Alex")));
    send.put("status", Map.of("text", "In progress", "variant", "warning"));
    send.put("progress", 0);
    send.put("footer", "Engineering");
    var preview = publisher(token, "templates/preview", send, 200);
    assertFalse(preview.has("recipientId"));
    assertEquals("standard", preview.path("kind").asText());
    publisher(token, "notifications", send, 200);
    var thread = api(A, "inbox", null, 200).at("/threads/0");
    assertEquals(2, thread.path("unread").asInt());
    assertEquals("New issue assigned", thread.at("/messages/0/body").asText());
    assertEquals("New issue assigned · DEV-1024", thread.at("/messages/1/body").asText());
    assertEquals(preview, thread.at("/messages/1/notification"));
    assertEquals(0, preview.path("progress").asInt(-1));
    assertEquals("Fix {{literal}} <em>email</em>", preview.path("description").asText());
    assertFalse(exists("notifications where snapshot like '%DEV-1024%'"));
    send.put("eventId", "bad");
    for (var invalid :
        List.of(
            Map.of("title", " "),
            Map.of("title", "x".repeat(161)),
            Map.of("progress", 101),
            Map.of("progress", 2.5),
            Map.of("status", Map.of("text", "x", "variant", "invalid")),
            Map.of("image", "https://example.com/tracker"),
            Map.of("fields", List.of(Map.of("value", "Missing label"))),
            Map.of("fields", Collections.nCopies(13, Map.of("label", "A", "value", "B"))),
            Map.of("templateId", "unexpected"),
            Map.of("components", List.of()),
            Map.of("rows", List.of()))) {
      var body = new HashMap<>(send);
      body.putAll(invalid);
      publisher(token, "notifications", body, 409);
    }
    send.remove("title");
    publisher(token, "notifications", send, 409);
    assertEquals(2, api(A, "inbox", null, 200).at("/threads/0/unread").asInt());
  }

  @Test
  void maintainersShareEditsWithoutReviewerPrivileges() throws Exception {
    String studio = "notification-studio",
        configure = studio + "/application",
        save = studio + "/save";
    var create = Map.of("action", "create", "name", "Team alerts");
    String app = postAs(C, configure, create).path("id").asText();
    String other = postAs(C, configure, create).path("id").asText();
    var grant = Map.of("appId", app, "action", "add-maintainer", "handle", A);
    api(A, studio, null, 409);
    api(B, configure, grant, 409);
    api(C, configure, Map.of("appId", app, "action", "add-maintainer", "handle", "missing"), 409);
    api(C, configure, Map.of("appId", app, "action", "add-maintainer", "handle", C), 409);
    postAs(C, configure, grant);
    api(C, configure, grant, 409);
    postAs(C, configure, Map.of("appId", app, "action", "add-maintainer", "handle", B));
    var inbox = api(A, "inbox", null, 200);
    assertEquals(app, inbox.at("/self/notificationApps/0").asText());
    assertTrue(inbox.path("threads").isEmpty());
    var shared = api(A, studio, null, 200);
    assertEquals(1, shared.size());
    assertEquals(app, shared.at("/0/id").asText());
    assertEquals(2, shared.at("/0/maintainers").size());
    assertFalse(shared.get(0).has("recipients"));
    assertFalse(shared.get(0).has("enabled"));
    for (String action :
        List.of("issue", "revoke", "add-maintainer", "remove-maintainer", "create"))
      api(A, configure, Map.of("action", action, "appId", app, "handle", B, "name", "Test"), 409);

    var draft = new HashMap<String, Object>();
    draft.put("profile", Map.of("name", "Shared channel"));
    draft.put("appId", other);
    api(A, save, draft, 409);
    draft.put("appId", app);
    var created = postAs(A, save, draft);
    draft.put("channelId", created.path("channelId").asText());
    draft.put("revision", created.path("revision").asLong());
    draft.put("profile", Map.of("name", "Changed by B"));
    draft.put(
        "template",
        Map.of("name", "Build", "components", List.of(Map.of("type", "text", "text", "Ready"))));
    var changed = postAs(B, save, draft);
    assertTrue(changed.has("templateId"));
    draft.put("profile", Map.of("name", "Outdated"));
    api(A, save, draft, 409);
    var updated = api(A, studio, null, 200).get(0);
    assertEquals("Changed by B", updated.at("/channels/0/name").asText());
    assertEquals(1, updated.path("templates").size());
    draft.put("revision", changed.path("revision").asLong());
    String token =
        postAs(C, configure, Map.of("appId", app, "action", "issue")).path("token").asText();
    String channel = created.path("channelId").asText();
    publisher(
        token,
        "notifications",
        Map.of(
            "channelId", channel, "eventId", "before", "recipientId", A, "title", "Before removal"),
        200);
    postAs(C, configure, Map.of("appId", app, "action", "remove-maintainer", "handle", A));
    publisher(
        token,
        "notifications",
        Map.of(
            "channelId", channel, "eventId", "after", "recipientId", A, "title", "After removal"),
        200);
    var messages = api(A, "inbox", null, 200).at("/threads/0/messages");
    assertEquals("Before removal", messages.at("/0/body").asText());
    assertEquals("After removal", messages.at("/1/body").asText());
    api(A, save, draft, 409);
    api(A, studio, null, 409);
    assertTrue(api(A, "inbox", null, 200).at("/self/notificationApps").isEmpty());
    assertEquals(B, api(B, studio, null, 200).at("/0/maintainers/0/handle").asText());
  }

  @Test
  void publishingTargetsOneActiveUserWithoutGrantingStudioAccess() throws Exception {
    String path = "notification-studio/application";
    String app = postAs(C, path, Map.of("action", "create", "name", "Alerts")).path("id").asText();
    String token = postAs(C, path, Map.of("action", "issue", "appId", app)).path("token").asText();
    String channel =
        publisher(token, "channels", Map.of("name", "Builds"), 200).path("id").asText();
    var send =
        Map.of(
            "channelId",
            channel,
            "eventId",
            "build-1",
            "recipientId",
            A,
            "title",
            "Build complete");
    publisher(token, "notifications", send, 200);
    assertEquals(
        "Build complete", api(A, "inbox", null, 200).at("/threads/0/messages/0/body").asText());
    assertTrue(api(B, "inbox", null, 200).path("threads").isEmpty());
    api(A, "notification-studio", null, 409);
    api(C, path, Map.of("appId", app, "action", "add-recipient", "handle", B), 409);
    api(C, path, Map.of("appId", app, "action", "remove-recipient", "handle", A), 409);
  }

  @Test
  void publishingRejectsMissingAndInactiveRecipients() throws Exception {
    String path = "notification-studio/application";
    String app = postAs(C, path, Map.of("action", "create", "name", "Alerts")).path("id").asText();
    String token = postAs(C, path, Map.of("action", "issue", "appId", app)).path("token").asText();
    String channel =
        publisher(token, "channels", Map.of("name", "Builds"), 200).path("id").asText();
    var body =
        new HashMap<>(Map.of("channelId", channel, "eventId", "build-2", "title", "Private"));
    publisher(token, "notifications", body, 409);
    db.update("update accounts set suspended_until=? where handle=?", clock.millis() + 60000, A);
    db.update("update accounts set deleted=true where handle=?", B);
    for (String handle : List.of("missing", A, B)) {
      body.put("recipientId", handle);
      publisher(token, "notifications", body, 409);
    }
    assertFalse(exists("notification_threads where channel=?", channel));
    assertEquals(
        4,
        strings(
                "select subject from trail where actor=? and"
                    + " activity='notification-recipient-skipped'",
                app)
            .size());
  }

  @Test
  void batchSkipsBadRecipientsAndReplaysOnlyOriginalDeliveries() throws Exception {
    String path = "notification-studio/application";
    String app = postAs(C, path, Map.of("action", "create", "name", "Alerts")).path("id").asText();
    String token = postAs(C, path, Map.of("action", "issue", "appId", app)).path("token").asText();
    String channel =
        publisher(token, "channels", Map.of("name", "Builds"), 200).path("id").asText();
    db.update("update accounts set suspended_until=? where handle=?", clock.millis() + 60000, C);
    var targets = Arrays.asList("missing", A, null, 42, "", "bad\nhandle", C, A, B);
    var body =
        new HashMap<String, Object>(
            Map.of(
                "channelId",
                channel,
                "eventId",
                "release",
                "title",
                "Private build",
                "recipientIds",
                targets));
    var result = publisher(token, "notifications", body, 200);
    assertEquals(2, result.path("delivered").size());
    assertEquals(A, result.at("/delivered/0/recipientId").asText());
    assertEquals(B, result.at("/delivered/1/recipientId").asText());
    assertEquals(7, result.path("skipped").size());
    assertEquals(0, result.at("/skipped/0/index").asInt(-1));
    assertEquals("unavailable", result.at("/skipped/0/reason").asText());
    assertEquals("invalid", result.at("/skipped/1/reason").asText());
    assertEquals("duplicate", result.at("/skipped/6/reason").asText());
    for (var delivery : result.path("delivered")) {
      var receipt = publisher(token, "notifications/" + delivery.path("id").asLong(), null, 200);
      assertEquals("release", receipt.path("eventId").asText());
      assertEquals(delivery.path("recipientId"), receipt.path("recipientId"));
    }
    db.update("update accounts set suspended_until=0 where handle=?", C);
    assertEquals(result, publisher(token, "notifications", body, 200));
    assertEquals(
        List.of(A, B),
        strings("select recipient from notifications where app=? order by recipient", app));
    assertFalse(exists("notification_threads where channel=? and recipient=?", channel, C));
    var logs =
        strings(
            "select subject from trail where actor=? and activity='notification-recipient-skipped'",
            app);
    assertEquals(7, logs.size());
    assertTrue(logs.stream().anyMatch(s -> s.contains("missing")));
    for (String entry : logs) {
      assertEquals("release", json.readTree(entry).path("eventId").asText());
      assertFalse(
          entry.contains("Private build") || entry.contains("bad") || entry.contains(token));
    }
    body.put("recipientIds", List.of(C));
    publisher(token, "notifications", body, 409);
    body.remove("recipientIds");
    body.put("recipientId", C);
    publisher(token, "notifications", body, 409);
  }

  @Test
  void batchValidatesRequestAndReportsWhenNobodyReceivesIt() throws Exception {
    String path = "notification-studio/application";
    String app = postAs(C, path, Map.of("action", "create", "name", "Alerts")).path("id").asText();
    String token = postAs(C, path, Map.of("action", "issue", "appId", app)).path("token").asText();
    String channel =
        publisher(token, "channels", Map.of("name", "Builds"), 200).path("id").asText();
    var body =
        new HashMap<String, Object>(
            Map.of("channelId", channel, "eventId", "release", "title", "Release"));
    for (Object invalid : List.of("alf", List.of(), Collections.nCopies(101, A))) {
      body.put("recipientIds", invalid);
      publisher(token, "notifications", body, 409);
    }
    body.put("recipientIds", List.of(A, B));
    body.put("recipientId", A);
    publisher(token, "notifications", body, 409);
    body.remove("recipientId");
    body.put("title", "");
    publisher(token, "notifications", body, 409);
    body.put("title", "Release");
    body.put("recipientIds", List.of("missing", "", "x".repeat(31)));
    var result = publisher(token, "notifications", body, 200);
    assertTrue(result.path("delivered").isEmpty());
    assertEquals(3, result.path("skipped").size());
    assertFalse(exists("notification_threads where channel=?", channel));
    assertEquals(
        3,
        strings(
                "select subject from trail where actor=? and"
                    + " activity='notification-recipient-skipped'",
                app)
            .size());
  }

  void connect() throws Exception {
    postAs(A, "contacts/ben/request", Map.of());
    postAs(B, "contacts/alf/accept", Map.of());
  }

  static final long HOUR = 3_600_000L;
  static final long JAN2 = java.time.Instant.parse("2031-01-02T00:00:00Z").toEpochMilli();
  static final String JANUARY = "calendar?from=2031-01-01&to=2031-01-03&zone=UTC";

  Map<String, Object> plan(String kind, long start, long end, String... guests) {
    return new HashMap<>(
        Map.of(
            "kind",
            kind,
            "title",
            "Planning",
            "description",
            "Private notes",
            "location",
            "Online",
            "start",
            start,
            "end",
            end,
            "alertMinutes",
            15,
            "participants",
            List.of(guests)));
  }

  @Test
  void meetingListAndRoomRequireAcceptedMembershipAndAnActiveTimeSlot() throws Exception {
    connect();
    long now = clock.millis();
    String list = "calendar/meetings";
    String events = "calendar/events";
    var future = postAs(A, events, plan("meeting", now + 90 * Rules.DAY, now + 91 * Rules.DAY));
    String later = future.path("id").asText();
    api(A, list + "/" + later + "/join", Map.of(), 409);
    var activity = postAs(A, events, plan("activity", now, now + HOUR));
    api(A, list + "/" + activity.path("id").asText() + "/join", Map.of(), 409);
    String id = postAs(A, events, plan("meeting", now, now + HOUR, B)).path("id").asText();
    String room = list + "/" + id;
    String history = list + "?history=true";
    assertEquals(0, api(A, history, null, 200).size());
    var windows = api(A, "inbox", null, 200).path("meetingWindows");
    assertEquals(1, windows.size());
    assertEquals(id, windows.at("/0/id").asText());
    assertEquals(0, api(B, "inbox", null, 200).path("meetingWindows").size());
    var mine = api(A, list, null, 200);
    assertEquals(2, mine.size());
    assertEquals(id, mine.at("/0/id").asText());
    assertEquals(later, mine.at("/1/id").asText());
    for (String other : List.of(B, C)) {
      assertEquals(0, api(other, list, null, 200).size());
      api(other, room + "/join", Map.of(), 409);
    }
    postAs(B, events + "/" + id + "/respond", Map.of("response", "accepted"));
    assertEquals(1, api(B, list, null, 200).size());
    var host = postAs(A, room + "/join", Map.of());
    var guest = postAs(B, room + "/join", Map.of());
    api(B, room + "/sync", host, 409);
    var peers = postAs(A, room + "/sync", host);
    assertEquals(B, peers.at("/0/handle").asText());
    postAs(
        A,
        room + "/sync",
        Map.of(
            "session",
            host.get("session"),
            "descriptions",
            Map.of(guest.path("session").asText(), "v=0 offer")));
    assertEquals("v=0 offer", postAs(B, room + "/sync", guest).at("/0/description").asText());
    postAs(B, room + "/leave", guest);
    assertEquals(0, postAs(A, room + "/sync", host).size());
    db.update("update calendar_events set starts_at=?, ends_at=? where id=?", now - HOUR, now, id);
    api(A, room + "/sync", host, 409);
    api(B, room + "/join", Map.of(), 409);
    assertEquals(0, api(B, list, null, 200).size());
    assertEquals(id, api(A, history, null, 200).at("/0/id").asText());
    assertEquals(id, api(B, history, null, 200).at("/0/id").asText());
    assertEquals(0, api(C, history, null, 200).size());
    assertEquals(0, api(B, "inbox", null, 200).path("meetingWindows").size());
    postAs(A, events + "/" + later + "/cancel", Map.of());
    assertEquals(0, api(A, list, null, 200).size());
  }

  @Test
  void eventStartCannotPrecedeLocalMidnight() throws Exception {
    connect();
    for (String name : List.of("Asia/Kuala_Lumpur", "America/Los_Angeles")) {
      ZoneId zone = ZoneId.of(name);
      long today =
          LocalDate.now(clock.withZone(zone)).atStartOfDay(zone).toInstant().toEpochMilli();
      var meeting = plan("meeting", today - 1, today + HOUR, B);
      meeting.put("zone", name);
      api(A, "calendar/events", meeting, 409);
      var leave = plan("leave", today, today + Rules.DAY);
      leave.put("zone", name);
      postAs(A, "calendar/events", leave);
    }
    api(
        A,
        "calendar/events",
        plan("activity", clock.millis() - 2 * Rules.DAY, clock.millis()),
        409);
    var holiday = plan("holiday", JAN2, JAN2 + Rules.DAY);
    holiday.put("zone", "Moon");
    api(A, "calendar/events", holiday, 409);
    assertFalse(exists("posts where meeting_id is not null"));
    assertEquals(0, api(B, "calendar/invitations", null, 200).size());
  }

  @Test
  void calendarStoresPersonalEventsAndLimitsTheirVisibility(@Autowired ApplicationEvents events)
      throws Exception {
    connect();
    var activity = plan("activity", JAN2, JAN2 + HOUR);
    api("stranger", "calendar/events", activity, 401);
    events.clear();
    String id = postAs(A, "calendar/events", activity).get("id").asText();
    assertSingleUpdate(events, A);
    postAs(A, "calendar/events", plan("leave", JAN2 - HOUR, JAN2 + HOUR));
    postAs(A, "calendar/events", plan("holiday", JAN2 + Rules.DAY, JAN2 + Rules.DAY + HOUR));
    var days = api(A, JANUARY, null, 200);
    assertEquals(3, days.size());
    assertEquals("holiday", days.at("/0/kind").asText());
    assertEquals("", days.at("/0/organizer").asText());
    assertEquals(JAN2, days.at("/0/end").asLong());
    assertEquals("leave", days.at("/1/kind").asText());
    assertEquals(id, days.at("/2/id").asText());
    assertEquals("Private notes", days.at("/2/description").asText());
    assertEquals(A, days.at("/2/organizer").asText());
    assertEquals("accepted", days.at("/2/participants/0/response").asText());
    assertEquals(1, api(B, JANUARY, null, 200).size());
    assertEquals(2, api(A, "calendar?from=2031-01-02&to=2031-01-03&zone=UTC", null, 200).size());
    for (String query :
        List.of(
            "from=invalid&to=2031-01-03&zone=UTC",
            "from=2031-01-01&to=2031-03-05&zone=UTC",
            "from=2031-01-02&to=2031-01-02&zone=UTC",
            "from=2031-01-02&to=2031-01-03&zone=Moon")) api(A, "calendar?" + query, null, 409);
    for (var invalid :
        Map.of(
                "kind",
                "bogus",
                "title",
                " ",
                "end",
                JAN2,
                "alertMinutes",
                1441,
                "participants",
                List.of(B))
            .entrySet()) {
      var bad = new HashMap<>(activity);
      bad.put(invalid.getKey(), invalid.getValue());
      api(A, "calendar/events", bad, 409);
    }
    String cancel = "calendar/events/" + id + "/cancel";
    api(B, cancel, Map.of(), 409);
    postAs(A, cancel, Map.of());
    assertEquals(2, api(A, JANUARY, null, 200).size());
  }

  @Test
  void meetingCardsArePrivateAndFollowTheInvitation() throws Exception {
    connect();
    postAs(A, "contacts/cam/request", Map.of());
    postAs(C, "contacts/alf/accept", Map.of());
    postAs(A, "calendar/events", plan("activity", JAN2, JAN2 + HOUR));
    String id =
        postAs(A, "calendar/events", plan("meeting", JAN2, JAN2 + HOUR, B, C)).get("id").asText();
    var inbox = api(B, "inbox", null, 200).at("/threads/0");
    assertEquals(1, inbox.get("unread").asInt());
    assertEquals(1, inbox.get("messages").size());
    var post = inbox.at("/messages/0");
    assertEquals(A, post.path("author").asText());
    assertEquals(id, post.at("/meeting/id").asText());
    assertEquals("Planning", post.at("/meeting/title").asText());
    assertEquals("pending", post.at("/meeting/response").asText());
    assertEquals(id, api(C, "inbox", null, 200).at("/threads/0/messages/0/meeting/id").asText());
    assertEquals(2, api(A, "inbox", null, 200).get("threads").size());
    String path = "calendar/events/" + id;
    assertEquals("Private notes", api(B, path, null, 200).path("description").asText());
    String action = "threads/ben/messages/" + post.get("id").asLong() + "/action";
    api(A, action, Map.of("action", "edit", "body", "Fake meeting"), 409);
    api(A, action, Map.of("action", "recall"), 409);
    api(
        A,
        "threads/ben/messages/forward",
        Map.of(
            "requestId",
            UUID.randomUUID(),
            "ids",
            List.of(post.get("id").asLong()),
            "peers",
            List.of(C)),
        409);
    postAs(B, path + "/respond", Map.of("response", "ignored"));
    String sent = "threads/ben?before=999999999";
    String received = "threads/alf?before=999999999";
    assertEquals("ignored", api(B, received, null, 200).at("/0/meeting/response").asText());
    assertEquals("pending", api(A, sent, null, 200).at("/0/meeting/response").asText());
    postAs(B, path + "/respond", Map.of("response", "accepted"));
    assertEquals("accepted", api(A, sent, null, 200).at("/0/meeting/response").asText());
    postAs(C, path + "/respond", Map.of("response", "rejected"));
    api(C, path, null, 409);
    assertEquals("rejected", api(C, received, null, 200).at("/0/meeting/response").asText());
    postAs(A, path + "/cancel", Map.of());
    var cancelled = api(B, received, null, 200).at("/0/meeting");
    assertEquals("cancelled", cancelled.path("response").asText());
    assertFalse(cancelled.toString().contains("Planning"));
    api(B, path, null, 409);
  }

  @Test
  void chatInviteDetailsRequireMembershipAndAnAvailableInvitation() throws Exception {
    connect();
    String id =
        postAs(A, "calendar/events", plan("meeting", JAN2, JAN2 + HOUR, B)).get("id").asText();
    api(C, "calendar/events/" + id, null, 409);
    postAs(B, "contacts/alf/block", Map.of());
    api(B, "calendar/events/" + id, null, 409);
    var card = api(B, "inbox", null, 200).at("/threads/0/messages/0/meeting");
    assertEquals("unavailable", card.path("response").asText());
    assertFalse(card.toString().contains("Planning"));
  }

  @Test
  void meetingInvitationsRequireContactsAndTrackEachDecision(@Autowired ApplicationEvents events)
      throws Exception {
    var meeting = plan("meeting", JAN2, JAN2 + HOUR, B, C);
    connect();
    api(A, "calendar/events", meeting, 409);
    postAs(A, "contacts/cam/request", Map.of());
    postAs(C, "contacts/alf/accept", Map.of());
    for (String[] invalid : List.of(new String[] {B, B}, new String[] {A}, new String[] {"ghost"}))
      api(A, "calendar/events", plan("meeting", JAN2, JAN2 + HOUR, invalid), 409);
    events.clear();
    String id = postAs(A, "calendar/events", meeting).get("id").asText();
    assertSingleUpdate(events, A, B, C);
    var invites = api(B, "calendar/invitations", null, 200);
    assertEquals(id, invites.at("/0/id").asText());
    assertEquals("Online", invites.at("/0/location").asText());
    assertEquals(3, invites.at("/0/participants").size());
    assertEquals(A, invites.at("/0/participants/0/display_name").asText());
    assertEquals("pending", invites.at("/0/participants/1/response").asText());
    assertEquals(1, api(B, JANUARY, null, 200).size());
    String respond = "calendar/events/" + id + "/respond";
    var yes = Map.of("response", "accepted");
    api(A, respond, yes, 409);
    api(B, respond, Map.of("response", "later"), 409);
    events.clear();
    postAs(B, respond, Map.of("response", "ignored"));
    assertSingleUpdate(events, B);
    assertEquals(
        "ignored",
        api(B, "calendar/invitations", null, 200).at("/0/participants/1/response").asText());
    assertEquals("pending", api(A, JANUARY, null, 200).at("/1/participants/1/response").asText());
    postAs(C, respond, Map.of("response", "rejected"));
    assertEquals(0, api(C, "calendar/invitations", null, 200).size());
    api(C, respond, yes, 409);
    postAs(B, respond, yes);
    assertEquals(0, api(B, "calendar/invitations", null, 200).size());
    var accepted = api(B, JANUARY, null, 200).at("/1/participants");
    assertEquals("accepted", accepted.at("/1/response").asText());
    assertEquals("rejected", accepted.at("/2/response").asText());
    String other = postAs(A, "calendar/events", meeting).get("id").asText();
    postAs(B, "contacts/alf/block", Map.of());
    api(A, "calendar/events", meeting, 409);
    assertEquals(0, api(B, "calendar/invitations", null, 200).size());
    api(B, "calendar/events/" + other + "/respond", yes, 409);
    assertEquals(id, api(B, JANUARY, null, 200).at("/1/id").asText());
    postAs(A, "calendar/events/" + id + "/cancel", Map.of());
    assertEquals(1, api(B, JANUARY, null, 200).size());
    db.update("update accounts set deletion=? where handle=?", clock.millis() - 1, A);
    retention.sweep();
    assertEquals(0, api(C, "calendar/invitations", null, 200).size());
  }

  @Test
  void availabilityIsMergedClippedAndPrivate() throws Exception {
    String path = "calendar/availability?peer=ben&date=2031-01-02&zone=UTC";
    api(A, path, null, 409);
    connect();
    postAs(B, "calendar/events", plan("leave", JAN2 - HOUR, JAN2 + HOUR));
    postAs(B, "calendar/events", plan("activity", JAN2, JAN2 + 2 * HOUR));
    postAs(B, "calendar/events", plan("meeting", JAN2 + 2 * HOUR, JAN2 + 3 * HOUR));
    postAs(B, "calendar/events", plan("activity", JAN2 + 23 * HOUR, JAN2 + 25 * HOUR));
    assertEquals(
        json.valueToTree(
            List.of(
                Map.of("start", JAN2, "end", JAN2 + 3 * HOUR),
                Map.of("start", JAN2 + 23 * HOUR, "end", JAN2 + Rules.DAY))),
        api(A, path, null, 200));
    var holiday =
        api(A, "calendar/availability?peer=ben&date=2031-01-01&zone=Asia/Kuala_Lumpur", null, 200);
    assertEquals(
        json.valueToTree(List.of(Map.of("start", JAN2 - 32 * HOUR, "end", JAN2 - 8 * HOUR))),
        holiday);
    postAs(B, "contacts/alf/block", Map.of());
    api(A, path, null, 409);
  }

  Map<String, Object> slot(long start, long end, String... people) {
    return Map.of("zone", "UTC", "start", start, "end", end, "participants", List.of(people));
  }

  @Test
  void conflictsUseAcceptedIntervalsAndOnlyWarn() throws Exception {
    connect();
    String path = "calendar/conflicts";
    api(A, path, slot(JAN2, JAN2 + HOUR, C), 409);
    api(A, path, slot(JAN2, JAN2 + 25 * HOUR, B), 409);
    postAs(B, "calendar/events", plan("activity", JAN2, JAN2 + HOUR));
    var during = slot(JAN2, JAN2 + HOUR, A, B);
    var after = slot(JAN2 + HOUR, JAN2 + 2 * HOUR, A, B);
    assertEquals(0, postAs(A, path, after).size());
    assertEquals(json.valueToTree(List.of(B)), postAs(A, path, during));
    assertEquals(2, postAs(A, path, slot(JAN2 - HOUR, JAN2, A, B)).size());
    String id =
        postAs(A, "calendar/events", plan("meeting", JAN2, JAN2 + 2 * HOUR, B)).get("id").asText();
    assertEquals(json.valueToTree(List.of(A)), postAs(A, path, after));
    postAs(B, "calendar/events/" + id + "/respond", Map.of("response", "accepted"));
    assertEquals(json.valueToTree(List.of(A, B)), postAs(A, path, after));
    postAs(B, "contacts/alf/remove", Map.of());
    api(A, path, after, 409);
  }

  @Test
  void inboxCountsOnlyPendingInvitationsAndDueAcceptedAlerts() throws Exception {
    connect();
    long soon = clock.millis() + 300_000;
    var meeting = plan("meeting", soon, soon + HOUR, B);
    String id = postAs(A, "calendar/events", meeting).get("id").asText();
    var ben = api(B, "inbox", null, 200);
    assertEquals(1, ben.path("invitationCount").asInt());
    assertEquals(0, ben.get("calendarAlerts").size());
    String respond = "calendar/events/" + id + "/respond";
    postAs(B, respond, Map.of("response", "ignored"));
    assertEquals(0, api(B, "inbox", null, 200).get("invitationCount").asInt());
    postAs(B, respond, Map.of("response", "accepted"));
    postAs(A, "calendar/events", plan("activity", clock.millis(), soon));
    postAs(A, "calendar/events", plan("leave", soon + HOUR, soon + 2 * HOUR));
    meeting.put("alertMinutes", 0);
    postAs(A, "calendar/events", meeting);
    var alerts = json.valueToTree(List.of(Map.of("id", id, "start", soon, "title", "Planning")));
    assertEquals(alerts, api(A, "inbox", null, 200).get("calendarAlerts"));
    assertEquals(alerts, api(B, "inbox", null, 200).get("calendarAlerts"));
    postAs(B, "contacts/alf/remove", Map.of());
    assertEquals(0, api(B, "inbox", null, 200).get("invitationCount").asInt());
  }

  Map<String, String> message(String body) {
    return Map.of("body", body, "requestId", UUID.randomUUID().toString());
  }

  String publicRoom() throws Exception {
    return postAs(A, "groups", Map.of("title", "Team", "visibility", "public")).get("id").asText();
  }

  String joinPath(String room) throws Exception {
    return "groups/access/" + postAs(A, "groups/" + room + "/share", Map.of()).get("key").asText();
  }

  @Test
  void groupMuteIsPrivateAndEndsWithMembership(@Autowired ApplicationEvents events)
      throws Exception {
    String room = publicRoom(), join = joinPath(room), path = "threads/" + room + "/mute";
    postAs(B, join, Map.of());
    var mute = Map.of("muted", true);
    events.clear();
    postAs(B, path, mute);
    postAs(B, path, mute);
    assertSingleUpdate(events, B);
    postAs(A, "threads/" + room + "/messages", message("@all Coffee?"));
    var ben = api(B, "inbox", null, 200).at("/threads/0");
    assertTrue(ben.at("/muted").asBoolean());
    assertTrue(ben.at("/messages/0/mentions/0/you").asBoolean());
    var owner = api(A, "inbox", null, 200).at("/threads/0");
    assertFalse(owner.at("/muted").asBoolean(true));
    assertFalse(owner.get("members").toString().contains("muted"));
    api(C, path, mute, 409);
    api(B, path, Map.of(), 409);
    postAs(B, path, Map.of("muted", false));
    assertFalse(api(B, "inbox", null, 200).at("/threads/0/muted").asBoolean(true));
    postAs(B, path, mute);
    postAs(A, "groups/" + room + "/remove", Map.of("target", B));
    api(B, path, mute, 409);
    postAs(B, join, Map.of());
    assertFalse(api(B, "inbox", null, 200).at("/threads/0/muted").asBoolean(true));
    connect();
    api(B, "threads/alf/mute", mute, 409);
  }

  @Test
  void groupReceiptsCountEligibleReadersWithoutExposingTheirIdentities(
      @Autowired ApplicationEvents events) throws Exception {
    String room = publicRoom(), join = joinPath(room), thread = "threads/" + room;
    String path = thread + "/messages";
    postAs(B, join, Map.of());
    long first = postAs(A, path, message("Before Cam joined")).asLong();
    postAs(C, join, Map.of());
    long second = postAs(A, path, message("Everyone")).asLong();
    var posts = api(A, "inbox", null, 200).at("/threads/0/messages");
    assertReceipt(posts.get(0), 0, 1);
    assertReceipt(posts.get(1), 0, 2);
    events.clear();
    postAs(B, thread + "/read/" + second, Map.of());
    postAs(B, thread + "/read/" + first, Map.of());
    assertSingleUpdate(events, A, B, C);
    var earlier = api(A, thread + "?before=" + second, null, 200);
    assertReceipt(earlier.get(0), 1, 0);
    postAs(A, path + "/" + second + "/action", Map.of("action", "pin"));
    assertReceipt(api(A, "inbox", null, 200).at("/threads/0/pinnedMessages/0"), 1, 1);
    postAs(C, thread + "/read/" + second, Map.of());
    var lookup = postAs(B, path + "/lookup", Map.of("ids", List.of(second)));
    assertReceipt(lookup.get(0), 2, 0);
    postAs(A, "groups/" + room + "/remove", Map.of("target", B));
    postAs(B, join, Map.of());
    posts = api(A, "inbox", null, 200).at("/threads/0/messages");
    assertReceipt(posts.get(0), 0, 0);
    assertReceipt(posts.get(1), 1, 0);
    postAs(A, path + "/" + second + "/action", Map.of("action", "recall"));
    assertTrue(api(A, "inbox", null, 200).at("/threads/0/messages/1/receipt").isNull());
    connect();
    long direct = postAs(A, "threads/ben/messages", message("Direct")).asLong();
    var dm = postAs(B, "threads/alf/messages/lookup", Map.of("ids", List.of(direct)));
    assertTrue(dm.at("/0/receipt").isNull());
  }

  void assertReceipt(JsonNode message, int read, int unread) {
    assertEquals(json.valueToTree(Map.of("read", read, "unread", unread)), message.path("receipt"));
  }

  void assertSingleUpdate(ApplicationEvents events, String... recipients) {
    var updates = events.stream(LiveUpdates.Changed.class).toList();
    assertEquals(1, updates.size());
    assertEquals(Set.of(recipients), Set.of(updates.getFirst().handles()));
  }

  @Test
  void groupMentionsFollowMembershipAndUnreadState() throws Exception {
    String room = publicRoom();
    String path = "threads/" + room + "/messages";
    String join = joinPath(room);
    postAs(A, path, message("@all @ben"));
    assertEquals(0, api(A, "inbox", null, 200).at("/threads/0/messages/0/mentions").size());
    postAs(B, join, Map.of());
    postAs(C, join, Map.of());
    var input = message("Hi 👋 @Ben, @ben! mail@cam.co @camx @alf");
    long id = postAs(A, path, input).asLong();
    assertEquals(id, postAs(A, path, input).asLong());
    var ben = api(B, "inbox", null, 200).at("/threads/0");
    assertTrue(ben.at("/unreadMention").asBoolean());
    assertEquals(2, ben.at("/messages/0/mentions").size());
    assertEquals(6, ben.at("/messages/0/mentions/0/start").asInt());
    assertEquals(10, ben.at("/messages/0/mentions/0/end").asInt());
    assertTrue(ben.at("/messages/0/mentions/0/you").asBoolean());
    assertFalse(api(C, "inbox", null, 200).at("/threads/0/unreadMention").asBoolean());
    postAs(A, path + "/" + id + "/action", Map.of("action", "edit", "body", "@cam @ben."));
    assertTrue(api(C, "inbox", null, 200).at("/threads/0/unreadMention").asBoolean());
    postAs(B, "threads/" + room + "/read/" + id, Map.of());
    assertFalse(api(B, "inbox", null, 200).at("/threads/0/unreadMention").asBoolean());
    postAs(A, path + "/" + id + "/action", Map.of("action", "recall"));
    assertFalse(api(C, "inbox", null, 200).at("/threads/0/unreadMention").asBoolean());
    long all = postAs(B, path, message("@all Lunch?")).asLong();
    for (var member : List.of(A, C))
      assertTrue(api(member, "inbox", null, 200).at("/threads/0/unreadMention").asBoolean());
    assertFalse(api(B, "inbox", null, 200).at("/threads/0/unreadMention").asBoolean());
    postAs(
        A,
        path + "/forward",
        Map.of("ids", List.of(all), "peers", List.of(room), "requestId", UUID.randomUUID()));
    assertFalse(api(B, "inbox", null, 200).at("/threads/0/unreadMention").asBoolean());
    postAs(C, path + "/" + all + "/action", Map.of("action", "delete"));
    assertFalse(api(C, "inbox", null, 200).at("/threads/0/unreadMention").asBoolean());
    postAs(A, "groups/" + room + "/remove", Map.of("target", C));
    postAs(C, join, Map.of());
    postAs(B, path + "/" + all + "/action", Map.of("action", "edit", "body", "@all Updated"));
    assertFalse(api(C, "inbox", null, 200).at("/threads/0/unreadMention").asBoolean());
  }

  @Test
  void statusIsVisibleOnlyToContactsAndFellowMembers(@Autowired ApplicationEvents events)
      throws Exception {
    String status = "📚 Reading";
    postAs(A, "account/status", Map.of("status", "  " + status + "  "));
    assertEquals(status, api(A, "inbox", null, 200).at("/self/status").asText());
    assertFalse(api(B, "contacts?handle=alf", null, 200).has("status"));
    postAs(A, "contacts/ben/request", Map.of());
    assertFalse(api(B, "inbox", null, 200).toString().contains(status));
    postAs(B, "contacts/alf/accept", Map.of());
    assertEquals(status, api(B, "inbox", null, 200).at("/threads/0/status").asText());
    String room = publicRoom();
    postAs(C, joinPath(room), Map.of());
    assertEquals(status, api(C, "inbox", null, 200).at("/threads/0/members/0/status").asText());
    events.clear();
    postAs(A, "account/status", Map.of("status", "Busy"));
    assertSingleUpdate(events, A, B, C);
    postAs(A, "threads/ben/messages", message("Keep the direct chat"));
    postAs(B, "contacts/alf/remove", Map.of());
    assertFalse(api(B, "inbox", null, 200).toString().contains("Busy"));
    events.clear();
    postAs(A, "account/status", Map.of("status", "💡".repeat(60)));
    assertSingleUpdate(events, A, C);
    for (String invalid : List.of("💡".repeat(61), "hi\nthere", "a\tb", "a\u2028b"))
      api(A, "account/status", Map.of("status", invalid), 409);
    api(A, "account/status", Map.of(), 409);
    api("no-session", "account/status", Map.of("status", "here"), 401);
    assertEquals("💡".repeat(60), api(A, "inbox", null, 200).at("/self/status").asText());
    postAs(A, "account/status", Map.of("status", ""));
    assertEquals("", api(C, "inbox", null, 200).at("/threads/0/members/0/status").asText());
  }

  @Test
  void mentionsDistinguishDottedHandlesAndTheAllUsername() throws Exception {
    assertEquals(
        List.of(new Span(0, 8, true), new Span(10, 16, false)),
        mentions.spans(
            "@lee.ann, @{all} @lee.other @lee@email", "lee.ann", Set.of("lee.ann", "all")));
    connect();
    postAs(A, "threads/ben/messages", message("@ben @all"));
    assertEquals(0, api(B, "inbox", null, 200).at("/threads/0/messages/0/mentions").size());
  }

  @Test
  void reactionsGroupUsersAndToggleOnlyTheCurrentAccount() throws Exception {
    connect();
    db.update("update accounts set display_name='Ben Lee' where handle=?", B);
    long id = postAs(A, "threads/ben/messages", message("Hi 👋")).asLong();
    String path = "/messages/" + id + "/reactions";
    var heart = Map.of("emoji", "❤️");
    postAs(A, "threads/ben" + path, heart);
    postAs(B, "threads/alf" + path, heart);
    String pointer = "/threads/0/messages/0/reactions";
    var reactions = api(A, "inbox", null, 200).at(pointer);
    assertEquals(1, reactions.size());
    assertEquals("❤️", reactions.at("/0/emoji").asText());
    assertEquals(2, reactions.at("/0/users").size());
    assertEquals(B, reactions.at("/0/users/1/handle").asText());
    assertEquals("Ben Lee", reactions.at("/0/users/1/name").asText());
    postAs(A, "threads/ben" + path, heart);
    reactions = api(B, "inbox", null, 200).at(pointer);
    assertEquals(1, reactions.at("/0/users").size());
    assertEquals(B, reactions.at("/0/users/0/handle").asText());
    postAs(B, "threads/alf" + path, heart);
    assertEquals(0, api(A, "inbox", null, 200).at(pointer).size());
  }

  @Test
  void reactionsRequireOneEmojiAndAnAvailablePost() throws Exception {
    connect();
    long id = postAs(A, "threads/ben/messages", message("Hi")).asLong();
    String path = "/messages/" + id + "/reactions";
    var wave = Map.of("emoji", "👋🏽");
    for (String value : List.of("A", "1", "", "😅😅", "👏x"))
      api(B, "threads/alf" + path, Map.of("emoji", value), 409);
    api(C, "threads/alf" + path, wave, 409);
    postAs(B, "threads/alf" + path, wave);
    postAs(B, "threads/alf/messages/" + id + "/action", Map.of("action", "delete"));
    api(B, "threads/alf" + path, wave, 409);
    postAs(A, "threads/ben/messages/" + id + "/action", Map.of("action", "recall"));
    api(A, "threads/ben" + path, wave, 409);
    assertEquals(0, api(A, "inbox", null, 200).at("/threads/0/messages/0/reactions").size());
  }

  @Test
  void customEmojiArePrivateReusableAndValidated() throws Exception {
    var badge = Map.of("emoji", "Très Bien", "color", "#ACDA20");
    postAs(A, "emoji", badge);
    postAs(A, "emoji", Map.of("emoji", "Très Bien", "color", "#acda20"));
    var saved = api(A, "emoji", null, 200);
    assertEquals(1, saved.size());
    assertEquals("Très Bien", saved.at("/0/emoji").asText());
    assertEquals("#acda20", saved.at("/0/color").asText());
    assertEquals(0, api(B, "emoji", null, 200).size());
    for (String value : List.of("", "A  B", "  ", "No!", "👍", "x".repeat(17), "<img>"))
      api(A, "emoji", Map.of("emoji", value, "color", "#acda20"), 409);
    for (String color : List.of("blue", "#123", "#fffffg", "url()"))
      api(A, "emoji", Map.of("emoji", "Yes", "color", color), 409);
    api(A, "emoji", Map.of("emoji", "🎶"), 409);
  }

  @Test
  void removeCustomEmojiOnlyFromMyLibrary() throws Exception {
    connect();
    var badge = Map.of("emoji", "Bravo", "color", "#ff4455");
    var otherColor = Map.of("emoji", "Bravo", "color", "#44ff55");
    var otherText = Map.of("emoji", "Nice", "color", "#ff4455");
    for (var item : List.of(badge, otherColor, otherText)) postAs(A, "emoji", item);
    postAs(B, "emoji", badge);
    var input = new HashMap<String, Object>(message("Bravo"));
    input.put("emojiColor", "#ff4455");
    long id = postAs(A, "threads/ben/messages", input).asLong();
    postAs(A, "threads/ben/messages/" + id + "/reactions", badge);

    api(A, "emoji/remove", Map.of("emoji", "Bravo"), 409);
    postAs(A, "emoji/remove", Map.of("emoji", "Bravo", "color", "#FF4455"));
    postAs(A, "emoji/remove", badge);
    assertEquals(json.valueToTree(List.of(otherText, otherColor)), api(A, "emoji", null, 200));
    assertEquals(json.valueToTree(List.of(badge)), api(B, "emoji", null, 200));
    var post = api(B, "inbox", null, 200).at("/threads/0/messages/0");
    assertEquals("Bravo", post.at("/body").asText());
    assertEquals("#ff4455", post.at("/emojiColor").asText());
    assertEquals("Bravo", post.at("/reactions/0/emoji").asText());
    assertEquals(A, post.at("/reactions/0/users/0/handle").asText());
    postAs(A, "emoji", badge);
    assertEquals(3, api(A, "emoji", null, 200).size());
  }

  @Test
  void customReactionsUseBothWordAndColorAndCanBeSharedByOthers() throws Exception {
    connect();
    long id = postAs(A, "threads/ben/messages", message("Hello")).asLong();
    String path = "/messages/" + id + "/reactions";
    var badge = Map.of("emoji", "Bravo", "color", "#ff4455");
    postAs(A, "threads/ben" + path, badge);
    postAs(B, "threads/alf" + path, badge);
    postAs(B, "threads/alf" + path, Map.of("emoji", "Bravo", "color", "#44ff55"));
    var reactions = api(A, "inbox", null, 200).at("/threads/0/messages/0/reactions");
    assertEquals(2, reactions.size());
    assertEquals("Bravo", reactions.at("/0/emoji").asText());
    assertEquals("#ff4455", reactions.at("/0/color").asText());
    assertEquals(2, reactions.at("/0/users").size());
    assertEquals(1, reactions.at("/1/users").size());
    postAs(A, "threads/ben" + path, Map.of("emoji", "Bravo", "color", "#FF4455"));
    reactions = api(B, "inbox", null, 200).at("/threads/0/messages/0/reactions");
    assertEquals(1, reactions.at("/0/users").size());
    assertEquals(B, reactions.at("/0/users/0/handle").asText());
    api(A, "threads/ben" + path, Map.of("emoji", "!", "color", "#ffffff"), 409);
  }

  @Test
  void customMessagesPreserveStyleAcrossRetriesAndForwarding() throws Exception {
    connect();
    String path = "threads/ben/messages";
    var input = new HashMap<>(message("Go Team"));
    input.put("emojiColor", "#1ADF33");
    long id = postAs(A, path, input).asLong();
    var entry = api(B, "inbox", null, 200).at("/threads/0/messages/0");
    assertEquals("#1adf33", entry.at("/emojiColor").asText());
    assertEquals("Go Team", entry.at("/body").asText());
    assertEquals(id, postAs(A, path, input).asLong());
    input.put("emojiColor", "#123456");
    api(A, path, input, 409);
    api(A, path + "/" + id + "/action", Map.of("action", "edit", "body", "changed"), 409);
    postAs(
        A,
        path + "/forward",
        Map.of("ids", List.of(id), "peers", List.of(B), "requestId", UUID.randomUUID()));
    postAs(A, path + "/" + id + "/action", Map.of("action", "recall"));
    var messages = api(B, "inbox", null, 200).at("/threads/0/messages");
    assertTrue(messages.at("/0/emojiColor").isNull());
    assertEquals("#1adf33", messages.at("/1/emojiColor").asText());
    assertEquals("Go Team", messages.at("/1/body").asText());
    api(
        A,
        path,
        Map.of("body", "👍", "emojiColor", "#112233", "requestId", UUID.randomUUID()),
        409);
  }

  @Test
  void simultaneousReactionClicksRespectGroupMembershipAndUserIdentity() throws Exception {
    connect();
    String room = postAs(A, "groups", Map.of("title", "Lunch")).get("id").asText();
    String path = "groups/" + room + "/", thread = "threads/" + room;
    var wave = Map.of("emoji", "👋");
    long before = postAs(A, thread + "/messages", message("before")).asLong();
    postAs(A, path + "invite", Map.of("target", B));
    postAs(B, path + "accept", Map.of());
    api(B, thread + "/messages/" + before + "/reactions", wave, 409);
    long id = postAs(A, thread + "/messages", message("after")).asLong();
    String reactions = thread + "/messages/" + id + "/reactions";
    try (var pool = Executors.newFixedThreadPool(3)) {
      var clicks =
          List.of(A, B, B).stream()
              .map(user -> pool.submit(() -> postAs(user, reactions, wave)))
              .toList();
      for (var click : clicks) click.get(10, TimeUnit.SECONDS);
    }
    var result = postAs(B, thread + "/messages/lookup", Map.of("ids", List.of(id)));
    var users = result.at("/0/reactions/0/users");
    assertEquals(1, users.size());
    assertEquals(A, users.at("/0/handle").asText());
    postAs(A, path + "remove", Map.of("target", B));
    api(B, reactions, wave, 409);
    postAs(A, path + "close", Map.of());
    api(A, reactions, wave, 409);
  }

  @Test
  void newPasswordsRequireAllCharacterTypesAndCountUnicodeCodePoints() throws Exception {
    for (String invalid :
        List.of(
            "Abc1!xy",
            "abcdef1!",
            "ABCDEF1!",
            "Abcdefg!",
            "Abcdef1 ",
            "Abcdef1\u00a0",
            "Abcdef1\t",
            "Ab1!" + "x".repeat(125),
            "Password1!")) {
      api(
          A,
          "account/password",
          Map.of("current", PASS, "password", invalid, "confirm", invalid),
          409);
    }
    var cases = Map.of(A, "Riv3r#7x", B, "Z 8@rame", C, "Éb1!" + "😀".repeat(124));
    for (var entry : cases.entrySet()) {
      String user = entry.getKey(), valid = entry.getValue();
      postAs(
          user, "account/password", Map.of("current", PASS, "password", valid, "confirm", valid));
      postAs(user, "auth/login", Map.of("login", user, "password", valid));
    }
  }

  @Test
  void messageEditsRepliesRecallAndPrivateDeletionRespectOwnership() throws Exception {
    connect();
    postAs(A, "threads/ben/messages", message("Original"));
    long id = api(A, "inbox", null, 200).at("/threads/0/messages/0/id").asLong();
    String action = "threads/ben/messages/" + id + "/action";
    api(
        B,
        "threads/alf/messages/" + id + "/action",
        Map.of("action", "edit", "body", "Spoofed"),
        409);
    api(C, action, Map.of("action", "recall"), 409);
    postAs(
        B,
        "threads/alf/messages",
        Map.of("requestId", UUID.randomUUID(), "body", "Reply", "replyId", id));
    postAs(A, action, Map.of("action", "edit", "body", "Corrected"));
    var received = api(B, "inbox", null, 200).at("/threads/0/messages");
    assertEquals("Corrected", received.get(0).get("body").asText());
    assertTrue(received.get(0).get("editedAt").asLong() > 0);
    assertEquals("Corrected", received.get(1).at("/reply/body").asText());
    postAs(B, "threads/alf/messages/" + id + "/action", Map.of("action", "pin"));
    assertEquals(0, api(A, "inbox", null, 200).at("/threads/0/pinnedMessages").size());
    assertEquals(1, api(B, "inbox", null, 200).at("/threads/0/pinnedMessages").size());
    postAs(A, action, Map.of("action", "recall"));
    received = api(B, "inbox", null, 200).at("/threads/0/messages");
    assertTrue(received.get(0).get("recalled").asBoolean());
    assertEquals("", received.get(0).get("body").asText());
    assertTrue(received.get(1).at("/reply/recalled").asBoolean());
    assertEquals(0, api(B, "inbox", null, 200).at("/threads/0/pinnedMessages").size());
    postAs(A, action, Map.of("action", "delete"));
    assertEquals(1, api(A, "inbox", null, 200).at("/threads/0/messages").size());
    assertEquals(2, api(B, "inbox", null, 200).at("/threads/0/messages").size());
    api(
        B,
        "threads/alf/messages",
        Map.of("requestId", UUID.randomUUID(), "body", "Reply", "replyId", id),
        409);
  }

  @Test
  void attachmentUploadsAreDurableIdempotentAndRevokedOnRecall() throws Exception {
    connect();
    String request = UUID.randomUUID().toString();
    byte[] bytes = "Folder content".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    var file = new MockMultipartFile("files", "project/docs/readme.txt", "text/plain", bytes);
    for (int i = 0; i < 2; i++) {
      assertEquals(
          200,
          mvc.perform(
                  multipart("/api/threads/ben/messages/upload")
                      .file(file)
                      .param("requestId", request)
                      .param("body", "")
                      .header("X-Relay", "1")
                      .cookie(new Cookie("relay_session", A)))
              .andReturn()
              .getResponse()
              .getStatus());
    }
    var entry = api(B, "inbox", null, 200).at("/threads/0/messages/0");
    assertEquals("project/docs/readme.txt", entry.at("/attachments/0/name").asText());
    assertEquals(1, db.queryForObject("select count(*) from attachments", Integer.class));
    String path = "/api/threads/alf/attachments/" + entry.at("/attachments/0/id").asText();
    var response =
        mvc.perform(get(path).header("X-Relay", "1").cookie(new Cookie("relay_session", B)))
            .andReturn()
            .getResponse();
    assertEquals(200, response.getStatus());
    assertArrayEquals(bytes, response.getContentAsByteArray());
    assertEquals("application/octet-stream", response.getContentType());
    assertFalse(
        db.queryForMap("select content from attachments")
            .get("content")
            .toString()
            .contains("Folder content"));
    assertEquals(
        409,
        mvc.perform(get(path).header("X-Relay", "1").cookie(new Cookie("relay_session", C)))
            .andReturn()
            .getResponse()
            .getStatus());
    var altered =
        new MockMultipartFile(
            "files", "project/docs/readme.txt", "text/plain", "Changed".getBytes());
    assertEquals(
        409,
        mvc.perform(
                multipart("/api/threads/ben/messages/upload")
                    .file(altered)
                    .param("requestId", request)
                    .param("body", "")
                    .header("X-Relay", "1")
                    .cookie(new Cookie("relay_session", A)))
            .andReturn()
            .getResponse()
            .getStatus());
    var forward =
        Map.of(
            "requestId",
            UUID.randomUUID(),
            "ids",
            List.of(entry.get("id").asLong()),
            "peers",
            List.of(B));
    postAs(A, "threads/ben/messages/forward", forward);
    postAs(A, "threads/ben/messages/forward", forward);
    assertEquals(2, api(B, "inbox", null, 200).at("/threads/0/messages").size());
    assertTrue(api(B, "inbox", null, 200).at("/threads/0/messages/1/forwarded").asBoolean());
    postAs(
        A,
        "threads/ben/messages/" + entry.get("id").asLong() + "/action",
        Map.of("action", "recall"));
    assertEquals(
        409,
        mvc.perform(get(path).header("X-Relay", "1").cookie(new Cookie("relay_session", B)))
            .andReturn()
            .getResponse()
            .getStatus());
    assertEquals(1, db.queryForObject("select count(*) from attachments", Integer.class));
    var invalid = new MockMultipartFile("files", "../secret.txt", "text/plain", bytes);
    assertEquals(
        409,
        mvc.perform(
                multipart("/api/threads/ben/messages/upload")
                    .file(invalid)
                    .param("requestId", UUID.randomUUID().toString())
                    .param("body", "")
                    .header("X-Relay", "1")
                    .cookie(new Cookie("relay_session", A)))
            .andReturn()
            .getResponse()
            .getStatus());
  }

  @Test
  void bulkActionsAreAtomicAndForwardingRequiresSourceAndDestinationAccess() throws Exception {
    connect();
    postAs(A, "threads/ben/messages", message("First"));
    postAs(A, "threads/ben/messages", message("Second"));
    var messages = api(A, "inbox", null, 200).at("/threads/0/messages");
    long first = messages.get(0).get("id").asLong(), second = messages.get(1).get("id").asLong();
    api(
        A,
        "threads/ben/messages/actions",
        Map.of("ids", List.of(first, Long.MAX_VALUE), "action", "delete"),
        409);
    assertEquals(2, api(A, "inbox", null, 200).at("/threads/0/messages").size());
    api(
        A,
        "threads/ben/messages/forward",
        Map.of("requestId", UUID.randomUUID(), "ids", List.of(first), "peers", List.of(C)),
        409);
    api(
        C,
        "threads/ben/messages/forward",
        Map.of("requestId", UUID.randomUUID(), "ids", List.of(first), "peers", List.of(A)),
        409);
    postAs(
        B,
        "threads/alf/messages/actions",
        Map.of("ids", List.of(first, second), "action", "delete"));
    var thread = api(B, "inbox", null, 200).at("/threads/0");
    assertEquals(0, thread.get("messages").size());
    assertEquals(0, thread.get("unread").asInt());
    api(
        B,
        "threads/alf/messages/forward",
        Map.of("requestId", UUID.randomUUID(), "ids", List.of(first), "peers", List.of(A)),
        409);
    assertEquals(2, api(A, "inbox", null, 200).at("/threads/0/messages").size());
  }

  @Test
  void callsRequireConsentAndStayBoundToTheAnsweringDevice() throws Exception {
    var client = UUID.randomUUID();
    var start = Map.of("client", client, "peer", B, "video", true, "offer", "v=0 offer");
    api(A, "calls/start", start, 409);
    connect();
    var id = postAs(A, "calls/start", start).get("id").asText();
    var command = Map.of("client", client, "id", id);
    assertTrue(postAs(C, "calls/status", command).isEmpty());
    api(C, "calls/accept", command, 409);
    var incoming = postAs(B, "calls/status", command);
    assertTrue(incoming.get("incoming").asBoolean());
    assertFalse(incoming.has("offer"));
    assertEquals("v=0 offer", postAs(B, "calls/accept", command).get("offer").asText());
    device(B, "other");
    api("other", "calls/end", command, 409);
    api("other", "calls/answer", Map.of("client", client, "id", id, "answer", "v=0 b"), 409);
    postAs(B, "calls/answer", Map.of("client", client, "id", id, "answer", "v=0 b"));
    assertEquals("v=0 b", postAs(A, "calls/status", command).get("answer").asText());
    postAs(B, "contacts/alf/block", Map.of());
    assertTrue(postAs(A, "calls/status", command).isEmpty());
    api(A, "calls/start", start, 409);
    assertFalse(exists("positions"));
    assertFalse(exists("posts"));
  }

  @Test
  void pinsArePrivateAndIndependentOfReadPositions() throws Exception {
    connect();
    postAs(B, "threads/alf/messages", message("Unread"));
    var pin = Map.of("pinned", true);
    api(C, "threads/alf/pin", pin, 409);
    postAs(A, "threads/ben/pin", pin);
    var thread = api(A, "inbox", null, 200).at("/threads/0");
    long at = thread.get("pinnedAt").asLong();
    assertTrue(at > 0);
    assertEquals(1, thread.get("unread").asInt());
    assertEquals(0, api(B, "inbox", null, 200).at("/threads/0/pinnedAt").asLong());
    postAs(A, "threads/ben/read/" + thread.at("/messages/0/id").asLong(), Map.of());
    postAs(A, "threads/ben/pin", pin);
    assertEquals(at, api(A, "inbox", null, 200).at("/threads/0/pinnedAt").asLong());
    postAs(A, "threads/ben/pin", Map.of("pinned", false));
    var unpinned = api(A, "inbox", null, 200).at("/threads/0");
    assertEquals(0, unpinned.get("pinnedAt").asLong());
    assertEquals(0, unpinned.get("unread").asInt());
    var room = postAs(A, "groups", Map.of("title", "Coffee")).get("id").asText();
    api(C, "threads/" + room + "/pin", pin, 409);
    postAs(A, "threads/" + room + "/pin", pin);
    assertTrue(api(A, "inbox", null, 200).at("/threads/1/pinnedAt").asLong() > 0);
  }

  @Test
  void typingRequiresCurrentAccessAndDoesNotWriteMessagesOrReadPositions() throws Exception {
    connect();
    var client = UUID.randomUUID();
    var input = Map.of("clientId", client, "active", true);
    try {
      postAs(B, "threads/alf/typing", input);
      var seen = api(A, "threads/ben/typing", null, 200);
      assertEquals(B, seen.get(0).get("handle").asText());
      assertTrue(api(B, "threads/alf/typing", null, 200).isEmpty());
      api(C, "threads/alf/typing", null, 409);
      assertFalse(exists("posts"));
      assertFalse(exists("positions"));
      postAs(B, "threads/alf/typing", Map.of("clientId", client, "active", false));
      assertTrue(api(A, "threads/ben/typing", null, 200).isEmpty());
      postAs(B, "threads/alf/typing", input);
      db.update("delete from devices where handle=?", B);
      assertTrue(api(A, "threads/ben/typing", null, 200).isEmpty());
      device(B, B);
      postAs(B, "contacts/alf/block", Map.of());
      api(A, "threads/ben/typing", null, 409);
      api(B, "threads/alf/typing", input, 409);
    } finally {
      newTypingCleanup(client);
    }
  }

  @Autowired TypingPresence presence;

  void newTypingCleanup(UUID client) {
    presence.update(new TypingPresence.Key("alf:ben", Keys.hash(B), client), B, 0, false);
  }

  @Test
  void typingFromAnEarlierMembershipPeriodDoesNotReappearAfterRejoining() throws Exception {
    connect();
    String room = postAs(A, "groups", Map.of("title", "Typing")).get("id").asText();
    String path = "groups/" + room + "/";
    postAs(A, path + "invite", Map.of("target", B));
    postAs(B, path + "accept", Map.of());
    postAs(B, "threads/" + room + "/typing", Map.of("clientId", UUID.randomUUID(), "active", true));
    assertEquals(B, api(A, "threads/" + room + "/typing", null, 200).get(0).get("handle").asText());
    postAs(A, path + "remove", Map.of("target", B));
    assertTrue(api(A, "threads/" + room + "/typing", null, 200).isEmpty());
    api(B, "threads/" + room + "/typing", null, 409);
    postAs(A, path + "invite", Map.of("target", B));
    postAs(B, path + "accept", Map.of());
    assertTrue(api(A, "threads/" + room + "/typing", null, 200).isEmpty());
    postAs(A, path + "close", Map.of());
    api(A, "threads/" + room + "/typing", null, 409);
  }

  @Test
  void consentAndHistory() throws Exception {
    String path = "threads/ben/messages";
    var msg = message("hello");
    api(A, path, msg, 409);
    postAs(A, "contacts/ben/request", Map.of());
    api(A, "contacts/ben/accept", Map.of(), 409);
    connect();
    postAs(A, path, msg);
    postAs(B, "contacts/alf/block", Map.of());
    api(A, "contacts/ben/request", Map.of(), 409);
    postAs(B, "contacts/alf/unblock", Map.of());
    api(A, path, message("new"), 409);
    assertEquals(1, api(A, "inbox", null, 200).at("/threads/0/messages").size());
    assertEquals(0, api(C, "inbox", null, 200).get("threads").size());
    api(C, "threads/ben?before=100", null, 409);
  }

  @Test
  void checkingAnUncertainSendNeverWritesOrDisclosesAnotherSendersReceipt() throws Exception {
    connect();
    var msg = message("receipt test");
    String path = "threads/ben/messages/" + msg.get("requestId");
    assertFalse(api(A, path, null, 200).get("accepted").asBoolean());
    assertFalse(exists("posts where author=?", A));
    postAs(A, "threads/ben/messages", msg);
    assertTrue(api(A, path, null, 200).get("accepted").asBoolean());
    assertFalse(
        api(B, "threads/alf/messages/" + msg.get("requestId"), null, 200)
            .get("accepted")
            .asBoolean());
    api(C, path, null, 409);
  }

  @Test
  void retryAndReadPositions() throws Exception {
    connect();
    var msg = message("same");
    try (var pool = Executors.newFixedThreadPool(4)) {
      var tasks =
          IntStream.range(0, 4)
              .mapToObj(i -> pool.submit(() -> postAs(A, "threads/ben/messages", msg)))
              .toList();
      for (var future : tasks) future.get();
    }
    postAs(A, "threads/ben/messages", message("same"));
    var history = api(B, "inbox", null, 200).at("/threads/0/messages");
    assertEquals(2, history.size());
    for (int i : List.of(1, 0)) postAs(B, "threads/alf/read/" + history.get(i).get("id"), Map.of());
    assertEquals(0, api(B, "inbox", null, 200).at("/threads/0/unread").asInt());
    assertEquals(0, api(A, "inbox", null, 200).at("/threads/0/seen").asLong());
  }

  @Test
  void boundaries() throws Exception {
    connect();
    String text = "👨‍👩‍👧‍👦".repeat(4000);
    postAs(A, "threads/ben/messages", message(text));
    for (String bad : List.of("   ", text + "a")) api(A, "threads/ben/messages", message(bad), 409);
    api(A, "account/profile", Map.of("name", "李".repeat(51)), 409);
    postAs(A, "account/profile", Map.of("name", "李".repeat(50), "bio", "文".repeat(160)));
    api(A, "contacts?handle=BE", null, 409);
    assertFalse(api(A, "contacts?handle=BEN", null, 200).has("email"));
  }

  @Test
  void credentialsAndRevocation() throws Exception {
    api("forged", "inbox", null, 401);
    mvc.perform(get("/api/inbox").header("X-Demo", A))
        .andExpect(r -> assertEquals(403, r.getResponse().getStatus()));
    for (int n = 0; n < 4; n++) device(A, "device" + n);
    var creds = Map.of("login", "ALF", "password", PASS);
    assertEquals(5, postAs("new", "auth/login", creds).get("devices").size());
    api("new", "auth/login", Map.of("login", A, "password", PASS, "replace", "stale"), 409);
    postAs("new", "auth/login", Map.of("login", A, "password", PASS, "replace", "device2"));
    api("device2", "inbox", null, 401);
    String email = "alf@relay.test";
    var data = Map.of("email", email, "code", "proof", "password", PASS, "confirm", PASS);
    db.update(
        "insert into proofs values(?,?,?,?,?)",
        Keys.hash("proof"),
        "Reset",
        email,
        "",
        clock.millis() - 1);
    api("new", "auth/reset", data, 409);
    db.update("update proofs set expires=?", clock.millis() + 900000);
    postAs("new", "auth/reset", data);
    api("new", "auth/reset", data, 409);
    api(A, "inbox", null, 401);
    assertFalse(exists("devices where handle=?", A));
  }

  @Test
  void deviceAndEmailChangesRequireProof() throws Exception {
    String next = "new-address@relay.test";
    var data = Map.of("email", next, "current", PASS, "code", "ok");
    api(A, "account/email", data, 409);
    db.update(
        "insert into proofs values(?,?,?,?,?)",
        Keys.hash("ok"),
        "Email",
        next,
        A,
        clock.millis() + 900000);
    api(B, "account/email", data, 409);
    postAs(A, "account/email", data);
    assertEquals(next, api(A, "inbox", null, 200).at("/self/email").asText());
    api(A, "account/revoke", Map.of("id", B), 409);
    api(B, "inbox", null, 200);
    postAs(A, "account/revoke", Map.of("id", "all"));
    api(A, "inbox", null, 401);
  }

  @Test
  void expireDeclineAndRestore() throws Exception {
    postAs(A, "contacts/ben/request", Map.of());
    postAs(B, "contacts/alf/decline", Map.of());
    api(A, "contacts/ben/request", Map.of(), 409);
    db.update("update links set changed=?", clock.millis() - Rules.DAY * 7);
    postAs(A, "contacts/ben/request", Map.of());
    db.update("update links set changed=?", clock.millis() - Rules.DAY * 30);
    api(B, "contacts/alf/accept", Map.of(), 409);
    connect();
    postAs(A, "account/delete", Map.of("current", PASS));
    String address = "alf@relay.test";
    db.update(
        "insert into proofs values(?,?,?,?,?)",
        Keys.hash("restore"),
        "Restore",
        address,
        "",
        clock.millis() + 900000);
    var proof = Map.of("email", address, "code", "restore");
    postAs("guest", "auth/restore", proof);
    api("guest", "auth/restore", proof, 409);
    assertTrue(access.connected(A, B));
    api(A, "inbox", null, 401);
  }

  @Test
  void privateLinksRequireReviewAndOnlyCurrentModeratorsCanDecide() throws Exception {
    String room = postAs(A, "groups", Map.of("title", "Sketches")).get("id").asText();
    String path = "groups/" + room + "/";
    api(B, path + "share", Map.of(), 409);
    String link = "groups/access/" + postAs(A, path + "share", Map.of()).get("key").asText();
    assertEquals("private", api(B, link, null, 200).get("visibility").asText());
    assertFalse(postAs(B, link, Map.of()).get("joined").asBoolean());
    postAs(B, link, Map.of());
    assertEquals(1, api(A, "inbox", null, 200).at("/threads/0/requests").size());
    api(B, "threads/" + room + "?before=100", null, 409);
    postAs(A, path + "approve", Map.of("target", B));
    postAs(C, link, Map.of());
    assertTrue(api(B, "inbox", null, 200).at("/threads/0/requests").isMissingNode());
    api(B, path + "approve", Map.of("target", C), 409);
    postAs(A, path + "promote", Map.of("target", B));
    assertEquals(C, api(B, "inbox", null, 200).at("/threads/0/requests/0/handle").asText());
    api(B, path + "edit", Map.of("title", "Other"), 409);
    api(B, path + "remove", Map.of("target", A), 409);
    postAs(B, path + "reject", Map.of("target", C));
    assertFalse(api(C, link, null, 200).get("requested").asBoolean());
    postAs(C, link, Map.of());
    postAs(A, "threads/" + room + "/messages", message("before admission"));
    postAs(B, path + "approve", Map.of("target", C));
    api(A, path + "approve", Map.of("target", C), 409);
    assertEquals(0, api(C, "inbox", null, 200).at("/threads/0/messages").size());
    postAs(B, path + "leave", Map.of());
    postAs(B, link, Map.of());
    postAs(A, path + "approve", Map.of("target", B));
    assertFalse(api(B, "inbox", null, 200).at("/threads/0/is_admin").asBoolean());
    postAs(A, path + "reset-link", Map.of());
    api(C, link, null, 409);
    api(C, link, Map.of(), 409);
  }

  @Test
  void publicAccessAndAdminLimitsSurviveOwnershipTransfer() throws Exception {
    String id =
        postAs(A, "groups", Map.of("title", "Open", "visibility", "public")).get("id").asText();
    String path = "groups/" + id + "/";
    String link = "groups/access/" + postAs(A, path + "share", Map.of()).get("key").asText();
    for (String user : List.of("dan", "eve")) {
      db.update(
          "insert into accounts(handle,display_name,created) values(?,?,?)",
          user,
          user,
          clock.millis());
      device(user, user);
    }
    for (String user : List.of(B, C, "dan", "eve"))
      assertTrue(postAs(user, link, Map.of()).get("joined").asBoolean());
    postAs(B, link, Map.of());
    assertEquals(5, api(A, link, null, 200).get("count").asInt());
    for (String user : List.of(B, C, "dan")) postAs(A, path + "promote", Map.of("target", user));
    api(A, path + "promote", Map.of("target", "eve"), 409);
    api(B, path + "demote", Map.of("target", C), 409);
    postAs(A, path + "demote", Map.of("target", "dan"));
    postAs(A, path + "promote", Map.of("target", "eve"));
    postAs(A, path + "offer", Map.of("target", B));
    postAs(B, path + "take", Map.of());
    postAs(B, path + "promote", Map.of("target", "dan"));
    postAs(B, path + "edit", Map.of("title", "Closed circle", "visibility", "private"));
    postAs(A, path + "leave", Map.of());
    assertFalse(postAs(A, link, Map.of()).get("joined").asBoolean());
    postAs(B, path + "close", Map.of());
    api(A, link, Map.of(), 409);
  }

  @Test
  void finalGroupPlaceIsExclusive() throws Exception {
    connect();
    postAs(A, "contacts/cam/request", Map.of());
    postAs(C, "contacts/alf/accept", Map.of());
    String id = postAs(A, "groups", Map.of("title", "Capacity")).get("id").asText();
    String base = "groups/" + id + "/";
    for (int i = 0; i < 98; i++) {
      var name = "user" + i;
      db.update(
          "insert into accounts(handle,display_name,created) values(?,?,?)",
          name,
          name,
          clock.millis());
      db.update("insert into participants(room,member_id,since_id) values(?,?,0)", id, name);
    }
    for (var peer : List.of(B, C)) postAs(A, base + "invite", Map.of("target", peer));
    try (var pool = Executors.newFixedThreadPool(2)) {
      var tasks =
          List.of(B, C).stream()
              .map(
                  me ->
                      pool.submit(
                          () ->
                              mvc.perform(
                                      post("/api/" + base + "accept")
                                          .header("X-Relay", "1")
                                          .cookie(new Cookie("relay_session", me))
                                          .contentType("application/json")
                                          .content("{}"))
                                  .andReturn()
                                  .getResponse()
                                  .getStatus()))
              .toList();
      var results = new TreeSet<Integer>();
      for (var f : tasks) results.add(f.get());
      assertEquals(Set.of(200, 409), results);
    }
    assertEquals(100, strings("select member_id from participants where room=?", id).size());
  }

  @Test
  void capacityAndExpiry() throws Exception {
    var ids = IntStream.range(0, 999).mapToObj(i -> new Object[] {"user" + i}).toList();
    db.batchUpdate("insert into accounts(handle,display_name,created) values(?,'test',0)", ids);
    db.batchUpdate("insert into links(a,b,state) values('alf',?,'connected')", ids);
    connect();
    postAs(C, "contacts/alf/request", Map.of());
    api(A, "contacts/cam/accept", Map.of(), 409);
    assertFalse(access.connected(A, C));
    assertEquals(1000, strings("select b from links where a='alf' and state='connected'").size());
  }

  @Test
  void privacyApprovalErasesOnlyTheClaimantsRecord() throws Exception {
    connect();
    postAs(A, "threads/ben/messages", message("erase this one"));
    postAs(B, "threads/alf/messages", message("preserve"));
    var records = db.queryForList("select * from posts order by id");
    assertNotEquals("erase this one", records.getFirst().get("body"));
    var receipt =
        postAs(
            A,
            "support",
            Map.of("kind", "Privacy", "current", PASS, "evidence", "remove my message"));
    var ref = "support/" + receipt.get("ref").asText();
    postAs(C, ref, Map.of("action", "claim"));
    for (int i : List.of(1, 0)) {
      api(
          C,
          ref,
          Map.of(
              "action",
              "approve",
              "verified",
              "yes",
              "message",
              records.get(i).get("id").toString(),
              "outcome",
              "Removed as requested"),
          i == 0 ? 200 : 409);
    }
    assertEquals(1, api(A, "inbox", null, 200).at("/threads/0/messages").size());
    assertEquals("Removed as requested", api(A, "support", null, 200).at("/0/outcome").asText());
  }

  @Test
  void groupAuthorityPeriodAndClosure() throws Exception {
    connect();
    String room = postAs(A, "groups", Map.of("title", "private")).get("id").asText();
    String path = "groups/" + room + "/", thread = "threads/" + room;
    postAs(A, thread + "/messages", message("before"));
    postAs(A, path + "invite", Map.of("target", B));
    api(B, thread + "?before=100", null, 409);
    postAs(B, path + "accept", Map.of());
    postAs(B, thread + "/messages", message("member"));
    api(B, path + "close", Map.of(), 409);
    api(A, path + "leave", Map.of(), 409);
    postAs(A, path + "remove", Map.of("target", B));
    api(B, thread + "/messages", message("late"), 409);
    postAs(A, path + "invite", Map.of("target", B));
    postAs(B, path + "accept", Map.of());
    assertEquals(0, api(B, thread + "?before=99999", null, 200).size());
    postAs(A, path + "offer", Map.of("target", B));
    postAs(B, path + "take", Map.of());
    api(A, path + "close", Map.of(), 409);
    postAs(B, path + "close", Map.of());
    api(A, thread + "/messages", message("late"), 409);
    assertEquals(2, api(A, thread + "?before=99999", null, 200).size());
    db.update("update rooms set closed=?", clock.millis() - 31 * Rules.DAY);
    retention.sweep();
    api(A, thread + "?before=99999", null, 409);
  }

  @Test
  void deletionAndTombstones() throws Exception {
    connect();
    long id = postAs(A, "threads/ben/messages", message("retain")).asLong();
    var badge = Map.of("emoji", "Goodbye", "color", "#112233");
    postAs(A, "emoji", badge);
    postAs(A, "threads/ben/messages/" + id + "/reactions", badge);
    api(A, "account/delete", Map.of("current", "wrong"), 409);
    postAs(A, "account/delete", Map.of("current", PASS));
    api(A, "inbox", null, 401);
    db.update("update accounts set deletion=? where handle=?", clock.millis() - 1, A);
    retention.sweep();
    assertFalse(exists("accounts where handle=?", A));
    assertFalse(exists("custom_emoji where owner_id=?", A));
    assertFalse(exists("reactions where actor=?", A));
    var history = api(B, "inbox", null, 200);
    assertEquals("Deleted User", history.at("/threads/0/messages/0/name").asText());
    assertFalse(history.toString().contains("alf"));
  }

  @Test
  void manualSuccessionNeedsOutreachAndConsent() throws Exception {
    connect();
    var id = postAs(A, "groups", Map.of("title", "Recovery group")).get("id").asText();
    postAs(A, "groups/" + id + "/invite", Map.of("target", B));
    postAs(B, "groups/" + id + "/accept", Map.of());
    var claim =
        Map.of(
            "kind", "Succession", "target", id, "evidence", "Owner unavailable", "consent", "yes");
    api(C, "support", claim, 409);
    String path = "support/" + postAs(B, "support", claim).get("ref").asText();
    postAs(C, path, Map.of("action", "claim"));
    var decision =
        Map.of("action", "approve", "outcome", "Approved", "owner", A, "verified", "yes");
    api(C, path, decision, 409);
    postAs(C, path, Map.of("action", "contact-owner"));
    postAs(C, path, decision);
    assertTrue(exists("rooms where id=? and owner_id=?", id, B));
  }

  @Test
  void lostEmailRequiresAccountProofAndAssignedReview() throws Exception {
    String email = "replacement@relay.test";
    var claim =
        Map.of(
            "kind",
            "Recovery",
            "current",
            PASS,
            "email",
            email,
            "code",
            "proof",
            "evidence",
            "Signed in");
    api(A, "support", claim, 409);
    db.update(
        "insert into proofs values(?,?,?,?,?)",
        Keys.hash("proof"),
        "Recovery",
        email,
        A,
        clock.millis() + 900000);
    String path = "support/" + postAs(A, "support", claim).get("ref").asText();
    postAs(C, path, Map.of("action", "claim"));
    api(C, path, Map.of("action", "approve", "outcome", "No verification"), 409);
    postAs(C, path, Map.of("action", "approve", "outcome", "Verified", "verified", "yes"));
    api(A, "inbox", null, 401);
    assertTrue(exists("accounts where handle=? and email=?", A, email));
    org.mockito.Mockito.verify(sender)
        .send(
            org.mockito.ArgumentMatchers.argThat(
                (SimpleMailMessage msg) ->
                    msg.getTo()[0].equals("alf@relay.test") && !msg.getText().contains(email)));
  }

  @Test
  void manualReviewAndSanctions() throws Exception {
    var report =
        postAs(
            A,
            "support",
            Map.of("kind", "Report", "target", B, "category", "Threats", "evidence", "safety"));
    String ref = report.get("ref").asText(), path = "support/" + ref;
    api(B, path, null, 409);
    api(C, path, null, 409);
    postAs(C, path, Map.of("action", "claim"));
    assertEquals("safety", api(C, path, null, 200).get("evidence").asText());
    postAs(
        C,
        path,
        Map.of(
            "action",
            "temporary",
            "until",
            String.valueOf(clock.millis() + 900000),
            "outcome",
            "Reviewed"));
    api(B, "inbox", null, 401);
    db.update("update accounts set suspended_until=0 where handle=?", B);
    api(B, "inbox", null, 401);
    postAs(C, path, Map.of("action", "close"));
    db.update("update tickets set closed=?", clock.millis() - 181 * Rules.DAY);
    retention.sweep();
    assertFalse(exists("tickets where ref=?", ref));
  }
}
