package app.relay.notifications.infrastructure.messaging;

import static app.relay.notifications.infrastructure.messaging.RabbitNotificationConfiguration.*;

import app.relay.notifications.application.service.NotificationService;
import app.relay.notifications.domain.ApplicationId;
import app.relay.shared.domain.ConflictException;
import app.relay.shared.domain.Keys;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import org.springframework.retry.backoff.BackOffInterruptedException;
import org.springframework.retry.support.RetryTemplate;

final class RabbitNotificationListener implements ChannelAwareMessageListener {
  private static final Logger log = LoggerFactory.getLogger(RabbitNotificationListener.class);
  private static final int MAX_BYTES = 256_000;
  private final NotificationService service;
  private final ObjectReader reader;
  private final RetryTemplate retry;

  RabbitNotificationListener(NotificationService service, ObjectMapper json, RetryTemplate retry) {
    this.service = service;
    this.reader =
        json.reader()
            .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    this.retry = retry;
  }

  @Override
  public void onMessage(Message message, Channel channel) throws IOException {
    var envelope = message.getMessageProperties();
    long tag = envelope.getDeliveryTag();
    // Only the broker's envelope is authoritative. Publishers have write access to one exchange.
    String exchange = envelope.getReceivedExchange();
    String app =
        exchange != null && exchange.startsWith(QUEUE + ".")
            ? exchange.substring(QUEUE.length() + 1)
            : null;
    if (!ApplicationId.valid(app) || !ROUTE.equals(envelope.getReceivedRoutingKey())) {
      reject(channel, tag, Failure.ROUTE, "-", "-", null);
      return;
    }

    byte[] body = message.getBody();
    if (body.length > MAX_BYTES) {
      reject(channel, tag, Failure.PAYLOAD, app, "-", null);
      return;
    }
    JsonNode command;
    try {
      String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body)).toString();
      command = reader.readTree(json);
    } catch (IOException malformed) {
      reject(channel, tag, Failure.PAYLOAD, app, "-", malformed);
      return;
    }
    if (command == null || !command.isObject() || command.has("appId")) {
      reject(channel, tag, Failure.PAYLOAD, app, "-", null);
      return;
    }
    deliver(channel, tag, app, command);
  }

  private void deliver(Channel channel, long tag, String app, JsonNode command) throws IOException {
    String event = Keys.hash(command.path("eventId").asText()).substring(0, 16);
    try {
      retry.execute(
          context -> {
            if (context.getRetryCount() > 0) {
              log.warn(
                  "notification_retry app={} eventHash={} attempt={} cause={}",
                  app,
                  event,
                  context.getRetryCount() + 1,
                  context.getLastThrowable().getClass().getSimpleName());
            }
            // Each attempt enters a fresh transaction through the service proxy.
            service.publishFromBroker(app, command);
            return null;
          });
    } catch (ConflictException invalid) {
      reject(channel, tag, Failure.COMMAND, app, event, invalid);
      return;
    } catch (BackOffInterruptedException interrupted) {
      channel.basicNack(tag, false, true);
      return;
    } catch (RuntimeException exhausted) {
      reject(channel, tag, Failure.PROCESSING, app, event, exhausted);
      return;
    }
    // An acknowledgement failure must never be mistaken for a processing failure.
    channel.basicAck(tag, false);
  }

  private enum Failure {
    ROUTE(7101, "Unrecognized notification route"),
    PAYLOAD(7102, "Invalid notification payload"),
    COMMAND(7103, "Notification command rejected"),
    PROCESSING(7104, "Notification attempts exhausted");

    final int code;
    final String message;

    Failure(int code, String message) {
      this.code = code;
      this.message = message;
    }
  }

  private void reject(
      Channel channel, long tag, Failure failure, String app, String event, Exception cause)
      throws IOException {
    log.warn(
        "notification_rejected code={} reason={} app={} eventHash={} cause={}",
        failure.code,
        failure.message,
        app,
        event,
        cause == null ? "-" : cause.getClass().getSimpleName());
    channel.basicReject(tag, false);
  }
}
