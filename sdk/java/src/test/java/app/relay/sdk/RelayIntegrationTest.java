package app.relay.sdk;

import static org.junit.jupiter.api.Assertions.*;

import app.relay.sdk.outbox.OutboxEntry;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

/** Starts the packaged server with an isolated H2 database and a disposable application. */
@EnabledIfSystemProperty(named = "relay.api.jar", matches = ".+")
class RelayIntegrationTest {
  @Test
  void publishesThroughRealRelay(@TempDir Path dir) throws Exception {
    var jar = Path.of(System.getProperty("relay.api.jar")).toAbsolutePath();
    assertTrue(Files.isRegularFile(jar), jar.toString());
    var token = "relay_" + (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "");
    var hash =
        HexFormat.of()
            .formatHex(
                MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    Files.writeString(
        dir.resolve("seed.sql"),
        """
insert into notification_apps(id,name,token_hash) values ('demo','Builds','%s');
insert into accounts(handle,display_name,created) values ('alex','Alex',1),('maya','Maya',1);
insert into accounts(handle,display_name,created,reviewer) values ('owner','Owner',1,true);
insert into devices values ('sdk-device','owner','%s','Test',%d,false);
"""
            .formatted(hash, hash, System.currentTimeMillis()));
    var server =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-jar",
                jar.toString(),
                "--server.port=0",
                "--server.address=127.0.0.1",
                "--spring.datasource.url=jdbc:h2:mem:sdk;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
                "--spring.sql.init.data-locations=file:./seed.sql",
                "--relay.events=")
            .directory(dir.toFile())
            .redirectErrorStream(true);
    server.environment().put("RELAY_CONTENT_KEY", UUID.randomUUID().toString());
    boolean broker = "yes".equals(System.getenv("RELAY_TEST_RABBITMQ"));
    server.environment().put("RELAY_RABBITMQ_ENABLED", Boolean.toString(broker));
    if (broker) {
      server
          .environment()
          .putAll(
              Map.of(
                  "SPRING_RABBITMQ_HOST",
                  "127.0.0.1",
                  "SPRING_RABBITMQ_PORT",
                  "4326",
                  "SPRING_RABBITMQ_VIRTUAL_HOST",
                  "relay",
                  "SPRING_RABBITMQ_USERNAME",
                  "relay-it",
                  "SPRING_RABBITMQ_PASSWORD",
                  "isolated-ci-only",
                  "RELAY_RABBITMQ_MANAGEMENT_URL",
                  "http://127.0.0.1:14326"));
    }
    var process = server.start();
    try {
      var url = awaitServer(process);
      var client = RelayClient.builder().baseUrl(url).token(token).build();
      String channel = client.channels().create("Builds");
      assertEquals(channel, client.channels().update(channel, null, "Engineering", null));
      var messages = client.notifications();
      var batch =
          Notification.builder()
              .channelId(channel)
              .recipientIds(List.of("alex", "missing", "alex", "maya"))
              .eventId("release-1")
              .title("Build complete")
              .description("All tests passed")
              .status("Passed", Notification.Variant.SUCCESS)
              .progress(100)
              .field("Build", "42")
              .footer("Engineering")
              .build();
      assertEquals("standard", messages.preview(batch).get("kind"));
      var result = messages.send(batch);
      assertEquals(
          List.of("alex", "maya"),
          result.delivered().stream().map(NotificationResult.Delivery::recipientId).toList());
      assertEquals(
          List.of(
              new NotificationResult.Skipped(1, "unavailable"),
              new NotificationResult.Skipped(2, "duplicate")),
          result.skipped());
      assertEquals(result, messages.send(batch));
      // A direct retry of a queued event must return the same Relay receipts.
      var db = new JdbcDataSource();
      db.setURL("jdbc:h2:mem:publisher;DB_CLOSE_DELAY=-1");
      try (var publisher =
          RelayClient.builder().baseUrl(url).token(token).outbox(db, "build-alerts").build()) {
        var outbox = publisher.outbox();
        outbox.initializeSchema();
        var job =
            Notification.builder()
                .channelId(channel)
                .recipientIds(List.of("alex", "missing"))
                .eventId("queued-1")
                .title("Queued build")
                .build();
        assertTrue(outbox.enqueue(job));
        assertEquals(OutboxEntry.State.PENDING, outbox.find(job.eventId()).orElseThrow().state());
        assertTrue(outbox.processNext());
        var entry = outbox.find(job.eventId()).orElseThrow();
        assertEquals(OutboxEntry.State.PARTIAL, entry.state());
        assertEquals(entry.result(), publisher.notifications().send(job));
      }
      var first = result.delivered().get(0);
      assertEquals(
          new Receipt(first.id(), first.sent(), channel, "alex", "release-1"),
          messages.receipt(first.id()));

      var layout =
          Map.of("components", List.of(Map.of("type", "text", "text", "Build {{version}}")));
      String template = client.templates().create(channel, "Build", layout);
      assertEquals(template, client.templates().update(template, channel, "Summary", layout));
      var single =
          Notification.builder()
              .recipientId("alex")
              .channelId(channel)
              .eventId("release-2")
              .template(template, Map.of("version", "43"))
              .build();
      var delivery = messages.send(single);
      assertFalse(delivery.brokerConfirmed());
      assertEquals("alex", delivery.delivered().get(0).recipientId());
      assertEquals(delivery, messages.send(single));
      var changed =
          Notification.builder()
              .recipientId("alex")
              .channelId(channel)
              .eventId("release-2")
              .inlineLayout(layout, Map.of("version", "44"))
              .build();
      assertEquals(
          409, assertThrows(RelayException.class, () -> messages.send(changed)).statusCode());
      var invalid = RelayClient.builder().baseUrl(url).token("invalid").build();
      assertEquals(
          401,
          assertThrows(RelayException.class, () -> invalid.notifications().send(batch))
              .statusCode());
      if (broker)
        verifyBroker(url, token, db, channel, messages, delivery.delivered().get(0).id() + 1);
    } finally {
      process.destroy();
      if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly().waitFor();
    }
  }

