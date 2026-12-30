package app.relay.sdk.outbox;

import app.relay.sdk.Notification;
import app.relay.sdk.NotificationResult;
import app.relay.sdk.outbox.OutboxEntry.State;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;

final class JdbcStore {
  private static final ObjectMapper JSON = new ObjectMapper();
  private final DataSource database;
  private final String application;
  private final String destination;

  JdbcStore(DataSource database, String application, String destination) {
    this.database = Objects.requireNonNull(database);
    if (application == null || application.isBlank() || application.length() > 128)
      throw new IllegalArgumentException("Use a stable application name of 1 to 128 characters.");
    this.application = application;
    this.destination = destination;
  }

  @FunctionalInterface
  private interface Work<T> {
    T run(Connection connection) throws SQLException;
  }

  private <T> T transaction(Work<T> work) throws SQLException {
    try (var connection = database.getConnection()) {
      connection.setAutoCommit(false);
      try {
        T result = work.run(connection);
        connection.commit();
        return result;
      } catch (SQLException | RuntimeException e) {
        try {
          connection.rollback();
        } catch (SQLException rollback) {
          e.addSuppressed(rollback);
        }
        throw e;
      }
    }
  }

  void initialize() throws SQLException {
    String schema;
    try (var input = JdbcStore.class.getResourceAsStream("schema.sql")) {
      if (input == null) throw new SQLException("Missing outbox schema.");
      schema = new String(input.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new SQLException("Cannot read outbox schema.", e);
    }
    transaction(
        c -> {
          try (var statement = c.createStatement()) {
            for (String sql : schema.split(";")) if (!sql.isBlank()) statement.execute(sql);
          }
          return null;
        });
  }

  boolean enqueue(Notification message, long now) throws SQLException {
    return transaction(c -> enqueue(c, message, now));
  }

  boolean enqueue(Connection c, Notification message, long now) throws SQLException {
    if (c.getAutoCommit())
      throw new IllegalArgumentException("An explicit transaction is required.");
    if (message.eventId().length() > 128)
      throw new IllegalArgumentException("Event ID exceeds 128 characters.");
    // On PostgreSQL a duplicate insert aborts the transaction until rolled back to a savepoint.
    var point = c.setSavepoint();
    try (var insert =
        c.prepareStatement(
            """
            insert into relay_notification_outbox
              (application_id,event_id,payload,state,created_at,updated_at,available_at,destination)
            values(?,?,?,'PENDING',?,?,?,?)
            """)) {
      insert.setString(1, application);
      insert.setString(2, message.eventId());
      insert.setString(3, message.toJson());
      insert.setLong(4, now);
      insert.setLong(5, now);
      insert.setLong(6, now);
      insert.setString(7, destination);
      insert.executeUpdate();
      c.releaseSavepoint(point);
      return true;
    } catch (SQLException e) {
      if (!"23505".equals(e.getSQLState())) throw e;
      c.rollback(point);
      c.releaseSavepoint(point);
      try (var check =
          c.prepareStatement(
              "select payload from relay_notification_outbox where application_id=? and"
                  + " event_id=? and destination=?")) {
        check.setString(1, application);
        check.setString(2, message.eventId());
        check.setString(3, destination);
        try (var row = check.executeQuery()) {
          if (row.next() && message.toJson().equals(row.getString(1))) return false;
          throw e;
        }
      }
    }
  }

  record Job(String event, String payload, String lease, int cycleAttempts, long deadline) {}

  private static final String NEXT_JOB =
      """
select event_id,payload,cycle_attempts,retry_until from relay_notification_outbox
where application_id=? and destination=? and available_at<=? and state in ('PENDING','RETRY_WAIT','IN_FLIGHT')
order by available_at,event_id limit 1 for update skip locked
""";

  private static final String CLAIM =
      """
      update relay_notification_outbox set state='IN_FLIGHT',lease_id=?,available_at=?,
      updated_at=?,attempts=attempts+?,cycle_attempts=?,retry_until=?
      where application_id=? and event_id=?
      """;

  private static final String COMPLETE =
      """
      update relay_notification_outbox set state=?,result_json=?,updated_at=?,
      available_at=null,lease_id=null where application_id=? and event_id=? and lease_id=?
      """;

  private static final String FAIL =
      """
      update relay_notification_outbox set state=?,available_at=?,updated_at=?,lease_id=null,
      last_failure_at=?,last_status=?,last_error=?
      where application_id=? and event_id=? and lease_id=?
      """;

  Job claim(long now, long leaseMillis) throws SQLException {
    return transaction(
        c -> {
          try (var query = c.prepareStatement(NEXT_JOB)) {
            query.setString(1, application);
            query.setString(2, destination);
            query.setLong(3, now);
            try (var row = query.executeQuery()) {
              if (!row.next()) return null;
              String event = row.getString("event_id");
              long deadline = row.getLong("retry_until");
              if (row.wasNull()) deadline = now + Duration.ofHours(24).toMillis();
              String lease = UUID.randomUUID().toString();
              int attempts = row.getInt("cycle_attempts") + (now < deadline ? 1 : 0);
              try (var mark = c.prepareStatement(CLAIM)) {
                mark.setString(1, lease);
                mark.setLong(2, now + leaseMillis);
                mark.setLong(3, now);
                mark.setInt(4, now < deadline ? 1 : 0);
                mark.setInt(5, attempts);
                mark.setLong(6, deadline);
                mark.setString(7, application);
                mark.setString(8, event);
                mark.executeUpdate();
              }
              return new Job(event, row.getString("payload"), lease, attempts, deadline);
            }
          }
        });
  }

  void complete(Job job, NotificationResult result, long now) throws SQLException {
    State state;
    if (result.brokerConfirmed()) state = State.PUBLISHED;
    else if (result.skipped().isEmpty()) state = State.SENT;
    else state = result.delivered().isEmpty() ? State.SKIPPED : State.PARTIAL;
    transaction(
        c -> {
          try (var update = c.prepareStatement(COMPLETE)) {
            update.setString(1, state.name());
            update.setString(2, JSON.writeValueAsString(result));
            update.setLong(3, now);
            finish(update, 4, job);
          } catch (JsonProcessingException e) {
            throw new SQLException("Cannot encode notification outcome.", e);
          }
          return null;
        });
  }

  void fail(Job job, long now, Long retryAt, Integer status, String reason) throws SQLException {
    transaction(
        c -> {
          try (var update = c.prepareStatement(FAIL)) {
            update.setString(1, retryAt == null ? "FAILED" : "RETRY_WAIT");
            update.setObject(2, retryAt, Types.BIGINT);
            update.setLong(3, now);
            update.setLong(4, now);
            update.setObject(5, status, Types.INTEGER);
            update.setString(6, reason);
            finish(update, 7, job);
          }
          return null;
        });
  }

  // A slow worker cannot overwrite a later attempt after its lease has been reclaimed.
  private void finish(PreparedStatement update, int offset, Job job) throws SQLException {
    update.setString(offset, application);
    update.setString(offset + 1, job.event());
    update.setString(offset + 2, job.lease());
    update.executeUpdate();
  }

  boolean retry(String event, long now) throws SQLException {
    return transaction(
        c -> {
          try (var update =
              c.prepareStatement(
                  """
                  update relay_notification_outbox set state='PENDING',cycle_attempts=0,
                  retry_until=null,available_at=?,updated_at=?
                  where application_id=? and event_id=? and destination=? and state='FAILED'
                  """)) {
            update.setLong(1, now);
            update.setLong(2, now);
            update.setString(3, application);
            update.setString(4, event);
            update.setString(5, destination);
            return update.executeUpdate() == 1;
          }
        });
  }

  private static final String ENTRIES =
      """
      select event_id,state,attempts,cycle_attempts,created_at,updated_at,available_at,retry_until,
             last_failure_at,last_status,last_error,result_json
      from relay_notification_outbox where application_id=? and destination=?
      """;

  Optional<OutboxEntry> find(String event) throws SQLException {
    try (var c = database.getConnection();
        var query = c.prepareStatement(ENTRIES + " and event_id=?")) {
      query.setString(1, application);
      query.setString(2, destination);
      query.setString(3, event);
      try (var rows = query.executeQuery()) {
        return rows.next() ? Optional.of(entry(rows)) : Optional.empty();
      }
    }
  }

  List<OutboxEntry> list(State state, int limit) throws SQLException {
    if (limit <= 0 || limit > 1000) throw new IllegalArgumentException("Choose 1 to 1000 entries.");
    try (var c = database.getConnection();
        var query =
            c.prepareStatement(
                ENTRIES + " and state=? order by updated_at desc,event_id limit ?")) {
      query.setString(1, application);
      query.setString(2, destination);
      query.setString(3, state.name());
      query.setInt(4, limit);
      try (var rows = query.executeQuery()) {
        var result = new ArrayList<OutboxEntry>();
        while (rows.next()) result.add(entry(rows));
        return List.copyOf(result);
      }
    }
  }

  private static Instant time(ResultSet row, String column) throws SQLException {
    long value = row.getLong(column);
    return row.wasNull() ? null : Instant.ofEpochMilli(value);
  }

  private static OutboxEntry entry(ResultSet row) throws SQLException {
    try {
      String result = row.getString("result_json");
      return new OutboxEntry(
          row.getString("event_id"),
          State.valueOf(row.getString("state")),
          row.getInt("attempts"),
          row.getInt("cycle_attempts"),
          time(row, "created_at"),
          time(row, "updated_at"),
          time(row, "available_at"),
          time(row, "retry_until"),
          time(row, "last_failure_at"),
          row.getObject("last_status", Integer.class),
          row.getString("last_error"),
          result == null ? null : JSON.readValue(result, NotificationResult.class));
    } catch (JsonProcessingException e) {
      throw new SQLException("Cannot decode notification outcome.", e);
    }
  }
}
