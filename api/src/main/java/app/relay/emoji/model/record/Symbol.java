package app.relay.emoji.model.record;

import static app.relay.shared.domain.Rules.GRAPHEME;
import static app.relay.shared.domain.Rules.check;

import java.util.Locale;

public record Symbol(String emoji, String color) {
  public Symbol badge() {
    check(color != null && color.matches("#[0-9a-fA-F]{6}"), "Choose a badge color.");
    String text = emoji == null ? "" : emoji.strip();
    check(
        text.codePointCount(0, text.length()) <= 16
            && text.matches("[\\p{L}\\p{N}](?:[\\p{L}\\p{N}\\p{Mn}\\p{Mc}]| [\\p{L}\\p{N}])*"),
        "Use words or numbers up to 16 characters, separated by single spaces.");
    return new Symbol(text, color.toLowerCase(Locale.ROOT));
  }

  public Symbol validated() {
    if (color != null) return badge();
    check(isEmoji(emoji), "Choose a single emoji.");
    return this;
  }

  private static boolean isEmoji(String value) {
    if (value == null || value.length() > 64 || !GRAPHEME.matcher(value).matches()) return false;
    if (value.matches("[0-9#*]\uFE0F?\u20E3")) return true;
    int first = value.codePointAt(0);
    if (first >= 0x1F1E6 && first <= 0x1F1FF) return value.matches("[\\x{1F1E6}-\\x{1F1FF}]{2}");
    return Character.isEmoji(first)
        && Character.isExtendedPictographic(first)
        && value.codePoints().allMatch(c -> Character.isEmoji(c) || Character.isEmojiComponent(c));
  }
}
