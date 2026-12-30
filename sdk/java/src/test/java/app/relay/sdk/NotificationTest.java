package app.relay.sdk;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class NotificationTest {
  private Notification.Builder message() {
    return Notification.builder().channelId("channel").eventId("build-42");
  }

  @Test
  void snapshotsTemplateInputsAndUsesStableKeyOrder() {
    var data = new LinkedHashMap<String, Object>();
    data.put("version", 42);
    data.put("success", true);
    var first = message().recipientId("alex").template("template", data).build();
    data.clear();
    data.put("success", true);
    data.put("version", 42);
    var second = message().recipientId("alex").template("template", data).build();
    assertArrayEquals(first.body, second.body);
  }

  @Test
  void preservesBatchPositionsAndFieldOrder() throws Exception {
    var message =
        message()
            .recipientIds(Arrays.asList("maya", null, "maya"))
            .title("Build started")
            .field("Job", "42")
            .field("Server", "East")
            .progress(0)
            .status("Running", Notification.Variant.INFO)
            .build();
    var json = RelayJson.MAPPER.readTree(message.body);
    assertTrue(json.at("/recipientIds/1").isNull());
    assertEquals("maya", json.at("/recipientIds/2").asText());
    assertEquals("Job", json.at("/fields/0/label").asText());
    assertEquals("East", json.at("/fields/1/value").asText());
    assertEquals(0, json.path("progress").asInt(-1));
    assertEquals("info", json.at("/status/variant").asText());
    assertFalse(json.has("recipientId"));
  }

  @Test
  void rejectsAmbiguousOrOversizedRequests() {
    assertThrows(IllegalArgumentException.class, () -> message().recipientId("alex").build());
    assertThrows(IllegalArgumentException.class, () -> message().title("Hi").build());
    assertThrows(
        IllegalArgumentException.class,
        () -> message().recipientId("alex").recipientIds(List.of("maya")).title("Hi").build());
    assertThrows(
        IllegalArgumentException.class,
        () -> message().recipientIds(Collections.nCopies(101, "alex")).title("Hi").build());
    assertThrows(
        IllegalArgumentException.class,
        () -> message().recipientId("alex").title("Hi").template("release", Map.of()).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> message().recipientId("alex").title("Hi").description("x".repeat(256000)).build());
  }
}
