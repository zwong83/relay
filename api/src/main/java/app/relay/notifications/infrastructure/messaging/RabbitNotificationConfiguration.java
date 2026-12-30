package app.relay.notifications.infrastructure.messaging;

import app.relay.notifications.application.service.NotificationService;
import app.relay.shared.domain.ConflictException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "relay.rabbitmq.enabled", havingValue = "true", matchIfMissing = true)
class RabbitNotificationConfiguration {
  static final String QUEUE = "relay.notifications.v1";
  static final String DEAD = QUEUE + ".dead";
  static final String ROUTE = "publish";

  @Bean(defaultCandidate = false)
  ThreadPoolTaskScheduler publisherScheduler() {
    var scheduler = new ThreadPoolTaskScheduler();
    scheduler.setThreadNamePrefix("relay-provision-");
    return scheduler;
  }

  @Bean
  Declarables notificationTopology() {
    var dead = QueueBuilder.durable(DEAD).quorum().build();
    var inbox =
        QueueBuilder.durable(QUEUE)
            .quorum()
            .deadLetterExchange("")
            .deadLetterRoutingKey(DEAD)
            .withArgument("x-dead-letter-strategy", "at-least-once")
            .withArgument("x-overflow", "reject-publish")
            .withArgument("x-delivery-limit", 5)
            .build();
    return new Declarables(dead, inbox);
  }

  @Bean
  SimpleMessageListenerContainer notificationConsumer(
      ConnectionFactory connection, NotificationService service, ObjectMapper json) {
    var container = new SimpleMessageListenerContainer(connection);
    container.setQueueNames(QUEUE);
    container.setMissingQueuesFatal(false);
    container.setPossibleAuthenticationFailureFatal(false);
    container.setAcknowledgeMode(AcknowledgeMode.MANUAL);
    container.setDeBatchingEnabled(false);
    container.setPrefetchCount(1);
    container.setMessageListener(new RabbitNotificationListener(service, json, retryPolicy()));
    return container;
  }

  static RetryTemplate retryPolicy() {
    return RetryTemplate.builder()
        .maxAttempts(3)
        .exponentialBackoff(500, 4, 2000)
        .notRetryOn(ConflictException.class)
        .build();
  }
}