  private static void verifyBroker(
      String url, String token, JdbcDataSource db, String channel, Notifications http, long nextId)
      throws Exception {
    // Obtain the same restricted credentials a reviewer gets in Studio.
    var admin = HttpClient.newHttpClient();
    var studio =
        HttpRequest.newBuilder().header("X-Relay", "1").header("Cookie", "relay_session=" + token);
    var issue =
        studio
            .copy()
            .uri(URI.create(url + "/api/notification-studio/application"))
            .header("Content-Type", "application/json")
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    """
                    {"action":"issue-rabbit","appId":"demo"}
                    """))
            .build();
    var response = admin.send(issue, HttpResponse.BodyHandlers.ofByteArray());
    assertEquals(200, response.statusCode());
    var password = RelayJson.MAPPER.readTree(response.body()).path("rabbitPassword").asText();
    var check = studio.uri(URI.create(url + "/api/notification-studio")).GET().build();
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
    while (true) {
      var info = admin.send(check, HttpResponse.BodyHandlers.ofByteArray());
      if ("ready".equals(RelayJson.MAPPER.readTree(info.body()).at("/0/rabbitmq/status").asText()))
        break;
      assertTrue(System.nanoTime() < deadline, "Publisher setup timed out");
      Thread.sleep(150);
    }
    String uri = "amqp://relay-pub-demo:" + password + "@127.0.0.1:4326/relay";
    String exchange = "relay.notifications.v1.demo";
    var first =
        Notification.builder()
            .eventId("amqp-direct")
            .channelId(channel)
            .recipientId("alex")
            .title("Deployed ✓")
            .build();
    var queued =
        Notification.builder()
            .eventId("amqp-queued")
            .channelId(channel)
            .recipientIds(List.of("maya", "missing"))
            .title("Batch")
            .build();
    try (var publisher =
        RelayClient.builder().rabbitMq(uri, exchange).outbox(db, "build-alerts").build()) {
      var result = publisher.notifications().send(first);
      assertTrue(result.brokerConfirmed());
      assertTrue(result.delivered().isEmpty());
      assertEquals(result, publisher.notifications().send(first));
      assertTrue(publisher.outbox().enqueue(queued));
      assertTrue(publisher.outbox().processNext());
      assertEquals(
          OutboxEntry.State.PUBLISHED,
          publisher.outbox().find(queued.eventId()).orElseThrow().state());
    }
    // The HTTP receipts prove Relay actually consumed both commands. The duplicate has no new ID.
    awaitReceipt(http, nextId, first.eventId());
    awaitReceipt(http, nextId + 1, queued.eventId());
    assertEquals(nextId, http.send(first).delivered().get(0).id());
    var receipt = http.send(queued);
    assertEquals(nextId + 1, receipt.delivered().get(0).id());
    assertEquals("unavailable", receipt.skipped().get(0).reason());
    try (var mixed =
        RelayClient.builder().baseUrl(url).token(token).rabbitMq(uri, exchange).build()) {
      assertEquals("standard", mixed.notifications().preview(first).get("kind"));
      assertTrue(mixed.notifications().send(first).brokerConfirmed());
      assertEquals(first.eventId(), mixed.notifications().receipt(nextId).eventId());
    }
    try (var forbidden = RelayClient.builder().rabbitMq(uri, exchange + "-other").build()) {
      var error = assertThrows(RelayException.class, () -> forbidden.notifications().send(first));
      assertEquals(RelayException.BrokerFailure.ACCESS, error.brokerFailure().orElseThrow());
      assertFalse(error.toString().contains(password));
    }
    try (var revoked =
        RelayClient.builder().rabbitMq(uri.replace(password, "bad-secret"), exchange).build()) {
      var error = assertThrows(RelayException.class, () -> revoked.notifications().send(first));
      assertEquals(RelayException.BrokerFailure.ACCESS, error.brokerFailure().orElseThrow());
      assertFalse(error.toString().contains("bad-secret"));
    }
  }

  private static void awaitReceipt(Notifications http, long id, String event)
      throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (true) {
      try {
        assertEquals(event, http.receipt(id).eventId());
        return;
      } catch (RelayException error) {
        if (error.statusCode() != 409 || System.nanoTime() >= deadline) throw error;
        Thread.sleep(100);
      }
    }
  }

  private static String awaitServer(Process server) throws Exception {
    var started = Pattern.compile("Tomcat started on port (\\d+)");
    var url = new CompletableFuture<String>();
    // Drain the pipe until shutdown, including after startup, without locking a log file on
    // Windows.
    var reader =
        new Thread(
            () -> {
              var log = new StringBuilder();
              try (var output = server.inputReader()) {
                String line;
                while ((line = output.readLine()) != null) {
                  if (url.isDone()) continue;
                  if (log.length() < 16384) log.append(line).append('\n');
                  var match = started.matcher(line);
                  if (match.find()) url.complete("http://127.0.0.1:" + match.group(1));
                }
                if (!url.isDone())
                  url.completeExceptionally(new AssertionError("Relay did not start. " + log));
              } catch (IOException error) {
                url.completeExceptionally(error);
              }
            },
            "relay-test-output");
    reader.setDaemon(true);
    reader.start();
    return url.get(60, TimeUnit.SECONDS);
  }
}
