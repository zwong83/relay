package app.relay.sdk.outbox;

import static app.relay.sdk.outbox.OutboxEntry.State.*;
import static org.junit.jupiter.api.Assertions.*;

import app.relay.sdk.*;
import com.rabbitmq.client.ConnectionFactory;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;

class RelayOutboxTest {
  private static class TestClock extends Clock {
    volatile Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);

    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    public Clock withZone(ZoneId zone) {
      return Clock.fixed(now, zone);
    }

    public Instant instant() {
      return now;
    }

    void advance(long seconds) {
      now = now.plusSeconds(seconds);
    }
  }

  private final TestClock clock = new TestClock();
  private final List<String> requests = new CopyOnWriteArrayList<>();
  private final String scope = UUID.randomUUID().toString();
  private DataSource db;
  private HttpServer server;
  private RelayClient client;
  private RelayOutbox outbox;
  private volatile int status = 200;
  private volatile String reply = "{\"id\":17,\"sent\":1000}";
  private volatile String retryHeader;
  private volatile CountDownLatch hold;

  @BeforeEach
  void setup() throws Exception {
    String url = System.getenv("RELAY_OUTBOX_TEST_URL");
    if (url == null) {
      var h2 = new JdbcDataSource();
      h2.setURL("jdbc:h2:mem:" + scope + ";DB_CLOSE_DELAY=-1");
      db = h2;
    } else {
      var pg = new PGSimpleDataSource();
      pg.setURL(url);
      pg.setUser("relay");
      pg.setPassword(System.getenv("RELAY_OUTBOX_TEST_PASSWORD"));
      db = pg;
    }
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/notifications",
        exchange -> {
          try (exchange) {
            requests.add(
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            // Drop the connection after reading a complete request, before any receipt arrives.
            if (status == 0) return;
            if (hold != null)
              try {
                hold.await(5, TimeUnit.SECONDS);
              } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
              }
            if (retryHeader != null) exchange.getResponseHeaders().set("Retry-After", retryHeader);
            byte[] response = reply.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, response.length);
            exchange.getResponseBody().write(response);
          }
        });
    server.start();
    client =
        RelayClient.builder()
            .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
            .token("test-secret")
            .build();
    outbox = open(scope);
    outbox.initializeSchema();
  }

  private RelayOutbox open(String application) {
    return new RelayOutbox(db, application, client, Duration.ofSeconds(30), clock);
  }

  @AfterEach
  void close() {
    if (hold != null) hold.countDown();
    if (outbox != null) outbox.close();
    if (server != null) server.stop(0);
  }

  private Notification message(String id) {
    return Notification.builder()
        .eventId(id)
        .channelId("alerts")
        .recipientId("alex")
        .title("Release ✓")
        .field("Build", "42")
        .build();
  }

  private OutboxEntry entry(String id) throws SQLException {
    return outbox.find(id).orElseThrow();
  }

  @Test
  void httpAndAmqpWorkersNeverClaimEachOthersJobs() throws Exception {
    String uri = "amqp://publisher:private@127.0.0.1:1/relay";
    try (var rabbit =
            RelayClient.builder()
                .rabbitMq(uri, "relay.notifications.v1.builds")
                .outbox(db, scope)
                .build();
        var other =
            RelayClient.builder()
                .rabbitMq(uri, "relay.notifications.v1.other")
                .outbox(db, scope)
                .build()) {
      var queue = rabbit.outbox();
      outbox.enqueue(message("http"));
      assertFalse(queue.processNext());
      assertTrue(queue.find("http").isEmpty());
      assertTrue(queue.enqueue(message("broker")));
      assertFalse(queue.enqueue(message("broker")));
      assertThrows(SQLException.class, () -> outbox.enqueue(message("broker")));
      assertFalse(other.outbox().processNext());
      assertTrue(outbox.processNext());
      assertFalse(outbox.processNext());
      assertTrue(queue.processNext());
      var job = queue.find("broker").orElseThrow();
      assertEquals(RETRY_WAIT, job.state());
      assertEquals(1, job.attempts());
      assertTrue(job.availableAt().isAfter(job.updatedAt()));
      assertFalse(job.lastError().contains("private"));
      assertTrue(outbox.list(RETRY_WAIT, 10).isEmpty());
      assertFalse(entry("http").result().brokerConfirmed());
      assertEquals(List.of(message("http").toJson()), requests);
    }
  }

  @Test
  void migratesLegacyHttpRowsAndReadsOldReceipts() throws Exception {
    // Use a dedicated database so the simulated pre-upgrade schema never affects other workers.
    var old = new JdbcDataSource();
    old.setURL("jdbc:h2:mem:legacy-" + scope + ";DB_CLOSE_DELAY=-1");
    var legacy = new RelayOutbox(old, scope, client);
    legacy.initializeSchema();
    legacy.enqueue(message("sent"));
    legacy.processNext();
    legacy.enqueue(message("pending"));
    try (var connection = old.getConnection();
        var statement = connection.createStatement()) {
      statement.execute("alter table relay_notification_outbox drop column destination");
      statement.executeUpdate(
          """
          update relay_notification_outbox set result_json=
          '{"delivered":[{"recipientId":"alex","id":7,"sent":1000}],"skipped":[]}'
          where event_id='sent'
          """);
    }
    legacy.initializeSchema();
    legacy.initializeSchema();
    var result = legacy.find("sent").orElseThrow().result();
    assertFalse(result.brokerConfirmed());
    assertEquals(7, result.delivered().get(0).id());
    assertTrue(legacy.processNext());
    assertEquals(SENT, legacy.find("pending").orElseThrow().state());
  }

  @Test
  @EnabledIfEnvironmentVariable(named = "RELAY_TEST_RABBITMQ", matches = "yes")
  void tracksReturnsNacksAndRecoveryOnARealBroker() throws Exception {
    String url = "amqp://relay-it:isolated-ci-only@127.0.0.1:4326/relay";
    String exchange = "relay.notifications.v1.test-" + scope.substring(0, 8);
    var factory = new ConnectionFactory();
    factory.setUri(url);
    try (var admin = factory.newConnection();
        var channel = admin.createChannel();
        var rabbit = RelayClient.builder().rabbitMq(url, exchange).build();
        var queue = new RelayOutbox(db, scope, rabbit, Duration.ofMinutes(2), clock)) {
      channel.exchangeDeclare(exchange, "direct", false, true, null);
      var name =
          channel
              .queueDeclare(
                  "", false, true, true, Map.of("x-max-length", 1, "x-overflow", "reject-publish"))
              .getQueue();
      var event = message("one");
      queue.enqueue(event);
      assertTrue(queue.processNext());
      var failed = queue.find("one").orElseThrow();
      assertEquals(FAILED, failed.state());
      assertTrue(failed.lastError().contains("7204"));
      assertFalse(outbox.retry("one"));
      channel.queueBind(name, exchange, "publish");
      assertTrue(queue.retry("one"));
      assertTrue(queue.processNext());
      var result = queue.find("one").orElseThrow();
      assertEquals(PUBLISHED, result.state());
      assertTrue(result.result().brokerConfirmed());
      assertTrue(result.result().delivered().isEmpty());
      assertTrue(result.result().skipped().isEmpty());
      assertFalse(queue.retry("one"));
      var second = message("two");
      queue.enqueue(second);
      assertTrue(queue.processNext());
      var retry = queue.find("two").orElseThrow();
      assertEquals(RETRY_WAIT, retry.state());
      assertTrue(retry.lastError().contains("7203"));
      assertEquals(1, retry.attempts());
      assertFalse(queue.processNext());
      var first = channel.basicGet(name, true);
      assertEquals("application/json", first.getProps().getContentType());
      assertEquals(2, first.getProps().getDeliveryMode());
      assertEquals("publish", first.getEnvelope().getRoutingKey());
      assertEquals(event.toJson(), new String(first.getBody(), StandardCharsets.UTF_8));
      clock.advance(10);
      try (var restarted = new RelayOutbox(db, scope, rabbit, Duration.ofMinutes(2), clock)) {
        assertTrue(restarted.processNext());
        assertEquals(PUBLISHED, restarted.find("two").orElseThrow().state());
        assertEquals(
            second.toJson(),
            new String(channel.basicGet(name, true).getBody(), StandardCharsets.UTF_8));
        assertEquals(2, restarted.list(PUBLISHED, 10).size());
      }
      channel.exchangeDelete(exchange);
      var missing = assertThrows(RelayException.class, () -> rabbit.notifications().send(event));
      assertEquals(RelayException.BrokerFailure.EXCHANGE, missing.brokerFailure().orElseThrow());
      // The broker closed the publishing channel. Reuse the same SDK client after repair.
      channel.exchangeDeclare(exchange, "direct", false, true, null);
      channel.queueBind(name, exchange, "publish");
      assertTrue(rabbit.notifications().sendOnce(event).brokerConfirmed());
      assertEquals(
          event.toJson(),
          new String(channel.basicGet(name, true).getBody(), StandardCharsets.UTF_8));
    }
  }

  @Test
  void builderDoesNotAccessDatabaseOrStartWorkerAndCloseStopsPolling() throws Exception {
    var unused = new JdbcDataSource();
    unused.setURL("jdbc:invalid:must-not-open");
    String url = "http://127.0.0.1:" + server.getAddress().getPort();
    try (var direct =
        RelayClient.builder().baseUrl(url).token("test-secret").outbox(unused, scope).build()) {
      assertSame(direct.outbox(), direct.outbox());
      assertEquals(1, direct.notifications().send(message("immediate")).delivered().size());
    }
    var managed = RelayClient.builder().baseUrl(url).token("test-secret").outbox(db, scope).build();
    try (managed) {
      managed.outbox().enqueue(message("event"));
      assertEquals(PENDING, entry("event").state());
      managed.outbox().start(Duration.ofMillis(20));
      await(SENT);
    }
    assertTrue(outbox.enqueue(message("next")));
    assertEquals(PENDING, entry("next").state());
    assertEquals(2, requests.size());
  }

  @Test
  void participatesInBusinessTransactionsAndRejectsConflictingReuses() throws Exception {
    try (var c = db.getConnection()) {
      assertThrows(IllegalArgumentException.class, () -> outbox.enqueue(c, message("1")));
      c.setAutoCommit(false);
      outbox.enqueue(c, message("1"));
      assertFalse(outbox.processNext());
      c.rollback();
      assertTrue(outbox.find("1").isEmpty());
      assertTrue(outbox.enqueue(c, message("1")));
      assertFalse(outbox.enqueue(c, message("1")));
      assertTrue(outbox.enqueue(c, message("2")));
      c.commit();
    }
    assertEquals(2, outbox.list(PENDING, 10).size());
    var conflict =
        Notification.builder()
            .eventId("1")
            .channelId("alerts")
            .recipientId("maya")
            .title("Other")
            .build();
    assertThrows(SQLException.class, () -> outbox.enqueue(conflict));
    assertTrue(outbox.processNext());
    assertEquals(SENT, entry("1").state());
    assertFalse(outbox.enqueue(message("1")));
    assertFalse(outbox.retry("1"));
    assertTrue(open(scope + "-other").find("1").isEmpty());
  }

  @Test
  void recoversAfterDatabaseReopenAndReusesOriginalRequest(@TempDir Path dir) throws Exception {
    var disk = new JdbcDataSource();
    disk.setURL("jdbc:h2:file:" + dir.resolve("outbox").toAbsolutePath());
    db = disk;
    outbox = open(scope);
    outbox.initializeSchema();
    status = 503;
    var input = message("release");
    outbox.enqueue(input);
    assertTrue(outbox.processNext());
    outbox.close();
    assertEquals(List.of(input.toJson()), requests);
    outbox = open(scope);
    outbox.initializeSchema();
    var failure = entry("release");
    assertEquals(RETRY_WAIT, failure.state());
    assertEquals(clock.now.plusSeconds(10), failure.availableAt());
    assertEquals(503, failure.lastStatus());
    assertEquals(1, failure.attempts());
    assertFalse(outbox.processNext());
    clock.advance(10);
    status = 200;
    assertTrue(outbox.processNext());
    assertEquals(List.of(input.toJson(), input.toJson()), requests);
    var sent = entry("release");
    assertEquals(SENT, sent.state());
    assertEquals(17, sent.result().delivered().get(0).id());
    assertEquals(2, sent.attempts());
    assertNull(sent.availableAt());
    assertFalse(outbox.processNext());
  }

  @Test
  void recordsPermanentFailuresWithoutLeakingBodiesAndAllowsManualRetry() throws Exception {
    status = 401;
    reply = "{\"error\":\"private response test-secret\"}";
    outbox.enqueue(message("bad"));
    outbox.processNext();
    var failed = outbox.list(FAILED, 10).get(0);
    assertEquals(401, failed.lastStatus());
    assertFalse(failed.lastError().contains("private"));
    assertFalse(failed.lastError().contains("test-secret"));
    assertFalse(outbox.processNext());
    assertFalse(open(scope + "-other").retry("bad"));
    assertTrue(outbox.retry("bad"));
    assertFalse(outbox.retry("bad"));
    assertEquals(PENDING, entry("bad").state());
    status = 200;
    reply = "{\"id\":9,\"sent\":1000}";
    outbox.processNext();
    assertEquals(2, entry("bad").attempts());
    assertEquals(1, entry("bad").cycleAttempts());
    assertEquals(SENT, entry("bad").state());
    assertTrue(outbox.list(FAILED, 10).isEmpty());
    assertEquals(requests.get(0), requests.get(1));
  }

  @Test
  void schedulesRetriesUntilDeadlineAndCanResetWindow() throws Exception {
    status = 500;
    outbox.enqueue(message("1"));
    for (int delay : new int[] {10, 30, 60, 300, 900, 1800, 3600, 3600}) {
      assertTrue(outbox.processNext());
      assertEquals(clock.now.plusSeconds(delay), entry("1").availableAt());
      clock.advance(delay);
    }
    clock.advance(86400);
    outbox.processNext();
    assertEquals(FAILED, entry("1").state());
    assertEquals(8, requests.size());
    assertTrue(outbox.retry("1"));
    outbox.processNext();
    assertEquals(clock.now.plusSeconds(10), entry("1").availableAt());
    assertEquals(9, entry("1").attempts());
  }

  @Test
  void respectsRateLimitAndRetryAfter() throws Exception {
    status = 429;
    outbox.enqueue(message("a"));
    outbox.processNext();
    assertEquals(clock.now.plusSeconds(60), entry("a").availableAt());
    retryHeader = "180";
    outbox.enqueue(message("b"));
    outbox.processNext();
    assertTrue(entry("b").availableAt().isAfter(clock.now.plusSeconds(170)));
  }

  @Test
  void persistsPartialAndSkippedResultsWithoutResending() throws Exception {
    reply =
        "{\"delivered\":[{\"id\":1,\"sent\":42,\"recipientId\":\"alex\"}],\"skipped\":[{\"index\":1,\"reason\":\"unavailable\"}]}";
    outbox.enqueue(
        Notification.builder()
            .eventId("a")
            .channelId("alerts")
            .title("hello")
            .recipientIds(List.of("alex", "missing"))
            .build());
    outbox.processNext();
    assertEquals(PARTIAL, entry("a").state());
    assertEquals("unavailable", entry("a").result().skipped().get(0).reason());
    assertFalse(outbox.retry("a"));
    reply = "{\"delivered\":[],\"skipped\":[{\"index\":0,\"reason\":\"invalid\"}]}";
    outbox.enqueue(
        Notification.builder()
            .eventId("b")
            .channelId("alerts")
            .title("hello")
            .recipientIds(List.of("bad name"))
            .build());
    outbox.processNext();
    assertEquals(SKIPPED, entry("b").state());
    assertFalse(outbox.processNext());
  }

  @Test
  void reclaimsCrashedWorkersAndIgnoresStaleCompletions() throws Exception {
    outbox.enqueue(message("event"));
    var store = new JdbcStore(db, scope, "http");
    var abandoned = store.claim(clock.millis(), 30000);
    assertFalse(outbox.processNext());
    clock.advance(31);
    assertTrue(outbox.processNext());
    store.fail(abandoned, clock.millis(), null, 500, "late failure");
    assertEquals(SENT, entry("event").state());
    assertEquals(2, entry("event").attempts());
    assertEquals(1, requests.size());
  }

  @Test
  void workerRetriesAfterLostResponseWithoutManualIntervention() throws Exception {
    status = 0;
    outbox.enqueue(message("event"));
    outbox.start(Duration.ofMillis(25));
    await(RETRY_WAIT);
    assertEquals(0, entry("event").lastStatus());
    assertEquals(1, entry("event").attempts());
    status = 200;
    clock.advance(10);
    await(SENT);
    assertEquals(2, entry("event").attempts());
    assertEquals(List.of(message("event").toJson(), message("event").toJson()), requests);
  }

  @Test
  void backgroundWorkerDeliversWhileAnotherWorkerSeesTheLease() throws Exception {
    hold = new CountDownLatch(1);
    outbox.enqueue(message("event"));
    outbox.start(Duration.ofMillis(20));
    assertThrows(IllegalStateException.class, outbox::start);
    await(IN_FLIGHT);
    assertFalse(open(scope).processNext());
    hold.countDown();
    await(SENT);
    assertEquals(1, requests.size());
  }

  private void await(OutboxEntry.State state) throws Exception {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (System.nanoTime() < deadline) {
      if (entry("event").state() == state) return;
      Thread.sleep(15);
    }
    assertEquals(state, entry("event").state());
  }
}
