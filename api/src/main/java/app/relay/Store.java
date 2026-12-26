package app.relay;

import jakarta.servlet.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.*;
import org.springframework.web.server.ResponseStatusException;

@Component
class Store {
  static final long DAY = 86_400_000L;
  static final Pattern GRAPHEME = Pattern.compile("\\X");
  static final SecureRandom RANDOM = new SecureRandom();
  final JdbcTemplate db;
  final Clock clock;
  final ApplicationEventPublisher events;

  @Value("${relay.secure}")
  boolean secure;

  final org.springframework.security.crypto.encrypt.TextEncryptor content;

  Store(
      JdbcTemplate db,
      Clock clock,
      ApplicationEventPublisher events,
      @Value("${RELAY_CONTENT_KEY}") String key) {
    if (key.length() < 32)
      throw new IllegalArgumentException("A persistent content key is required.");
    this.content =
        org.springframework.security.crypto.encrypt.Encryptors.delux(
            key, "b579fcf730a141c5955ef0790264c511");
    this.db = db;
    this.clock = clock;
    this.events = events;
  }

  static void check(boolean ok, String why) {
    if (!ok) throw new ResponseStatusException(HttpStatus.CONFLICT, why);
  }

  static String field(String text, int max, boolean required) {
    if (text == null) text = "";
    check(!required || !text.isBlank(), "Fill in the required fields.");
    check(
        text.length() <= 100000
            && text.indexOf(0) < 0
            && GRAPHEME.matcher(text).results().limit(max + 1).count() <= max,
        "Use at most " + max + " characters.");
    return text;
  }

  static String randomKey() {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return HexFormat.of().formatHex(bytes);
  }

  static String hash(String text) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }

  long now() {
    return clock.millis();
  }

  int update(String sql, Object... args) {
    return db.update(sql, args);
  }

  List<Map<String, Object>> rows(String sql, Object... args) {
    return db.queryForList(sql, args);
  }

  List<String> strings(String sql, Object... args) {
    return db.queryForList(sql, String.class, args);
  }

  Map<String, Object> one(String sql, Object... args) {
    var rows = rows(sql, args);
    check(rows.size() == 1, "This item is unavailable or has changed.");
    return rows.getFirst();
  }

  boolean exists(String clause, Object... args) {
    return Boolean.TRUE.equals(
        db.queryForObject("select exists(select 1 from " + clause + ")", Boolean.class, args));
  }

  void notifyUsers(String... ids) {
    events.publishEvent(new LiveUpdates.Changed(ids));
  }

  void log(String actor, String action, String subject, boolean auth) {
    update("insert into trail values (?,?,?,?,?)", now(), actor, action, subject, auth);
  }

  String token() {
    var attrs = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
    var cookies = attrs.getRequest().getCookies();
    if (cookies != null)
      for (Cookie c : cookies) if (c.getName().equals("relay_session")) return hash(c.getValue());
    return "";
  }

  void cookie(String value) {
    var attrs = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
    var c =
        ResponseCookie.from("relay_session", value)
            .httpOnly(true)
            .sameSite("Strict")
            .secure(secure)
            .path("/api")
            .maxAge(value.isEmpty() ? 0 : 30 * 86400)
            .build();
    Objects.requireNonNull(attrs.getResponse()).addHeader("Set-Cookie", c.toString());
  }

  String session(boolean restricted) {
    var rows =
        rows(
            """
            select a.handle,a.suspended_until,d.limited,d.last_used from devices d
            join accounts a on a.handle=d.handle
            where token=? and a.deletion=0 and not a.deleted and d.last_used>?
            """,
            token(),
            now() - 30 * DAY);
    if (!rows.isEmpty()) {
      var r = rows.getFirst();
      boolean blocked = (long) r.get("suspended_until") > now();
      if (blocked == (boolean) r.get("limited") && (!blocked || restricted)) {
        if (now() - (long) r.get("last_used") > 60000)
          update("update devices set last_used=? where token=?", now(), token());
        return (String) r.get("handle");
      }
    }
    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in again.");
  }

  String me() {
    return session(false);
  }

  void lockPeople(String... people) {
    Arrays.stream(people)
        .distinct()
        .sorted()
        .forEach(id -> one("select handle from accounts where handle=? for update", id));
    for (String id : people) active(id);
    me();
  }

  String admin() {
    var me = me();
    check(exists("accounts where handle=? and reviewer", me), "Reviewer access required.");
    return me;
  }

  void revoke(String handle) {
    update("delete from devices where handle=?", handle);
    events.publishEvent(new LiveUpdates.Revoked(handle));
  }

  void active(String handle) {
    check(
        exists(
            "accounts where handle=? and deletion=0 and not deleted and suspended_until<=?",
            handle,
            now()),
        "This participant is unavailable.");
  }

  boolean blocked(String a, String b) {
    return exists("blocks where (holder=? and peer=?) or (holder=? and peer=?)", a, b, b, a);
  }

  boolean connected(String a, String b) {
    return exists(
        "links where state='connected' and a=? and b=?", Contacts.first(a, b), Contacts.last(a, b));
  }
}
