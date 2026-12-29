package app.relay.notifications.domain;

import static app.relay.shared.domain.Rules.check;
import static app.relay.shared.domain.Rules.field;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.*;
import java.util.regex.*;
import javax.imageio.ImageIO;

public final class Layout {
  private Layout() {}

  private static final Pattern VARIABLE = Pattern.compile("\\{\\{([A-Za-z][\\w.]{0,63})}}");
  private static final Set<String> TYPES =
      Set.of(
          "heading",
          "text",
          "field",
          "fields",
          "badge",
          "date",
          "progress",
          "list",
          "image",
          "divider",
          "spacer",
          "footer");
  private static final Set<List<Integer>> SPANS =
      Set.of(List.of(12), List.of(6, 6), List.of(4, 8), List.of(8, 4), List.of(4, 4, 4));

  public static String string(JsonNode node, String key, int max, boolean required) {
    check(!node.has(key) || node.get(key).isTextual(), "Expected text for " + key + ".");
    return field(node.path(key).asText(""), max, required);
  }

  public static String image(String url) {
    if (url.isEmpty()) return "";
    check(
        url.length() <= 64000
            && (url.startsWith("data:image/png;base64,")
                || url.startsWith("data:image/jpeg;base64,")),
        "Use a PNG or JPEG under 46 KB.");
    try (var stream =
        ImageIO.createImageInputStream(
            new ByteArrayInputStream(
                Base64.getDecoder().decode(url.substring(url.indexOf(',') + 1))))) {
      var readers = ImageIO.getImageReaders(stream);
      check(readers.hasNext(), "Invalid image.");
      var reader = readers.next();
      try {
        reader.setInput(stream);
        check(
            url.startsWith("data:image/" + reader.getFormatName().toLowerCase(Locale.ROOT) + ";")
                && reader.getWidth(0) <= 1600
                && reader.getHeight(0) <= 1600,
            "Use a PNG or JPEG up to 1600 pixels.");
      } finally {
        reader.dispose();
      }
    } catch (IOException | IllegalArgumentException e) {
      check(false, "Invalid image.");
    }
    return url;
  }

  private static int number(JsonNode node, String key, int min, int max, int fallback) {
    if (!node.has(key)) return fallback;
    var value = node.get(key);
    check(
        value.isIntegralNumber()
            && value.canConvertToInt()
            && value.asInt() >= min
            && value.asInt() <= max,
        key + " must be between " + min + " and " + max + ".");
    return value.asInt();
  }

  private static String bind(String input, JsonNode data, int max) {
    if (data == null) return input;
    var result = new StringBuilder();
    var matcher = VARIABLE.matcher(input);
    while (matcher.find()) {
      var value = data.path(matcher.group(1));
      check(
          value.isTextual() || value.isNumber() || value.isBoolean(),
          "Missing value for " + matcher.group(1) + ".");
      matcher.appendReplacement(result, Matcher.quoteReplacement(value.asText()));
      check(result.length() <= 100000, "Expanded value too long.");
    }
    return field(matcher.appendTail(result).toString(), max, true);
  }

  private static ObjectNode component(JsonNode source, JsonNode data) {
    String type = string(source, "type", 12, true);
    check(TYPES.contains(type), "Unsupported component.");
    var out = JsonNodeFactory.instance.objectNode().put("type", type);
    out.put("width", number(source, "width", 30, 100, 100))
        .put("padding", number(source, "padding", 0, 24, 4));
    String align = source.path("align").asText("left");
    check(Set.of("left", "center", "right").contains(align), "Invalid alignment.");
    out.put("align", align);
    switch (type) {
      case "divider", "spacer" -> {}
      case "image" -> {
        out.put("src", image(string(source, "src", 64000, true)));
        out.put("text", bind(string(source, "text", 160, true), data, 160));
      }
      case "fields", "list" -> {
        var items = source.path("items");
        check(items.isArray() && items.size() > 0 && items.size() <= 12, "Use 1–12 items.");
        var list = out.putArray("items");
        for (var item : items) {
          if (type.equals("fields"))
            list.addObject()
                .put("label", bind(string(item, "label", 80, true), data, 80))
                .put("value", bind(string(item, "value", 300, true), data, 300));
          else {
            check(item.isTextual(), "Use text list items.");
            list.add(bind(field(item.asText(), 300, true), data, 300));
          }
        }
      }
      case "progress" -> {
        if (source.path("value").isTextual()) {
          String value = source.get("value").asText();
          check(VARIABLE.matcher(value).matches(), "Use a number or variable for progress.");
          if (data == null) out.put("value", value);
          else {
            String resolved = bind(value, data, 3);
            check(resolved.matches("100|[0-9]{1,2}"), "Progress must be 0–100.");
            out.put("value", Integer.parseInt(resolved));
          }
        } else {
          check(source.has("value"), "Progress required.");
          out.put("value", number(source, "value", 0, 100, 0));
        }
      }
      default -> {
        out.put("text", bind(string(source, "text", 2000, true), data, 2000));
        if (type.equals("field"))
          out.put("label", bind(string(source, "label", 80, true), data, 80));
        if (type.equals("badge")) {
          String variant = source.path("variant").asText("info");
          check(
              Set.of("info", "success", "warning", "danger").contains(variant),
              "Invalid badge variant.");
          out.put("variant", variant);
        }
      }
    }
    return out;
  }

  // Null data saves template variables. An empty object requires all values to be literal.
  public static ObjectNode render(JsonNode input, JsonNode data) {
    check(data == null || data.isObject(), "Use an object for data.");
    var output =
        JsonNodeFactory.instance.objectNode().put("rowGap", number(input, "rowGap", 0, 24, 6));
    var rows = output.putArray("rows");
    check(input.has("rows") != input.has("components"), "Choose rows or components.");
    var source = input.has("rows") ? input.get("rows") : input.get("components");
    check(source.isArray() && source.size() > 0 && source.size() <= 24, "Use 1–24 rows.");
    boolean visible = false;
    int size = 0;
    for (var row : source) {
      JsonNode columns;
      var result = rows.addObject();
      if (input.has("components")) {
        var single = JsonNodeFactory.instance.arrayNode();
        single.addObject().put("span", 12).set("component", row);
        columns = single;
        result.put("gap", 8);
      } else {
        result.put("gap", number(row, "gap", 0, 24, 8));
        columns = row.path("columns");
      }
      check(columns.isArray() && columns.size() >= 1 && columns.size() <= 3, "Use 1–3 columns.");
      var spans = new ArrayList<Integer>();
      var target = result.putArray("columns");
      for (var col : columns) {
        int span = number(col, "span", 4, 12, 12);
        spans.add(span);
        var cell = target.addObject().put("span", span);
        if (col.hasNonNull("component")) {
          var block = component(col.get("component"), data);
          size += block.toString().length();
          check(size <= 96000, "Reduce the notification size.");
          cell.set("component", block);
          if (!Set.of("divider", "spacer").contains(block.path("type").asText())) visible = true;
        }
      }
      check(SPANS.contains(spans), "Invalid column widths.");
    }
    check(visible, "Add some notification content.");
    return output;
  }

  public static String preview(JsonNode layout) {
    for (var row : layout.path("rows"))
      for (var col : row.path("columns")) {
        var block = col.path("component");
        if (block.has("text")) return block.path("text").asText();
        if (block.has("items")) {
          var first = block.path("items").path(0);
          return first.isTextual()
              ? first.asText()
              : first.path("label").asText() + " · " + first.path("value").asText();
        }
        if (block.has("value")) return block.path("value").asText() + "%";
      }
    return "Notification";
  }
}
