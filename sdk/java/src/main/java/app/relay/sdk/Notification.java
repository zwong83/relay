package app.relay.sdk;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** An immutable send request. Reuse the same request for an uncertain delivery. */
public final class Notification {
  public enum Variant {
    INFO,
    SUCCESS,
    WARNING,
    DANGER
  }

  final byte[] body;
  final String recipient;
  final int count;
  private final String eventId;

  private Notification(Builder builder) {
    var payload = new LinkedHashMap<>(builder.values);
    requireText(builder.channel, "channelId");
    eventId = requireText(builder.event, "eventId");
    if ((builder.recipient == null) == (builder.recipients == null)) {
      throw new IllegalArgumentException("Specify exactly one of recipientId and recipientIds.");
    }
    recipient = builder.recipient;
    count = recipient == null ? builder.recipients.size() : 1;
    if (count < 1 || count > 100) throw new IllegalArgumentException("Use 1 to 100 recipients.");
    if (recipient != null) {
      requireText(recipient, "recipientId");
      payload.put("recipientId", recipient);
    } else {
      payload.put("recipientIds", builder.recipients);
    }
    payload.put("channelId", builder.channel);
    payload.put("eventId", builder.event);
    if (!builder.fields.isEmpty()) payload.put("fields", builder.fields);
    if (builder.layout != null) {
      if (!builder.values.isEmpty() || !builder.fields.isEmpty()) {
        throw new IllegalArgumentException("Choose a standard card or a template.");
      }
      payload.putAll(builder.layout);
      payload.put("data", builder.data);
    } else {
      requireText((String) payload.get("title"), "title");
    }
    // Freeze nested template data and JSON key order before any attempts.
    body = RelayJson.encode(payload);
  }

  public String eventId() {
    return eventId;
  }

  /**
   * Exact v1 payload for durable storage. Contains notification content, never client credentials.
   */
  public String toJson() {
    return new String(body, StandardCharsets.UTF_8);
  }

  /** Restore the original bytes so a retry retains its Relay fingerprint. */
  public static Notification fromJson(String payload) {
    try {
      var json = RelayJson.MAPPER.readTree(payload);
      var batch = json.path("recipientIds");
      String single = json.path("recipientId").textValue();
      if (!json.isObject()
          || json.has("recipientId") == json.has("recipientIds")
          || (json.has("recipientId")
              ? single == null || single.isBlank()
              : !batch.isArray() || batch.isEmpty() || batch.size() > 100))
        throw new IllegalArgumentException("Invalid stored recipients.");
      requireText(json.path("channelId").textValue(), "channelId");
      byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
      if (bytes.length > 256_000)
        throw new IllegalArgumentException("Stored notification too large.");
      return new Notification(
          bytes,
          requireText(json.path("eventId").textValue(), "eventId"),
          single,
          single == null ? batch.size() : 1);
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("Invalid stored notification.", e);
    }
  }

  private Notification(byte[] body, String eventId, String recipient, int count) {
    this.body = body;
    this.eventId = eventId;
    this.recipient = recipient;
    this.count = count;
  }

  static String requireText(String text, String name) {
    if (text == null || text.isBlank()) throw new IllegalArgumentException(name + " is required.");
    return text;
  }

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder {
    private String channel, event, recipient;
    private List<String> recipients;
    private final Map<String, Object> values = new LinkedHashMap<>();
    private final List<Map<String, String>> fields = new ArrayList<>();
    private Map<String, ?> layout, data;

    private Builder() {}

    public Builder channelId(String id) {
      channel = id;
      return this;
    }

    public Builder eventId(String id) {
      event = id;
      return this;
    }

    public Builder recipientId(String id) {
      recipient = id;
      return this;
    }

    /** Preserves order, duplicates and invalid entries so Relay can report each skipped index. */
    public Builder recipientIds(List<String> ids) {
      recipients = new ArrayList<>(ids);
      return this;
    }

    public Builder title(String title) {
      values.put("title", title);
      return this;
    }

    public Builder description(String description) {
      values.put("description", description);
      return this;
    }

    public Builder footer(String footer) {
      values.put("footer", footer);
      return this;
    }

    public Builder field(String label, String value) {
      if (fields.size() == 12) throw new IllegalArgumentException("Use up to 12 fields.");
      fields.add(
          Map.of("label", requireText(label, "label"), "value", requireText(value, "value")));
      return this;
    }

    public Builder status(String text, Variant variant) {
      values.put(
          "status",
          Map.of(
              "text",
              requireText(text, "status"),
              "variant",
              variant.name().toLowerCase(Locale.ROOT)));
      return this;
    }

    public Builder progress(int percent) {
      if (percent < 0 || percent > 100)
        throw new IllegalArgumentException("Progress must be 0 to 100.");
      values.put("progress", percent);
      return this;
    }

    public Builder image(String dataUri, String alt) {
      values.put("image", Map.of("src", requireText(dataUri, "image"), "alt", alt));
      return this;
    }

    public Builder template(String templateId, Map<String, ?> data) {
      return custom(Map.of("templateId", requireText(templateId, "templateId")), data);
    }

    /** Layout accepts the Relay rows, rowGap or components properties. */
    public Builder inlineLayout(Map<String, ?> layout, Map<String, ?> data) {
      return custom(checkedLayout(layout), data);
    }

    private Builder custom(Map<String, ?> source, Map<String, ?> data) {
      if (layout != null) throw new IllegalArgumentException("Choose one layout.");
      layout = source;
      this.data = Objects.requireNonNull(data, "data");
      return this;
    }

    public Notification build() {
      return new Notification(this);
    }
  }

  static Map<String, ?> checkedLayout(Map<String, ?> layout) {
    if (!Set.of("components", "rows", "rowGap").containsAll(layout.keySet())
        || layout.containsKey("components") == layout.containsKey("rows")) {
      throw new IllegalArgumentException("Provide rows or components and optional rowGap.");
    }
    return Map.copyOf(layout);
  }
}
