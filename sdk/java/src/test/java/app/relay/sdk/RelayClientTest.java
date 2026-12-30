package app.relay.sdk;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.*;

class RelayClientTest {
  private final List<byte[]> requests = new CopyOnWriteArrayList<>();
  private final List<String> authorization = new CopyOnWriteArrayList<>();
  private final Notification message =
      Notification.builder()
          .channelId("one")
          .eventId("release-1")
          .recipientId("alex")
          .title("Published ✓")
          .build();
  private HttpServer server;
  private RelayClient client;
  private volatile int status = 200;
  private volatile String body = "{\"id\":7,\"sent\":1000}";

  @BeforeEach
  void start() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/relay/api/v1/",
        exchange -> {
          try (exchange) {
            requests.add(exchange.getRequestBody().readAllBytes());
            authorization.add(exchange.getRequestHeaders().getFirst("Authorization"));
            int response = requests.size() == 1 ? status : 200;
            if (response == 302)
              exchange.getResponseHeaders().add("Location", "/relay/api/v1/elsewhere");
            byte[] data = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(response, data.length);
            exchange.getResponseBody().write(data);
          }
        });
    server.start();
    client =
        RelayClient.builder()
            .baseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/relay/")
            .token("test-secret")
            .build();
  }

  @AfterEach
  void close() {
    client.close();
    server.stop(0);
  }

  @Test
  void directClientDoesNotRequireOutboxConfiguration() {
    assertThrows(IllegalStateException.class, client::outbox);
    assertEquals(1, client.notifications().send(message).delivered().size());
  }

  @Test
  void retriesWithIdenticalJsonAndCredentials() {
    status = 503;
    var result = client.notifications().send(message);
    assertEquals(List.of(new NotificationResult.Delivery("alex", 7, 1000)), result.delivered());
    assertEquals(List.of("Bearer test-secret", "Bearer test-secret"), authorization);
    assertArrayEquals(message.body, requests.get(0));
    assertArrayEquals(requests.get(0), requests.get(1));
  }

  @Test
  void doesNotRepeatChannelCreation() {
    status = 503;
    assertEquals(
        503,
        assertThrows(RelayException.class, () -> client.channels().create("Alerts")).statusCode());
    assertEquals(1, requests.size());
  }

  @Test
  void rejectsRedirects() {
    status = 302;
    assertEquals(
        302,
        assertThrows(RelayException.class, () -> client.notifications().send(message))
            .statusCode());
    assertEquals(1, requests.size());
  }

  @Test
  void redactsCredentialsAndDoesNotRetryRejectedRequests() {
    status = 401;
    body = "{\"error\":\"Rejected test-secret\"}";
    var error = assertThrows(RelayException.class, () -> client.notifications().send(message));
    assertEquals(401, error.statusCode());
    assertFalse(error.getMessage().contains("test-secret"));
    assertEquals(1, requests.size());
  }

  @Test
  void refusesMalformedSuccess() {
    body = "{}";
    assertThrows(RelayException.class, () -> client.notifications().send(message));
    assertEquals(1, requests.size());
  }
}
