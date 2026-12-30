# Relay Java SDK

Use one Java 17+ dependency and the same `Notification` for both transports. Existing HTTP clients continue to use HTTP. Add `.rabbitMq(...)` to route sends and outbox jobs through RabbitMQ.

| Transport | What `notifications().send(message)` waits for | Credentials |
| --- | --- | --- |
| [HTTP](../../notifications.md) (default) | Relay's delivery receipts and skipped recipients | Relay URL and application token |
| [RabbitMQ](#publish-through-rabbitmq) | Broker confirmation of a routed publish | AMQP URI with publisher credentials and a Studio exchange |

With either transport, the [optional JDBC outbox](#optional-outbox) lets you enqueue work in the same transaction as a business change and retry it in the background.

## Install

From the Relay repository root, install the SDK into your local Maven repository.

```sh
mvn -f sdk/java/pom.xml clean install
```

Add the dependency to your application's `pom.xml`. This snapshot is built from source. For shared builds, install the SDK on the build agent or publish it to your organization's Maven registry.

```xml
<dependency>
  <groupId>app.relay</groupId>
  <artifactId>relay-java</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

## Publish through RabbitMQ

[Create a publisher in Notification studio](../../rabbitmq.md#create-a-publisher) and wait for **Ready**. Copy the exchange from **Access** into `RELAY_EXCHANGE`, for example `relay.notifications.v1.release-monitor-000001`. Set `RELAY_CHANNEL_ID` to the channel ID. Store `RELAY_AMQP_URL` as a secret. A local URI looks like `amqp://relay-pub-release-monitor-000001:URL_ENCODED_PASSWORD@127.0.0.1:4316/relay`. Percent-encode credentials and the virtual host. Use `amqps://` in production with a certificate trusted by the JVM and a matching hostname.

```java
import app.relay.sdk.Notification;
import app.relay.sdk.RelayClient;

var message = Notification.builder()
    .channelId(System.getenv("RELAY_CHANNEL_ID"))
    .eventId("build-42-completed")
    .recipientId("alex")
    .title("Build complete")
    .build();

try (var relay = RelayClient.builder()
    .rabbitMq(System.getenv("RELAY_AMQP_URL"), System.getenv("RELAY_EXCHANGE"))
    .build()) {
  var result = relay.notifications().send(message);
  if (result.brokerConfirmed()) System.out.println("RabbitMQ accepted the notification");
}
```

Relay validates and delivers the notification asynchronously. A successful publish has `brokerConfirmed() == true` and empty `delivered()` and `skipped()` lists. Use HTTP if the caller needs per-recipient results.

Reuse one client per application and close it at shutdown. The first publish opens a connection. Concurrent calls share one channel and wait in turn for confirms. RabbitMQ publishing requires no HTTP token. To use preview, receipts, channels or templates on the same client, also configure `.baseUrl(...).token(...)`. Those operations require HTTP. A broker failure never triggers an automatic HTTP send.

## Send a notification over HTTP

Create a channel and issue an application token in **Account settings → Notification studio**. Set `RELAY_URL` to your deployment root, such as `http://127.0.0.1:4310` for local development. Use HTTPS in production. Supply the raw token through `RELAY_TOKEN` and the channel ID through `RELAY_CHANNEL_ID`. Keep the token on a trusted server.

```java
import app.relay.sdk.Notification;
import app.relay.sdk.NotificationResult;
import app.relay.sdk.RelayClient;
import java.util.List;

public class BuildAlerts {
  private final RelayClient relay = RelayClient.builder()
      .baseUrl(System.getenv("RELAY_URL"))
      .token(System.getenv("RELAY_TOKEN"))
      .build();

  public NotificationResult completed(String buildId, List<String> usernames) {
    Notification message = Notification.builder()
        .channelId(System.getenv("RELAY_CHANNEL_ID"))
        .recipientIds(usernames)
        .eventId("build-" + buildId + "-completed")
        .title("Build complete")
        .description("All checks passed")
        .field("Build", buildId)
        .status("Passed", Notification.Variant.SUCCESS)
        .progress(100)
        .footer("Engineering")
        .build();

    return relay.notifications().send(message);
  }
}
```

Reuse one client per application. Call `completed("42", List.of("alex", "maya"))` with actual Relay usernames. For an image, use `.image(dataUri, "Build chart")` with a PNG or JPEG data URI.

- **Batch** uses `.recipientIds(usernames)` with 1–100 entries. Inspect `result.delivered()` and `result.skipped()`. Each skip gives the original zero-based `index()` and `reason()`. A batch can succeed with zero deliveries.
- **Single** uses `.recipientId("alex")` instead. A successful result contains one delivery. An unavailable username raises `RelayException` with status 409.
- **Receipts** confirm storage. For a delivery, call `relay.notifications().receipt(delivery.id())` to look up its channel, recipient, original event ID and Unix millisecond timestamp.
- **Preview** uses `relay.notifications().preview(message)` to return the resolved card as a map without delivering it.

## Channels and templates

```java
String channel = relay.channels().create("Builds");
relay.channels().update(channel, null, "Deployment updates", null);

var layout = java.util.Map.of("components", List.of(
    java.util.Map.of("type", "heading", "text", "Release {{version}}")));
String template = relay.templates().create(channel, "Release", layout);
relay.templates().update(template, channel, "Release updates", layout);

Notification release = Notification.builder()
    .channelId(channel)
    .recipientId("alex")
    .eventId("release-42-alex")
    .template(template, java.util.Map.of("version", "42"))
    .build();
NotificationResult result = relay.notifications().send(release);
```

Pass `null` to retain a channel field. Use an empty string to clear its description or avatar. For inline content, use `.inlineLayout(layout, data)` in place of `.template(template, data)`. Keep standard card fields separate from custom layouts.

## Direct delivery retries

Builder defaults are `.connectTimeout(Duration.ofSeconds(5))`, `.requestTimeout(Duration.ofSeconds(15))` and `.maxRetries(2)`. Use `java.time.Duration` to override them. For RabbitMQ these timeouts apply to connection and handshake, then channel RPCs and the confirmation wait. Set retries to zero or use `sendOnce(message)` if the caller owns retries.

HTTP sends and receipt lookups retry transient I/O failures and HTTP 408, 500, 502, 503 and 504 with exponential backoff starting at 200 ms. Responses with a Retry-After header, rate limits, TLS failures, and channel or template writes are left to the caller. On HTTP 429 wait for Relay's next rate-limit window.

RabbitMQ uses the same backoff for lost connections, timeouts and negative confirms. Interruptions preserve the thread's interrupt flag and end the direct call. For `RelayException`, inspect `brokerFailure()` for the error type, numeric `code()` and retry policy. Fix credentials, TLS, exchange or routing errors before retrying.

If delivery is uncertain, retry the same immutable notification. Relay compares the complete request including JSON key order. The SDK freezes the payload on build and sorts map keys. A new event or a corrected recipient list needs a new event ID. Inspect `RelayException.statusCode()` for the HTTP status, or zero for a transport failure. Invalid builder arguments raise `IllegalArgumentException`.

## Optional outbox

Choose this mode when notifications should survive a restart or a network outage. Supply your application's JDBC `DataSource` and its driver. PostgreSQL and H2 drivers are test-only dependencies in this project. Use persistent storage in production.

Configure one long-lived client per Relay application. Use a stable application key across instances and credential rotations. Separate keys isolate rows for different applications and deployments in the same database. For RabbitMQ, use this builder in the `QueuedAlerts` example below and keep the same schema, worker and transaction code.

```java
relay = RelayClient.builder()
    .rabbitMq(System.getenv("RELAY_AMQP_URL"), System.getenv("RELAY_EXCHANGE"))
    .outbox(database, "build-alerts")
    .build();
```

The HTTP configuration remains available unchanged.

```java
import app.relay.sdk.Notification;
import app.relay.sdk.RelayClient;
import app.relay.sdk.outbox.OutboxEntry;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;

public final class QueuedAlerts implements AutoCloseable {
  private final RelayClient relay;

  public QueuedAlerts(DataSource database) throws SQLException {
    relay = RelayClient.builder()
        .baseUrl(System.getenv("RELAY_URL"))
        .token(System.getenv("RELAY_TOKEN"))
        .outbox(database, "build-alerts")
        .build();
    relay.outbox().initializeSchema();
    relay.outbox().start();
  }

  public boolean completed(Connection transaction, String buildId, String username)
      throws SQLException {
    var message = Notification.builder()
        .channelId(System.getenv("RELAY_CHANNEL_ID"))
        .eventId("build-" + buildId + "-completed")
        .recipientId(username)
        .title("Build completed")
        .field("Build", buildId)
        .build();
    return relay.outbox().enqueue(transaction, message);
  }

  @Override
  public void close() {
    relay.close();
  }
}
```

Building a client opens no database connection and starts no worker. Calling `outbox()` without configuring a data source throws `IllegalStateException`. For managed migrations, apply [schema.sql](src/main/resources/app/relay/sdk/outbox/schema.sql) and omit `initializeSchema()`. Call `start()` only in processes that should deliver jobs. Closing the client stops its worker and leaves your data source open.

Direct calls to `relay.notifications().send(message)` stay synchronous even when the outbox is enabled. Choose one path per event. Existing code that constructs `RelayOutbox` directly can keep doing so and should close that instance itself.

### Upgrade an existing HTTP outbox

Run `initializeSchema()` or apply the updated schema before using the new worker. The additive migration sets `destination` to `http` for existing rows and preserves queued payloads, attempts and receipts. **Upgrade all workers sharing the table before enqueueing RabbitMQ jobs.** Older workers ignore this column.

Each worker selects only its application key and destination (`http` or the configured exchange). Keep an HTTP worker running to drain outstanding HTTP jobs when switching to RabbitMQ. The primary key remains the application key and event ID. Enqueueing the same event for a different destination raises `SQLException`.

### Enqueue in a transaction

Pass the same JDBC connection used for the business change. Disable auto-commit, perform the business write, call `completed(connection, buildId, username)`, then commit. Roll back the transaction on failure. The SDK uses a JDBC savepoint for duplicate detection and never commits or closes your supplied connection. Workers can see a queued row only after commit.

For an independent write, call `outbox.enqueue(message)`. It opens and commits its own transaction. Enqueue returns `true` for a new row and `false` for an existing identical request. Reusing an event ID with different content raises `SQLException`. A successful enqueue confirms durable storage in your database. Relay delivery happens later.

### Inspect failures and retry

```java
var outbox = relay.outbox();
for (OutboxEntry entry : outbox.list(OutboxEntry.State.FAILED, 50)) {
  System.out.println(entry.eventId() + " " + entry.lastError());
}
var status = outbox.find("build-42-completed");
boolean queued = outbox.retry("build-42-completed");
```

Expose manual retry only to authorized operators in the calling application. After correcting a problem such as a revoked token, start the worker with the replacement credential and retry the failed event. The call returns `true` only for a successful transition from `FAILED` to `PENDING`. It preserves the original event ID, payload, lifetime attempts and most recent failure. The next claim starts a new 24-hour retry window.

| State | Meaning |
| --- | --- |
| `PENDING` | Waiting for its first attempt or a manual retry |
| `IN_FLIGHT` | A worker owns the row until `availableAt()`, the lease expiration |
| `RETRY_WAIT` | The next attempt is due at `availableAt()` |
| `PUBLISHED` | RabbitMQ confirmed routing. Relay processes the command asynchronously |
| `SENT` | Relay stored every delivery |
| `PARTIAL` | Relay delivered to some batch entries and skipped others |
| `SKIPPED` | Relay skipped every batch entry |
| `FAILED` | A permanent error occurred or the automatic retry window ended |

Use `entry.result()` for HTTP receipts and skipped indexes or a RabbitMQ confirmation. For partial batches, send corrected usernames in a new event. Only failed entries can be requeued with `retry()`. Inspect `attempts()`, `cycleAttempts()`, `lastStatus()`, `lastError()` and `lastFailureAt()` for troubleshooting. Broker failures have status zero and a code and description in `lastError()`. The latest failure remains available after recovery.

### Delivery and recovery

- The worker polls every second by default and drains up to 50 due rows per poll. Use `start(Duration)` to change the interval or schedule `processNext()` yourself. Each attempt uses the SDK's `sendOnce` so the outbox controls the retry schedule.
- Network failures and HTTP 408, 429, 500, 502, 503 and 504 retry after 10 seconds, 30 seconds, 1 minute, 5 minutes, 15 minutes, 30 minutes and then hourly. HTTP 429 waits at least one minute. A later valid `Retry-After` time takes precedence. No retry is scheduled at or beyond 24 hours from the first claim. TLS, authentication and validation errors require intervention.
- RabbitMQ connection errors, timeouts, interruptions and negative confirms use the same outbox schedule. An unroutable publish, missing exchange, access denial or TLS failure goes to `FAILED` for operator review. Once a job is `PUBLISHED`, Relay owns consumption and [dead-letter recovery](../../rabbitmq.md).
- Workers claim rows with a short database transaction. The connection is released before sending. Multiple instances can share the table. If a process dies, another worker can reclaim its row after two minutes. Use `.outbox(database, application, leaseDuration)` to set a lease longer than the transport attempt plus database write time. Keep host clocks synchronized.
- Delivery is **at least once**. A crash after Relay accepts a message can cause another attempt. The worker reuses the exact request JSON and event ID. Relay deduplicates retries while its original deliveries exist.
- The table stores message content and receipt details in plaintext. Protect the database and backups, restrict access and set a retention policy for terminal entries. Keep rows as long as local event deduplication is needed. No automatic deletion runs. The SDK never stores the client credential in this table.

## Tests

Run `mvn -f sdk/java/pom.xml test` for local tests. To include the integration test, use JDK 21+ and run both commands from the repository root.

```sh
mvn -f api/pom.xml package
mvn -f sdk/java/pom.xml -Drelay.api.jar=../../api/target/relay-api-0.1.0-SNAPSHOT.jar verify
```

The integration test launches the packaged server on a temporary loopback port with an in-memory H2 database and disposable credentials. For real broker coverage set `RELAY_TEST_RABBITMQ=yes` with the isolated RabbitMQ service from [CI](../../.github/workflows/checks.yml) on ports 4326 and 14326. Tests provision a restricted publisher, verify receipts and deduplication across transports, and exercise returns, full-queue rejections, recovery and manual retry.

To run the outbox tests against a disposable PostgreSQL database, set `RELAY_OUTBOX_TEST_URL` to its JDBC URL and `RELAY_OUTBOX_TEST_PASSWORD` for the `relay` database user. Run `mvn -f sdk/java/pom.xml -Dtest=RelayOutboxTest test`. These tests create tables and test rows.
