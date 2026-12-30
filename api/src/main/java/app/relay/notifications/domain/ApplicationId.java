package app.relay.notifications.domain;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

public final class ApplicationId {
  private ApplicationId() {}

  private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
  private static final Pattern UUID_FORMAT =
      Pattern.compile("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}");

  public static boolean valid(String id) {
    return id != null
        && id.length() <= 36
        && SLUG.matcher(id).matches()
        && !UUID_FORMAT.matcher(id).matches()
        && id.matches(".*[a-z].*");
  }

  public static String generate(String name, long number) {
    String digits = Long.toString(number, 36);
    String suffix = "-" + "0".repeat(Math.max(0, 6 - digits.length())) + digits;
    String base =
        Normalizer.normalize(name, Normalizer.Form.NFKD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-|-$", "");
    if (!base.matches(".*[a-z].*")) base = base.isEmpty() ? "app" : "app-" + base;
    // Preserve every sequence digit within the existing 36-character database columns.
    String prefix =
        base.substring(0, Math.min(base.length(), 36 - suffix.length())).replaceFirst("-$", "");
    return valid(prefix + suffix) ? prefix + suffix : "app" + suffix;
  }
}
