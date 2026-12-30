package app.relay.sdk;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

class RelayRabbitTest {
  private static final String URL = "amqps://publisher:secret@localhost:5671/relay";
  private static final String EXCHANGE = "relay.notifications.v1.builds-000001";
  private static final Notification MESSAGE =
      Notification.builder()
          .eventId("42")
          .recipientId("alex")
          .channelId("builds")
          .title("Ready")
          .build();

  @Test
  void validatesPublisherConfigurationWithoutEchoingSecrets() {
    for (String url :
        List.of(
            "http://publisher:secret@example.org/relay",
            "amqp://localhost/relay",
            URL + "?password=secret",
            URL + "/nested",
            URL.replace("secret", "secret%xx"))) {
      var failure =
          assertThrows(
              IllegalArgumentException.class,
              () -> RelayClient.builder().rabbitMq(url, EXCHANGE).build());
      assertFalse(failure.toString().contains("secret"));
      assertNull(failure.getCause());
    }
    for (String invalid :
        List.of("", "relay.notifications.v1", EXCHANGE + ".other", "amq.default")) {
      assertThrows(
          IllegalArgumentException.class,
          () -> RelayClient.builder().rabbitMq(URL, invalid).build());
    }
    assertThrows(
        IllegalArgumentException.class,
        () -> RelayClient.builder().rabbitMq(URL, EXCHANGE).maxRetries(6).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> RelayClient.builder().rabbitMq(URL, EXCHANGE).requestTimeout(Duration.ZERO).build());
  }

  @Test
  void lazyClientNeedsNeitherHttpNorDatabaseAndCannotPublishAfterClose() {
    var relay = RelayClient.builder().rabbitMq(URL, EXCHANGE).build();
    try (relay) {
      assertThrows(IllegalStateException.class, relay::outbox);
      assertThrows(IllegalStateException.class, relay::channels);
      assertThrows(IllegalStateException.class, relay::templates);
      assertThrows(IllegalStateException.class, () -> relay.notifications().preview(MESSAGE));
      assertThrows(IllegalStateException.class, () -> relay.notifications().receipt(1));
    }
    relay.close();
    assertThrows(IllegalStateException.class, () -> relay.notifications().send(MESSAGE));
  }

  @Test
  void retriesInterruptedConnectionsButSendOnceUsesOneAttempt() throws Exception {
    try (var server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        var client =
            RelayClient.builder()
                .rabbitMq(
                    "amqp://user:secret@127.0.0.1:" + server.getLocalPort() + "/relay", EXCHANGE)
                .connectTimeout(Duration.ofSeconds(2))
                .maxRetries(1)
                .build()) {
      server.setSoTimeout(5000);
      var attempts =
          CompletableFuture.runAsync(
              () -> {
                try {
                  for (int i = 0; i < 3; i++) {
                    try (var socket = server.accept()) {
                      assertEquals(8, socket.getInputStream().readNBytes(8).length);
                    }
                  }
                } catch (Exception e) {
                  throw new CompletionException(e);
                }
              });
      var failure = assertThrows(RelayException.class, () -> client.notifications().send(MESSAGE));
      assertEquals(RelayException.BrokerFailure.CONNECTION, failure.brokerFailure().orElseThrow());
      assertThrows(RelayException.class, () -> client.notifications().sendOnce(MESSAGE));
      attempts.get(6, TimeUnit.SECONDS);
    }
  }

  @Test
  void preservesInterruptWithoutStartingAnotherAttempt() {
    try (var client = RelayClient.builder().rabbitMq(URL, EXCHANGE).build()) {
      Thread.currentThread().interrupt();
      try {
        var failure =
            assertThrows(RelayException.class, () -> client.notifications().send(MESSAGE));
        assertEquals(
            RelayException.BrokerFailure.INTERRUPTED, failure.brokerFailure().orElseThrow());
        assertTrue(Thread.currentThread().isInterrupted());
      } finally {
        Thread.interrupted();
      }
    }
  }
}
