package app.relay.notifications.infrastructure.messaging;

import static app.relay.notifications.infrastructure.messaging.RabbitNotificationConfiguration.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import app.relay.notifications.application.service.NotificationService;
import app.relay.shared.domain.ConflictException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.retry.backoff.NoBackOffPolicy;

class RabbitNotificationListenerTest {
  private final String app = "release-monitor";
  private final NotificationService service = mock(NotificationService.class);
  private final Channel channel = mock(Channel.class);
  private final ObjectMapper json = new ObjectMapper();
  private final RabbitNotificationListener listener;
  private static final String BODY =
      """
      {"eventId":"deployed","title":"Release"}
      """;

  RabbitNotificationListenerTest() {
    var retry = retryPolicy();
    retry.setBackOffPolicy(new NoBackOffPolicy());
    listener = new RabbitNotificationListener(service, json, retry);
  }

  private Message message(String body) {
    var properties = new MessageProperties();
    properties.setDeliveryTag(19);
    properties.setReceivedExchange(QUEUE + "." + app);
    properties.setReceivedRoutingKey(ROUTE);
    properties.setHeader("appId", "spoof");
    return new Message(body.getBytes(StandardCharsets.UTF_8), properties);
  }

  @Test
  void retriesThroughServiceAndAcknowledgesOnlyAfterSuccess() throws Exception {
    doThrow(new TransientDataAccessResourceException("outage"))
        .doNothing()
        .when(service)
        .publishFromBroker(any(), any());
    listener.onMessage(message(BODY), channel);
    var order = inOrder(service, channel);
    order.verify(service, times(2)).publishFromBroker(app.toString(), json.readTree(BODY));
    order.verify(channel).basicAck(19, false);
    verifyNoMoreInteractions(channel);
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  void deadLettersAfterBoundedRetries(CapturedOutput logs) throws Exception {
    doThrow(new TransientDataAccessResourceException("outage"))
        .when(service)
        .publishFromBroker(any(), any());
    listener.onMessage(message(BODY), channel);
    verify(service, times(3)).publishFromBroker(any(), any());
    assertTrue(logs.getAll().contains("code=7104"));
    assertFalse(logs.getAll().contains("outage"));
    assertFalse(logs.getAll().contains("deployed"));
    assertFalse(logs.getAll().contains("Release"));
    verify(channel).basicReject(19, false);
    verifyNoMoreInteractions(channel);
  }

  @Test
  void neverRetriesValidationFailures() throws Exception {
    doThrow(new ConflictException("Invalid card")).when(service).publishFromBroker(any(), any());
    listener.onMessage(message(BODY), channel);
    verify(service).publishFromBroker(any(), any());
    verify(channel).basicReject(19, false);
    verifyNoMoreInteractions(channel);
  }

  @Test
  void acknowledgementFailureDoesNotRejectOrRepeatCommittedWork() throws Exception {
    doThrow(new IOException("connection lost")).when(channel).basicAck(19, false);
    assertThrows(IOException.class, () -> listener.onMessage(message(BODY), channel));
    verify(service).publishFromBroker(any(), any());
    verify(channel).basicAck(19, false);
    verifyNoMoreInteractions(channel);
  }

  @Test
  void rejectsUnknownRoutesSpoofedIdentityAndMalformedCommands() throws Exception {
    var fromDefault = message(BODY);
    fromDefault.getMessageProperties().setReceivedExchange("");
    var foreign = message(BODY);
    foreign.getMessageProperties().setReceivedExchange(QUEUE + "." + UUID.randomUUID());
    var wrongKey = message(BODY);
    wrongKey.getMessageProperties().setReceivedRoutingKey("invalid");
    var invalidUtf8 = message(BODY);
    invalidUtf8.getBody()[3] = (byte) 0xff;
    for (var command :
        new Message[] {
          fromDefault,
          foreign,
          wrongKey,
          invalidUtf8,
          message("{\"appId\":\"spoof\"}"),
          message(BODY + "{}"),
          message("{\"id\":1,\"id\":2}"),
          message(" ".repeat(256000) + BODY),
          message("[]")
        }) {
      listener.onMessage(command, channel);
    }
    verify(channel, times(9)).basicReject(19, false);
    verifyNoMoreInteractions(channel);
    verifyNoInteractions(service);
  }
}
