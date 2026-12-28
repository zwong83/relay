package app.relay.identity.application.service.impl;

import static app.relay.identity.api.EmailAddress.address;
import static app.relay.shared.domain.Keys.hash;
import static app.relay.shared.domain.Keys.randomKey;
import static app.relay.shared.domain.Rules.DAY;
import static app.relay.shared.domain.Rules.check;
import static app.relay.shared.domain.Rules.field;

import app.relay.access.application.service.AccessService;
import app.relay.identity.api.Mail;
import app.relay.identity.application.service.IdentityService;
import app.relay.identity.application.service.ProofService;
import app.relay.identity.domain.repository.IdentityRepository;
import app.relay.shared.application.Thumbnails;
import app.relay.shared.application.Upload;
import app.relay.updates.api.LiveUpdates;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class IdentityServiceImpl implements IdentityService {
  private final IdentityRepository repository;
  private final Clock clock;
  private final LiveUpdates live;

  private static final Pattern SYMBOL = Pattern.compile("[\\p{P}\\p{S}]");
  private final AccessService access;
  private final Mail mail;
  private final ProofService proofs;
  private final Pbkdf2PasswordEncoder encoder =
      Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
  private final Set<String> compromised =
      new HashSet<>(
          List.of(
              "password123456789",
              "1234567890123456",
              "12345678901234567890",
              "qwertyuiopasdfghjkl",
              "correct horse battery staple",
              "passwordpassword",
              "iloveyouiloveyou"));

  public IdentityServiceImpl(
      IdentityRepository repository,
      Clock clock,
      LiveUpdates live,
      AccessService access,
      Mail mail,
      ProofService proofs,
      @Value("${relay.password-denylist:}") String file)
      throws IOException {
    this.repository = repository;
    this.clock = clock;
    this.live = live;
    this.access = access;
    this.mail = mail;
    this.proofs = proofs;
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

  @Override
  public String password(Map<String, String> input) {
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

  @Override
  public void verify(String me, String raw) {
    String secret = repository.lockCredentials(me);
    check(raw != null && encoder.matches(raw, secret), "Check your current password.");
  }

  boolean invited(String email) {
    return email.equalsIgnoreCase(mail.reviewer())
        || Arrays.stream(mail.invites().split(",")).anyMatch(x -> email.equalsIgnoreCase(x.trim()))
        || repository.hasAdmission(email);
  }

  @Override
  public Map<String, Object> info() {
    return Map.of("support", mail.support(), "local", mail.reviewer().endsWith("@relay.test"));
  }

  @Override
  public void invite(Map<String, String> input) {
    var admin = access.admin();
    String email = address(input.get("email"));
    if (!invited(email)) repository.admit(email);
    proofs.proof("Register", email, "");
    access.log(admin, "Invite issued", "beta", false);
  }

  @Override
  public void code(Map<String, String> input) {
    String purpose = input.get("purpose"), email = address(input.get("email"));
    switch (purpose) {
      case "Register" -> {
        if (invited(email) && !repository.emailTaken(email)) proofs.proof(purpose, email, "");
      }
      case "Reset", "Restore" -> {
        if (repository.registered(email)) proofs.proof(purpose, email, "");
      }
      case "Email", "Recovery" -> {
        var me = access.me();
        verify(me, input.get("current"));
        check(!repository.emailTaken(email), "Address unavailable.");
        proofs.proof(purpose, email, me);
      }
      default -> check(false, "Unknown email action.");
    }
  }

  @Override
  public void register(Map<String, String> input) {
    String email = address(input.get("email")), handle = input.getOrDefault("handle", "");
    check(
        handle.matches("[a-zA-Z0-9_.]{3,30}"), "Use 3–30 letters, digits, underscores or periods.");
    check(
        invited(email) && "yes".equals(input.get("adult")),
        "An invitation and adult confirmation are required.");
    proofs.confirm("Register", email, "", input.get("code"));
    handle = handle.toLowerCase(Locale.ROOT);
    repository.register(
        handle,
        email,
        field(input.get("name"), 50, true),
        password(input),
        email.equalsIgnoreCase(mail.reviewer()),
        clock.millis());
    repository.consumeAdmission(email);
    access.log(handle, "Registered", "account", true);
  }

  @Override
  public Map<String, Object> login(Map<String, String> input, String agent) {
    String id = input.getOrDefault("login", "").toLowerCase(Locale.ROOT);
    var rows = repository.lockLogin(id);
    check(
        !rows.isEmpty()
            && encoder.matches(input.getOrDefault("password", ""), rows.getFirst().secret()),
        "Check your username or email and password.");
    var user = rows.getFirst();
    String handle = user.handle();
    check(user.deletion() == 0, "This account is deactivated. Use Restore account.");
    boolean limited = user.suspendedUntil() > clock.millis();
    repository.clearInvalidDevices(handle, clock.millis() - 30 * DAY, limited);
    repository.clearBrowserSession(access.token(), handle);
    var devices = listDevices(handle);
    if (devices.size() >= 5) {
      if (!input.containsKey("replace")) return Map.of("devices", devices);
      check(
          repository.replaceDevice(handle, input.get("replace")) == 1,
          "Device list changed. Sign in again.");
    }
    String token = randomKey();
    repository.createDevice(
        UUID.randomUUID().toString(),
        handle,
        hash(token),
        agent.substring(0, Math.min(agent.length(), 200)),
        clock.millis(),
        limited);
    access.log(handle, "Signed in", "browser", true);
    access.cookie(token);
    live.revoked(handle);
    return Map.of("ok", true);
  }

  List<Map<String, Object>> listDevices(String me) {
    return repository.devices(access.token(), me);
  }

  @Override
  public Object devices() {
    return listDevices(access.me());
  }

  @Override
  public void revoke(Map<String, String> input) {
    var me = access.me();
    if ("all".equals(input.get("id"))) access.revoke(me);
    else check(repository.removeDevice(input.get("id"), me) == 1, "Device no longer active.");
    access.log(me, "Device access ended", "browser", true);
    live.revoked(me);
  }

  @Override
  public void logout() {
    for (String id : repository.sessionOwners(access.token())) live.revoked(id);
    repository.logout(access.token());
    access.cookie("");
  }

  @Override
  public void reset(Map<String, String> input) {
    String email = address(input.get("email"));
    var me = repository.lockByEmail(email);
    proofs.confirm("Reset", email, "", input.get("code"));
    changePassword(me, input);
  }

  void changePassword(String me, Map<String, String> input) {
    repository.changePassword(password(input), me);
    repository.clearProofs(me);
    repository.clearRecovery(me);
    access.revoke(me);
    access.log(me, "Password replaced", "account", true);
  }

  @Override
  public void change(Map<String, String> input) {
    String me = access.me();
    verify(me, input.get("current"));
    changePassword(me, input);
  }

  @Override
  public void email(Map<String, String> input) {
    String me = access.me(), email = address(input.get("email"));
    verify(me, input.get("current"));
    proofs.confirm("Email", email, me, input.get("code"));
    repository.clearProofs(me);
    repository.clearRecovery(me);
    repository.changeEmail(email, me);
    access.log(me, "Email changed", "account", true);
  }

  @Override
  public void profile(Map<String, String> input) {
    String me = access.me();
    repository.updateProfile(
        field(input.get("name"), 50, true), field(input.get("bio"), 160, false), me);
    live.notifyUsers(me);
  }

  @Override
  public void status(Map<String, String> input) {
    String me = access.me(), raw = input.get("status");
    check(
        raw != null
            && raw.codePoints()
                .noneMatch(c -> Character.isISOControl(c) || c == 0x2028 || c == 0x2029),
        "Use a single line for your status.");
    String status = raw.strip();
    check(
        status.codePointCount(0, status.length()) <= 60,
        "Use at most 60 characters for your status.");
    if (repository.setStatus(status, me) == 0) return;
    var recipients = repository.statusRecipients(me, clock.millis() - 30 * DAY);
    live.notifyUsers(recipients.toArray(String[]::new));
  }

  @Override
  public void picture(Upload file) throws IOException {
    var me = access.me();
    repository.setAvatar(Thumbnails.thumbnail(file), me);
  }

  @Override
  public Object delete(Map<String, String> input) {
    String me = access.me();
    verify(me, input.get("current"));
    check(!repository.ownsActiveRoom(me), "Transfer or close your active groups first.");
    long expires = clock.millis() + 30 * DAY;
    repository.scheduleDeletion(expires, me);
    repository.clearProofs(me);
    repository.clearProposals(me);
    access.revoke(me);
    access.cookie("");
    access.log(me, "Deactivated", "account", false);
    return Map.of("expires", expires);
  }

  @Override
  public void restore(Map<String, String> input) {
    String email = address(input.get("email"));
    proofs.confirm("Restore", email, "", input.get("code"));
    check(repository.restore(email, clock.millis()) == 1, "No recoverable account.");
  }
}
