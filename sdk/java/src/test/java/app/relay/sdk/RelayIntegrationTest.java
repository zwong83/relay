package app.relay.sdk;

import static org.junit.jupiter.api.Assertions.*;

import app.relay.sdk.outbox.OutboxEntry;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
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
"""
            .formatted(hash));
    var log = dir.resolve("server.log");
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
            .redirectErrorStream(true)
            .redirectOutput(log.toFile());
    server.environment().put("RELAY_CONTENT_KEY", UUID.randomUUID().toString());
    server.environment().put("RELAY_RABBITMQ_ENABLED", "false");
    var process = server.start();
    try {
      var url = awaitServer(process, log);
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
    } finally {
      process.destroy();
      if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly().waitFor();
    }
  }

  private static String awaitServer(Process server, Path log) throws Exception {
    var started = Pattern.compile("Tomcat started on port (\\d+)");
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
    while (server.isAlive() && System.nanoTime() < deadline) {
      var match = started.matcher(Files.readString(log));
      if (match.find()) return "http://127.0.0.1:" + match.group(1);
      Thread.sleep(150);
    }
    throw new AssertionError("Relay did not start. " + Files.readString(log));
  }
}
