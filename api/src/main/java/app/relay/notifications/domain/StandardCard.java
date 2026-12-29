package app.relay.notifications.domain;

import static app.relay.notifications.domain.Layout.string;
import static app.relay.shared.domain.Rules.check;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Set;

/** A fixed, plain-text card. Only display fields are kept in the encrypted snapshot. */
public final class StandardCard {
  private StandardCard() {}

  private static final Set<String> CARD_FIELDS =
      Set.of("title", "description", "fields", "status", "progress", "image", "footer");

  public static boolean requested(JsonNode input) {
    boolean custom = input.has("templateId") || input.has("components") || input.has("rows");
    check(
        !custom || CARD_FIELDS.stream().noneMatch(input::has),
        "Choose a standard card or custom content.");
    return !custom;
  }

  public static ObjectNode render(JsonNode input) {
    check(!input.has("data") && !input.has("rowGap"), "Send standard card content directly.");
    check(
        input.path("title").isTextual() && !input.path("title").asText().isBlank(),
        "A notification title is required.");
    var card =
        JsonNodeFactory.instance
            .objectNode()
            .put("kind", "standard")
            .put("title", string(input, "title", 160, true));
    if (input.has("description"))
      card.put("description", string(input, "description", 2000, false));
    if (input.has("fields")) {
      var fields = input.path("fields");
      check(fields.isArray() && fields.size() <= 12, "Use up to 12 fields.");
      var items = card.putArray("fields");
      for (var item : fields) {
        items
            .addObject()
            .put("label", string(item, "label", 80, true))
            .put("value", string(item, "value", 300, true));
      }
    }
    if (input.has("status")) {
      var status = input.path("status");
      check(status.isObject(), "Status must contain text and an optional variant.");
      String variant = status.has("variant") ? string(status, "variant", 10, true) : "info";
      check(
          Set.of("info", "warning", "success", "danger").contains(variant),
          "Invalid status variant.");
      card.putObject("status")
          .put("text", string(status, "text", 80, true))
          .put("variant", variant);
    }
    if (input.has("progress")) {
      var n = input.path("progress");
      check(
          n.isIntegralNumber() && n.canConvertToInt() && n.asInt() >= 0 && n.asInt() <= 100,
          "Progress must be an integer from 0 to 100.");
      card.put("progress", n.asInt());
    }
    if (input.has("image")) {
      var image = input.path("image");
      var src =
          image.isTextual()
              ? string(input, "image", 64000, true)
              : string(image, "src", 64000, true);
      card.putObject("image")
          .put("src", Layout.image(src))
          .put("alt", string(image, "alt", 160, false));
    }
    if (input.has("footer")) card.put("footer", string(input, "footer", 300, false));
    check(card.toString().length() <= 96000, "Reduce the notification size.");
    return card;
  }

  public static String preview(JsonNode card) {
    String title = card.path("title").asText();
    var first = card.path("fields").path(0).path("value");
    return first.isTextual() ? title + " · " + first.asText() : title;
  }
}
