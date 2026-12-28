package app.relay.shared.domain;

import java.util.regex.Pattern;

public final class Rules {
  private Rules() {}

  public static final long DAY = 86_400_000L;
  public static final Pattern GRAPHEME = Pattern.compile("\\X");

  public static void check(boolean ok, String why) {
    if (!ok) throw new ConflictException(why);
  }

  public static String field(String text, int max, boolean required) {
    if (text == null) text = "";
    check(!required || !text.isBlank(), "Fill in the required fields.");
    check(
        text.length() <= 100000
            && text.indexOf(0) < 0
            && GRAPHEME.matcher(text).results().limit(max + 1).count() <= max,
        "Use at most " + max + " characters.");
    return text;
  }
}
