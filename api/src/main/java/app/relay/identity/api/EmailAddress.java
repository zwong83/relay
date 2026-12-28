package app.relay.identity.api;

import static app.relay.shared.domain.Rules.check;

import java.util.Locale;

public final class EmailAddress {
  private EmailAddress() {}

  public static String address(String raw) {
    check(
        raw != null
            && raw.length() <= 254
            && raw.matches("[^\\s@,;<>]+@[^\\s@,;<>]+\\.[^\\s@,;<>]+"),
        "Enter a valid email.");
    return raw.toLowerCase(Locale.ROOT);
  }
}
