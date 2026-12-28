package app.relay;

import static app.relay.Mailbox.address;
import static app.relay.Store.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
@Transactional
class Identity {
  private static final Pattern SYMBOL = Pattern.compile("[\\p{P}\\p{S}]");
  final Store s;
  final Mailbox mail;
  final Pbkdf2PasswordEncoder encoder = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
  final Set<String> compromised =
      new HashSet<>(
          List.of(
              "password123456789",
              "1234567890123456",
              "12345678901234567890",
              "qwertyuiopasdfghjkl",
              "correct horse battery staple",
              "passwordpassword",
              "iloveyouiloveyou"));

  Identity(Store s, Mailbox mail, @Value("${relay.password-denylist:}") String file)
      throws IOException {
    this.s = s;
    this.mail = mail;
    try (var input =
            Objects.requireNonNull(
                getClass()
                    .getResourceAsStream(
                        "/com/nulabinc/zxcvbn/matchers/dictionaries/passwords.txt"));
        var reader =
            new java.io.BufferedReader(
                new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8))) {
      reader.lines().map(String::trim).forEach(compromised::add);
    }
    if (!file.isBlank())
      try (var lines = Files.lines(Path.of(file))) {
        lines.map(t -> t.toLowerCase(Locale.ROOT)).forEach(compromised::add);
      }
  }

  String password(Map<String, String> input) {
    String raw = Objects.requireNonNullElse(input.get("password"), "");
    int length = raw.codePointCount(0, raw.length());
    check(length >= 8 && length <= 128, "Use 8–128 characters.");
    check(
        raw.codePoints().anyMatch(c -> Character.getType(c) == Character.LOWERCASE_LETTER),
        "Include at least one lowercase letter.");
    check(
        raw.codePoints().anyMatch(c -> Character.getType(c) == Character.UPPERCASE_LETTER),
        "Include at least one uppercase letter.");
    check(raw.codePoints().anyMatch(Character::isDigit), "Include at least one number.");
    check(
        SYMBOL.matcher(raw).find(),
        "Include at least one symbol, such as !, @ or #. Spaces do not count as symbols.");
    check(raw.equals(input.get("confirm")), "Passwords do not match.");
    check(
        !compromised.contains(raw.toLowerCase(Locale.ROOT))
            && !raw.toLowerCase(Locale.ROOT)
                .matches(
                    "(password|qwerty|letmein|welcome|admin|1234567890)[0-9!@#$%]*|(.{1,5})\\1+"),
        "Choose a less common password.");
    return encoder.encode(raw);
  }

  void verify(String me, String raw) {
    var account =
        s.one("select secret from accounts where handle=? and not deleted for update", me);
    check(
        raw != null && encoder.matches(raw, (String) account.get("secret")),
        "Check your current password.");
  }

  boolean invited(String email) {
    return email.equalsIgnoreCase(mail.reviewer)
        || Arrays.stream(mail.invites.split(",")).anyMatch(x -> email.equalsIgnoreCase(x.trim()))
        || s.exists("admissions where email=?", email);
  }

  @GetMapping("/auth/info")
  Map<String, Object> info() {
    return Map.of("support", mail.support, "local", mail.reviewer.endsWith("@relay.test"));
  }

  @PostMapping("/account/invite")
  void invite(@RequestBody Map<String, String> input) {
    var admin = s.admin();
    String email = address(input.get("email"));
    if (!invited(email)) s.update("insert into admissions values (?)", email);
    mail.proof("Register", email, "");
    s.log(admin, "Invite issued", "beta", false);
  }

  @PostMapping("/auth/code")
  void code(@RequestBody Map<String, String> input) {
    String purpose = input.get("purpose"), email = address(input.get("email"));
    switch (purpose) {
      case "Register" -> {
        if (invited(email) && !s.exists("accounts where email=?", email))
          mail.proof(purpose, email, "");
      }
      case "Reset", "Restore" -> {
        if (s.exists("accounts where email=? and not deleted", email))
          mail.proof(purpose, email, "");
      }
      case "Email", "Recovery" -> {
        var me = s.me();
        verify(me, input.get("current"));
        check(!s.exists("accounts where email=?", email), "Address unavailable.");
        mail.proof(purpose, email, me);
      }
      default -> check(false, "Unknown email action.");
    }
  }

  @PostMapping("/auth/register")
  void register(@RequestBody Map<String, String> input) {
    String email = address(input.get("email")), handle = input.getOrDefault("handle", "");
    check(
        handle.matches("[a-zA-Z0-9_.]{3,30}"), "Use 3–30 letters, digits, underscores or periods.");
    check(
        invited(email) && "yes".equals(input.get("adult")),
        "An invitation and adult confirmation are required.");
    mail.confirm("Register", email, "", input.get("code"));
    handle = handle.toLowerCase(Locale.ROOT);
    s.update(
        "insert into accounts(handle,email,display_name,secret,reviewer,created) values"
            + " (?,?,?,?,?,?)",
        handle,
        email,
        field(input.get("name"), 50, true),
        password(input),
        email.equalsIgnoreCase(mail.reviewer),
        s.now());
    s.update("delete from admissions where email=?", email);
    s.log(handle, "Registered", "account", true);
  }

  @PostMapping("/auth/login")
  Map<String, Object> login(
      @RequestBody Map<String, String> input,
      @RequestHeader(value = "User-Agent", defaultValue = "Browser") String agent) {
    String id = input.getOrDefault("login", "").toLowerCase(Locale.ROOT);
    var rows =
        s.rows(
            "select * from accounts where (handle=? or email=?) and not deleted for update",
            id,
            id);
    check(
        !rows.isEmpty()
            && encoder.matches(
                input.getOrDefault("password", ""), (String) rows.getFirst().get("secret")),
        "Check your username or email and password.");
    var user = rows.getFirst();
    String handle = (String) user.get("handle");
    check((long) user.get("deletion") == 0, "This account is deactivated. Use Restore account.");
    boolean limited = (long) user.get("suspended_until") > s.now();
    s.update(
        "delete from devices where handle=? and (last_used<=? or limited<>?)",
        handle,
        s.now() - 30 * DAY,
        limited);
    s.update("delete from devices where token=? and handle=?", s.token(), handle);
    var devices = listDevices(handle);
    if (devices.size() >= 5) {
      if (!input.containsKey("replace")) return Map.of("devices", devices);
      check(
          s.update("delete from devices where handle=? and id=?", handle, input.get("replace"))
              == 1,
          "Device list changed. Sign in again.");
    }
    String token = randomKey();
    s.update(
        "insert into devices values(?,?,?,?,?,?)",
        UUID.randomUUID().toString(),
        handle,
        hash(token),
        agent.substring(0, Math.min(agent.length(), 200)),
        s.now(),
        limited);
    s.log(handle, "Signed in", "browser", true);
    s.cookie(token);
    s.events.publishEvent(new LiveUpdates.Revoked(handle));
    return Map.of("ok", true);
  }

  List<Map<String, Object>> listDevices(String me) {
    return s.rows(
        "select id,label,last_used,(token=?) as present from devices where handle=? order by"
            + " last_used desc",
        s.token(),
        me);
  }

  @GetMapping("/account/devices")
  Object devices() {
    return listDevices(s.me());
  }

  @PostMapping("/account/revoke")
  void revoke(@RequestBody Map<String, String> input) {
    var me = s.me();
    if ("all".equals(input.get("id"))) s.revoke(me);
    else
      check(
          s.update("delete from devices where id=? and handle=?", input.get("id"), me) == 1,
          "Device no longer active.");
    s.log(me, "Device access ended", "browser", true);
    s.events.publishEvent(new LiveUpdates.Revoked(me));
  }

  @PostMapping("/auth/logout")
  void logout() {
    for (String id : s.strings("select handle from devices where token=?", s.token()))
      s.events.publishEvent(new LiveUpdates.Revoked(id));
    s.update("delete from devices where token=?", s.token());
    s.cookie("");
  }

  @PostMapping("/auth/reset")
  void reset(@RequestBody Map<String, String> input) {
    String email = address(input.get("email"));
    var me =
        (String) s.one("select handle from accounts where email=? for update", email).get("handle");
    mail.confirm("Reset", email, "", input.get("code"));
    changePassword(me, input);
  }

  void changePassword(String me, Map<String, String> input) {
    s.update("update accounts set secret=? where handle=?", password(input), me);
    s.update(
        "delete from proofs where holder=? or email=(select email from accounts where handle=?)",
        me,
        me);
    s.update("update tickets set proposed_email=null where reporter=? and kind='Recovery'", me);
    s.revoke(me);
    s.log(me, "Password replaced", "account", true);
  }

  @PostMapping("/account/password")
  void change(@RequestBody Map<String, String> input) {
    String me = s.me();
    verify(me, input.get("current"));
    changePassword(me, input);
  }

  @PostMapping("/account/email")
  void email(@RequestBody Map<String, String> input) {
    String me = s.me(), email = address(input.get("email"));
    verify(me, input.get("current"));
    mail.confirm("Email", email, me, input.get("code"));
    s.update(
        "delete from proofs where holder=? or email=(select email from accounts where handle=?)",
        me,
        me);
    s.update("update tickets set proposed_email=null where reporter=? and kind='Recovery'", me);
    s.update("update accounts set email=? where handle=?", email, me);
    s.log(me, "Email changed", "account", true);
  }

  @PostMapping("/account/profile")
  void profile(@RequestBody Map<String, String> input) {
    String me = s.me();
    s.update(
        "update accounts set display_name=?,bio=? where handle=?",
        field(input.get("name"), 50, true),
        field(input.get("bio"), 160, false),
        me);
    s.notifyUsers(me);
  }

  @PostMapping("/account/status")
  void status(@RequestBody Map<String, String> input) {
    String me = s.me(), raw = input.get("status");
    check(
        raw != null
            && raw.codePoints()
                .noneMatch(c -> Character.isISOControl(c) || c == 0x2028 || c == 0x2029),
        "Use a single line for your status.");
    String status = raw.strip();
    check(
        status.codePointCount(0, status.length()) <= 60,
        "Use at most 60 characters for your status.");
    if (s.update("update accounts set status=? where handle=? and status<>?", status, me, status)
        == 0) return;
    var recipients =
        s.strings(
            """
            select handle from accounts where handle=?
            union
            select case when a=? then b else a end from links
            where state='connected' and (a=? or b=?)
            union
            select p.member_id from participants mine join participants p on p.room=mine.room
            join rooms r on r.id=mine.room
            where mine.member_id=? and mine.ended is null and p.ended is null
              and (r.closed=0 or r.closed>?)
            """,
            me,
            me,
            me,
            me,
            me,
            s.now() - 30 * DAY);
    s.notifyUsers(recipients.toArray(String[]::new));
  }

  @PostMapping("/account/picture")
  void picture(@RequestParam MultipartFile file) throws IOException {
    var me = s.me();
    s.update("update accounts set avatar=? where handle=?", thumbnail(file), me);
  }

  static String thumbnail(MultipartFile file) throws IOException {
    check(file.getSize() <= 1024 * 1024, "Choose an image smaller than 1 MB.");
    try (var stream = ImageIO.createImageInputStream(file.getInputStream())) {
      var formats = ImageIO.getImageReaders(stream);
      check(formats.hasNext(), "Choose a PNG or JPEG image.");
      var reader = formats.next();
      try {
        reader.setInput(stream);
        check(
            Set.of("JPEG", "PNG").contains(reader.getFormatName().toUpperCase(Locale.ROOT))
                && reader.getWidth(0) <= 4096
                && reader.getHeight(0) <= 4096,
            "Choose a smaller PNG or JPEG.");
        var image = reader.read(0);
        var thumb = new BufferedImage(96, 96, BufferedImage.TYPE_INT_RGB);
        var g = thumb.createGraphics();
        int side = Math.min(image.getWidth(), image.getHeight());
        int x = (image.getWidth() - side) / 2, y = (image.getHeight() - side) / 2;
        g.drawImage(image, 0, 0, 96, 96, x, y, x + side, y + side, null);
        g.dispose();
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(thumb, "jpg", bytes);
        return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
      } finally {
        reader.dispose();
      }
    }
  }

  @PostMapping("/account/delete")
  Object delete(@RequestBody Map<String, String> input) {
    String me = s.me();
    verify(me, input.get("current"));
    check(
        !s.exists("rooms where owner_id=? and closed=0", me),
        "Transfer or close your active groups first.");
    long expires = s.now() + 30 * DAY;
    s.update("update accounts set deletion=? where handle=?", expires, me);
    s.update(
        "delete from proofs where holder=? or email=(select email from accounts where handle=?)",
        me,
        me);
    s.update("update tickets set proposed_email=null where reporter=?", me);
    s.revoke(me);
    s.cookie("");
    s.log(me, "Deactivated", "account", false);
    return Map.of("expires", expires);
  }

  @PostMapping("/auth/restore")
  void restore(@RequestBody Map<String, String> input) {
    String email = address(input.get("email"));
    mail.confirm("Restore", email, "", input.get("code"));
    check(
        s.update(
                "update accounts set deletion=0 where email=? and deletion>? and not deleted",
                email,
                s.now())
            == 1,
        "No recoverable account.");
  }
}
