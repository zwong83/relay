package app.relay.sdk.outbox;

import app.relay.sdk.*;
import app.relay.sdk.outbox.OutboxEntry.State;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.SSLException;
import javax.sql.DataSource;

/**
 * Durable delivery for one Relay application. Share the data source with your business
 * transactions. Call start() once at application startup, or schedule processNext() yourself.
 */
public final class RelayOutbox implements AutoCloseable {
  private static final long[] DELAYS_SECONDS = {10, 30, 60, 300, 900, 1800, 3600};
  private static final System.Logger LOG = System.getLogger(RelayOutbox.class.getName());
  private final JdbcStore store;
  private final Notifications notifications;
  private final Clock clock;
  private final long leaseMillis;
  private ScheduledExecutorService worker;

  public RelayOutbox(DataSource database, String application, RelayClient client) {
    this(database, application, client, Duration.ofMinutes(2));
  }

  /** Use a lease longer than the client's request timeout and the expected database write time. */
  public RelayOutbox(DataSource database, String application, RelayClient client, Duration lease) {
    this(database, application, client, lease, Clock.systemUTC());
  }

  RelayOutbox(
      DataSource database, String application, RelayClient client, Duration lease, Clock clock) {
    notifications = client.notifications();
    store = new JdbcStore(database, application, notifications.destination());
    this.clock = clock;
    leaseMillis = lease.toMillis();
    if (leaseMillis < 1 || leaseMillis > Duration.ofHours(24).toMillis())
      throw new IllegalArgumentException("Use a lease between 1 ms and 24 hours.");
  }

  /** Creates the outbox table and indexes. Omit this call if migrations manage the schema. */
  public void initializeSchema() throws SQLException {
    store.initialize();
  }

  /** Insert in a dedicated transaction. Returns false for an identical existing event. */
  public boolean enqueue(Notification message) throws SQLException {
    return store.enqueue(message, clock.millis());
  }

  /** Join the caller's open transaction without committing or closing its connection. */
  public boolean enqueue(Connection transaction, Notification message) throws SQLException {
    return store.enqueue(transaction, message, clock.millis());
  }

  public Optional<OutboxEntry> find(String eventId) throws SQLException {
    return store.find(eventId);
  }

  public List<OutboxEntry> list(State state, int limit) throws SQLException {
    return store.list(state, limit);
  }

  /** Requeue a failed event with the original body and a fresh retry window. */
  public boolean retry(String eventId) throws SQLException {
    return store.retry(eventId, clock.millis());
  }

  /** Claim and process at most one due entry, returning false when there was no work. */
  public boolean processNext() throws SQLException {
    long now = clock.millis();
    var job = store.claim(now, leaseMillis);
    if (job == null) return false;
    if (now >= job.deadline()) {
      store.fail(job, now, null, null, "Retry window expired");
      return true;
    }
    Notification message;
    try {
      message = Notification.fromJson(job.payload());
      if (!message.eventId().equals(job.event())) throw new IllegalArgumentException();
    } catch (IllegalArgumentException e) {
      store.fail(job, now, null, null, "Invalid stored notification");
      return true;
    }
    NotificationResult result;
    try {
      result = notifications.sendOnce(message);
    } catch (RelayException error) {
      recordFailure(job, error);
      return true;
    }
    store.complete(job, result, clock.millis());
    return true;
  }

  private void recordFailure(JdbcStore.Job job, RelayException error) throws SQLException {
    long now = clock.millis();
    int status = error.statusCode();
    boolean tls = error.getCause() instanceof SSLException;
    boolean transientFailure =
        switch (status) {
          case 0 -> !tls;
          case 408, 429, 500, 502, 503, 504 -> true;
          default -> false;
        };
    String reason =
        switch (status) {
          case 0 -> tls ? "TLS failure" : "Transport failure";
          case 200 -> "Invalid Relay response";
          case 401 -> "Invalid or revoked token";
          case 409 -> "Validation, recipient or event conflict";
          default -> "HTTP " + status;
        };
    var broker = error.brokerFailure().orElse(null);
    if (broker != null) {
      transientFailure = broker.retryable();
      reason = broker.code() + " " + broker.message();
    }
    Long next = null;
    if (transientFailure) {
      long delay = DELAYS_SECONDS[Math.min(job.cycleAttempts() - 1, DELAYS_SECONDS.length - 1)];
      if (status == 429) delay = Math.max(delay, 60);
      Instant scheduled = Instant.ofEpochMilli(now).plusSeconds(delay);
      var requested = error.retryAfter().orElse(scheduled);
      if (requested.isAfter(scheduled)) scheduled = requested;
      if (scheduled.isBefore(Instant.ofEpochMilli(job.deadline()))) next = scheduled.toEpochMilli();
      else reason += " (retry window exhausted)";
    }
    store.fail(job, now, next, status, reason);
    if (next == null)
      LOG.log(System.Logger.Level.WARNING, "Relay outbox delivery failed: {0}", reason);
  }

  public void start() {
    start(Duration.ofSeconds(1));
  }

  /** Drain up to 50 entries per poll. Failures remain visible through find and list. */
  public synchronized void start(Duration interval) {
    if (interval.toMillis() < 1)
      throw new IllegalArgumentException("Polling interval must be at least 1 ms.");
    if (worker != null) throw new IllegalStateException("Outbox worker already started.");
    worker =
        Executors.newSingleThreadScheduledExecutor(
            r -> {
              var t = new Thread(r, "relay-outbox");
              t.setDaemon(true);
              return t;
            });
    worker.scheduleWithFixedDelay(this::poll, 0, interval.toMillis(), TimeUnit.MILLISECONDS);
  }

  private void poll() {
    try {
      for (int i = 0; i < 50 && !Thread.currentThread().isInterrupted(); i++) {
        if (!processNext()) break;
      }
    } catch (SQLException | RuntimeException e) {
      // A failed database write leaves a reclaimable lease. Do not expose SQL or request content.
      LOG.log(
          System.Logger.Level.ERROR,
          "Relay outbox polling failed ({0}). Will poll again.",
          e.getClass().getSimpleName());
    }
  }

  /** Stop the built-in worker. The caller owns the data source. */
  @Override
  public synchronized void close() {
    if (worker == null) return;
    worker.shutdownNow();
    try {
      worker.awaitTermination(5, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    worker = null;
  }
}
