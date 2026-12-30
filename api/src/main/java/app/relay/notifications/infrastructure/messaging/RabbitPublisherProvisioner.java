package app.relay.notifications.infrastructure.messaging;

import static app.relay.notifications.infrastructure.messaging.RabbitNotificationConfiguration.*;

import app.relay.notifications.application.service.NotificationBroker;
import app.relay.notifications.domain.repository.NotificationRepository;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Component
@ConditionalOnProperty(name = "relay.rabbitmq.enabled", havingValue = "true", matchIfMissing = true)
class RabbitPublisherProvisioner implements NotificationBroker {
  private static final Logger log = LoggerFactory.getLogger(RabbitPublisherProvisioner.class);
  private final NotificationRepository repository;
  private final TextEncryptor content;
  private final Clock clock;
  private final AmqpAdmin admin;
  private final RestClient management;
  private final String host;
  private final int port;
  private final String vhost;
  private final boolean tls;

  RabbitPublisherProvisioner(
      NotificationRepository repository,
      TextEncryptor content,
      Clock clock,
      AmqpAdmin admin,
      @Value("${relay.rabbitmq.management-url}") String url,
      @Value("${relay.rabbitmq.admin-user:${spring.rabbitmq.username}}") String user,
      @Value("${relay.rabbitmq.admin-password:${spring.rabbitmq.password}}") String password,
      @Value("${relay.rabbitmq.public-host:${spring.rabbitmq.host}}") String host,
      @Value("${relay.rabbitmq.public-port:${spring.rabbitmq.port}}") int port,
      @Value("${spring.rabbitmq.virtual-host}") String vhost,
      @Value("${spring.rabbitmq.ssl.enabled:false}") boolean tls) {
    this.repository = repository;
    this.content = content;
    this.clock = clock;
    this.admin = admin;
    this.host = host;
    this.port = port;
    this.vhost = vhost;
    this.tls = tls;
    var http =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(2))
            .build();
    var factory = new JdkClientHttpRequestFactory(http);
    factory.setReadTimeout(Duration.ofSeconds(3));
    this.management =
        RestClient.builder()
            .requestFactory(factory)
            .baseUrl(url)
            .defaultHeaders(headers -> headers.setBasicAuth(user, password))
            .build();
  }

  private static String username(String id) {
    return "relay-pub-" + id;
  }

  @Override
  public Map<String, Object> connection(String id, boolean pending) {
    if (id == null) return Map.of("status", "unconfigured");
    return Map.of(
        "id",
        id,
        "status",
        pending ? "pending" : "ready",
        "host",
        host,
        "port",
        port,
        "virtualHost",
        vhost,
        "tls",
        tls,
        "username",
        username(id),
        "exchange",
        QUEUE + "." + id,
        "routingKey",
        ROUTE);
  }

  // Only the publisher record is locked. HTTP publishing continues while the broker is down.
  @Scheduled(fixedDelay = 1000, scheduler = "publisherScheduler")
  @Transactional(timeout = 30)
  public void provisionNext() {
    var job = repository.pendingPublisher(clock.millis());
    if (job == null) return;
    String id = (String) job.get("id");
    try {
      provision(id, content.decrypt((String) job.get("secret")));
    } catch (RuntimeException failure) {
      // Never log management responses, request bodies or credentials.
      log.warn(
          "notification_publisher_pending publisher={} cause={} status={}",
          id,
          failure.getClass().getSimpleName(),
          failure instanceof RestClientResponseException response
              ? response.getStatusCode().value()
              : "-");
      repository.finishPublisher(id, clock.millis() + 30000);
      return;
    }
    repository.finishPublisher(id, null);
    log.info("notification_publisher_configured publisher={}", id);
  }

  private void provision(String id, String password) {
    String exchange = QUEUE + "." + id;
    String user = username(id);
    admin.declareExchange(new DirectExchange(exchange));
    admin.declareBinding(
        new Binding(QUEUE, Binding.DestinationType.QUEUE, exchange, ROUTE, Map.of()));
    management
        .put()
        .uri("/api/users/{user}", user)
        .body(Map.of("password", password, "tags", List.of()))
        .retrieve()
        .toBodilessEntity();
    management
        .put()
        .uri("/api/permissions/{vhost}/{user}", vhost, user)
        .body(
            Map.of(
                "configure", "^$", "read", "^$", "write", "^" + exchange.replace(".", "\\.") + "$"))
        .retrieve()
        .toBodilessEntity();
    // Existing sessions retain their old authentication until disconnected.
    management.delete().uri("/api/connections/username/{user}", user).retrieve().toBodilessEntity();
  }
}
