package app.relay;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import app.relay.shared.domain.Keys;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.*;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:rabbit;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
      "RELAY_CONTENT_KEY=${random.uuid}",
      "relay.events=",
      "relay.password-denylist=",
      "relay.rabbitmq.management-url=http://127.0.0.1:14326",
      "spring.rabbitmq.host=127.0.0.1",
      "spring.rabbitmq.port=4326",
      "spring.rabbitmq.virtual-host=relay",
      "spring.rabbitmq.username=relay-it",
      "spring.rabbitmq.password=isolated-ci-only"
    })
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RELAY_TEST_RABBITMQ", matches = "yes")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RabbitNotificationIntegrationTest {
  static final String APP = "release-monitor-000001";
  static final String OTHER = "finance-department-000002";
  private static final String QUEUE = "relay.notifications.v1";
  private static final String EXCHANGE = QUEUE + "." + APP;
  private static final String TOKEN = "relay_" + "a".repeat(64);
  private static final String BODY =
      """
{"eventId":"deployed","channelId":"n-one","recipientIds":["alf","missing","ben","alf"],"title":"Release"}
""";

  @Autowired JdbcTemplate db;
  @Autowired MockMvc mvc;
  @Autowired SimpleMessageListenerContainer consumer;
  @Autowired ObjectMapper json;
  @MockitoSpyBean AmqpAdmin admin;
  private String password;
  private static final String USER = "relay-pub-" + APP;

  private JsonNode configure(String body) throws Exception {
    var result =
        mvc.perform(
                post("/api/notification-studio/application")
                    .header("X-Relay", "1")
                    .cookie(new Cookie("relay_session", "reviewer"))
                    .contentType("application/json")
                    .content(body))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse();
    return json.readTree(result.getContentAsByteArray());
  }

  private void ready() {
    await()
        .atMost(Duration.ofSeconds(20))
        .untilAsserted(
            () ->
                assertEquals(
                    0,
                    db.queryForObject(
                        "select count(*) from notification_publishers where secret is not null or"
                            + " retry_at is not null",
                        Integer.class)));
  }

  @BeforeAll
  void createPublishers() throws Exception {
    db.update(
        "insert into accounts(handle,email,secret,display_name,created,reviewer)"
            + " values('reviewer','admin@relay.test','unused','Admin',0,true)");
    db.update(
        "insert into devices values ('reviewer','reviewer',?,'Browser',?,false)",
        Keys.hash("reviewer"),
        System.currentTimeMillis());
    JsonNode created =
        configure(
            """
            {"action":"create","name":"Release Monitor"}
            """);
    assertEquals(APP, created.path("id").asText());
    password = created.path("rabbitPassword").asText();
    assertEquals(64, password.length());
    assertEquals(
        OTHER,
        configure(
                """
                {"action":"create","name":"Finance department"}
                """)
            .path("id")
            .asText());
    ready();
    mvc.perform(
            get("/api/notification-studio")
                .header("X-Relay", "1")
                .cookie(new Cookie("relay_session", "reviewer")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[1].rabbitmq.status").value("ready"))
        .andExpect(jsonPath("$[1].rabbitmq.username").value(USER))
        .andExpect(jsonPath("$[1].rabbitmq.exchange").value(EXCHANGE))
        .andExpect(jsonPath("$[1].rabbitPassword").doesNotExist())
        .andExpect(jsonPath("$[1].rabbitmq.password").doesNotExist());
  }

  @Test
  void passwordRotationDisconnectsOldSessions() throws Exception {
    var created =
        configure(
            """
            {"action":"create","name":"Billing"}
            """);
    String first = created.path("rabbitPassword").asText();
    String id = created.path("id").asText();
    String username = "relay-pub-" + id;
    ready();
    var existing = connect(username, first);
    try {
      String next =
          configure(
                  """
                  {"action":"issue-rabbit","appId":"%s"}
                  """
                      .formatted(id))
              .path("rabbitPassword")
              .asText();
      ready();
      await().until(() -> !existing.isOpen());
      assertThrows(AuthenticationFailureException.class, () -> connect(username, first));
      try (var replacement = connect(username, next)) {
        assertTrue(replacement.isOpen());
      }
    } finally {
      if (existing.isOpen()) existing.close();
    }
  }

  @Test
  void retriesProvisioningWithoutExposingThePendingPassword() throws Exception {
    doThrow(new AmqpConnectException(new IOException("offline")))
        .doCallRealMethod()
        .when(admin)
        .declareExchange(argThat(exchange -> exchange.getName().startsWith(QUEUE + ".offline-")));
    var created =
        configure(
            """
            {"action":"create","name":"Offline"}
            """);
    String issued = created.path("rabbitPassword").asText();
    String id = created.path("id").asText();
    await()
        .until(
            () ->
                db.queryForObject(
                        "select retry_at from notification_publishers where id=?", Long.class, id)
                    > 0);
    assertNotEquals(
        issued,
        db.queryForObject(
            "select secret from notification_publishers where id=?", String.class, id));
    db.update("update notification_publishers set retry_at=0 where id=?", id);
    ready();
    try (var publisher = connect("relay-pub-" + id, issued)) {
      assertTrue(publisher.isOpen());
    }
  }

  private Connection connect(String username, String password) throws Exception {
    var factory = new ConnectionFactory();
    factory.setHost("127.0.0.1");
    factory.setPort(4326);
    factory.setVirtualHost("relay");
    factory.setUsername(username);
    factory.setPassword(password);
    factory.setAutomaticRecoveryEnabled(false);
    return factory.newConnection();
  }

  private void send(Channel publisher, String body) throws Exception {
    publisher.basicPublish(
        EXCHANGE,
        "publish",
        true,
        new AMQP.BasicProperties.Builder().deliveryMode(2).contentType("application/json").build(),
        body.getBytes(UTF_8));
    publisher.waitForConfirmsOrDie(5000);
  }

  @Test
  void restrictedPublisherCannotAccessAnotherApplicationOrReadInbox() throws Exception {
    try (var publisher = connect(USER, password)) {
      var read = publisher.createChannel();
      assertThrows(IOException.class, () -> read.basicGet(QUEUE, true));
      assertTrue(read.getCloseReason().getMessage().contains("ACCESS_REFUSED"));
      var write = publisher.createChannel();
      write.basicPublish(QUEUE + "." + OTHER, "publish", true, null, BODY.getBytes(UTF_8));
      await().until(() -> write.getCloseReason() != null);
      assertTrue(write.getCloseReason().getMessage().contains("ACCESS_REFUSED"));
    }
  }

  @Test
  void acceptsBacklogRedeliveryAndHttpRetryButDeadLettersInvalidCommands() throws Exception {
    db.update("update notification_apps set token_hash=? where id=?", Keys.hash(TOKEN), APP);
    db.update(
        "insert into notification_channels(id,app,name,description,avatar) values"
            + " ('n-one',?,'One','',''),('n-two',?,'Two','','')",
        APP,
        OTHER);
    for (String user : new String[] {"alf", "ben"})
      db.update(
          "insert into accounts(handle,email,secret,display_name,created,reviewer)"
              + " values(?,?,?,?,0,false)",
          user,
          user + "@relay.test",
          "unused",
          user);

    try (var admin = connect("relay-it", "isolated-ci-only");
        var broker = admin.createChannel();
        var external = connect(USER, password);
        var publisher = external.createChannel()) {
      publisher.confirmSelect();
      var returned = new AtomicBoolean();
      publisher.addReturnListener(reply -> returned.set(true));
      consumer.stop();
      try {
        send(publisher, BODY);
        try (var disconnected = admin.createChannel()) {
          // Simulate a worker disconnecting with a delivery still outstanding.
          await().until(() -> disconnected.basicGet(QUEUE, false) != null);
        }
        assertEquals(0, db.queryForObject("select count(*) from notifications", Integer.class));
      } finally {
        consumer.start();
      }
      await()
          .atMost(Duration.ofSeconds(15))
          .untilAsserted(
              () ->
                  assertEquals(
                      2,
                      db.queryForObject(
                          "select count(*) from notifications where batch_event_id='deployed'",
                          Integer.class)));
      assertEquals(
          2,
          db.queryForObject(
              "select count(*) from trail where activity='notification-recipient-skipped'",
              Integer.class));
      mvc.perform(
              post("/api/v1/notifications")
                  .header("Authorization", "Bearer " + TOKEN)
                  .contentType("application/json")
                  .content(BODY))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.delivered.length()").value(2));
      db.update("update notification_apps set token_hash=null where id=?", APP);
      send(publisher, BODY);
      send(publisher, "{");
      send(publisher, BODY.replace("Release", "Changed"));
      send(publisher, BODY.replace("deployed", "foreign").replace("n-one", "n-two"));
      send(publisher, BODY.replace("deployed", "next"));
      await()
          .untilAsserted(
              () -> {
                assertEquals(3, broker.messageCount(QUEUE + ".dead"));
                assertEquals(
                    4, db.queryForObject("select count(*) from notifications", Integer.class));
              });
      for (int i = 0; i < 3; i++) {
        var dead = broker.basicGet(QUEUE + ".dead", false);
        assertNotNull(dead);
        var command = new String(dead.getBody(), UTF_8);
        if (command.contains("foreign")) {
          // The operator corrects the channel before replaying the undelivered event.
          send(publisher, command.replace("n-two", "n-one"));
        }
        broker.basicAck(dead.getEnvelope().getDeliveryTag(), false);
      }
      await()
          .untilAsserted(
              () ->
                  assertEquals(
                      2,
                      db.queryForObject(
                          "select count(*) from notifications where batch_event_id='foreign'",
                          Integer.class)));
      assertFalse(returned.get());
    }
  }
}
