package app.relay.sdk;

import static app.relay.sdk.RelayException.BrokerFailure.*;

import app.relay.sdk.RelayException.BrokerFailure;
import com.rabbitmq.client.*;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;

/** A lazy, write-only AMQP 0-9-1 publisher. One outstanding publish per channel. */
final class RelayRabbit implements AutoCloseable {
  private static final AMQP.BasicProperties JSON =
      new AMQP.BasicProperties.Builder().contentType("application/json").deliveryMode(2).build();
  private final ConnectionFactory factory;
  private final String exchange;
  private final int timeoutMillis;
  private final int retries;
  private Connection connection;
  private Channel channel;
  private AtomicBoolean returned;
  private boolean closed;

  RelayRabbit(
      String url, String exchange, Duration connectTimeout, Duration requestTimeout, int retries) {
    if (!exchange.matches("relay\\.notifications\\.v1\\.[a-z0-9]+(?:-[a-z0-9]+)*")
        || exchange.length() > "relay.notifications.v1.".length() + 36)
      throw new IllegalArgumentException("Use the notification exchange from Relay Studio.");
    if (retries < 0 || retries > 5) throw new IllegalArgumentException("Use 0 to 5 retries.");
    this.exchange = exchange;
    this.retries = retries;
    timeoutMillis = millis(requestTimeout);
    factory = configure(url);
    factory.setConnectionTimeout(millis(connectTimeout));
    factory.setHandshakeTimeout(millis(connectTimeout));
    factory.setChannelRpcTimeout(timeoutMillis);
    // The SDK or outbox owns retries. Never start a second background recovery loop.
    factory.setAutomaticRecoveryEnabled(false);
    factory.setTopologyRecoveryEnabled(false);
  }

  private static int millis(Duration duration) {
    if (duration == null
        || duration.compareTo(Duration.ofMillis(1)) < 0
        || duration.compareTo(Duration.ofMillis(Integer.MAX_VALUE)) > 0)
      throw new IllegalArgumentException("Use a RabbitMQ timeout between 1 and 2147483647 ms.");
    return (int) duration.toMillis();
  }

  private static ConnectionFactory configure(String url) {
    var factory = new ConnectionFactory();
    try {
      var uri = URI.create(url);
      if (!("amqp".equals(uri.getScheme()) || "amqps".equals(uri.getScheme()))
          || uri.getHost() == null
          || uri.getPort() == 0
          || uri.getPort() > 65535
          || uri.getRawUserInfo() == null
          || !uri.getRawUserInfo().matches("[^:]+:[^:]+")
          || uri.getRawPath().length() <= 1
          || uri.getRawQuery() != null
          || uri.getFragment() != null) throw new IllegalArgumentException();
      factory.setUri(uri);
      if ("amqps".equals(uri.getScheme())) {
        factory.useSslProtocol(SSLContext.getDefault());
        factory.enableHostnameVerification();
      }
      return factory;
    } catch (IllegalArgumentException invalid) {
      // URI parsing errors can contain the entire credential-bearing input.
      throw new IllegalArgumentException(
          "Use amqp:// or amqps:// with publisher credentials, host and virtual host.");
    } catch (GeneralSecurityException error) {
      throw new RelayException(TLS, error);
    }
  }

  String exchange() {
    return exchange;
  }

  NotificationResult publish(byte[] payload, boolean retryable) {
    int limit = retryable ? retries : 0;
    for (int attempt = 0; ; attempt++) {
      try {
        if (attempt > 0) Thread.sleep(200L << (attempt - 1));
        return publishOnce(payload);
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
        throw new RelayException(INTERRUPTED, interrupted);
      } catch (RelayException error) {
        if (attempt >= limit || !error.brokerFailure().orElseThrow().retryable()) throw error;
      }
    }
  }

  private synchronized NotificationResult publishOnce(byte[] payload) throws InterruptedException {
    if (closed) throw new IllegalStateException("RabbitMQ publisher is closed.");
    if (Thread.interrupted()) throw new InterruptedException();
    try {
      if (connection == null || !connection.isOpen() || !channel.isOpen()) connect();
      returned.set(false);
      channel.basicPublish(exchange, "publish", true, JSON, payload);
      // A mandatory return arrives before the confirm, including for an unroutable ACK.
      boolean ack = channel.waitForConfirms(timeoutMillis);
      if (returned.get()) throw new RelayException(UNROUTABLE, null);
      if (!ack) throw new RelayException(NACK, null);
      return new NotificationResult(List.of(), List.of(), true);
    } catch (InterruptedException interrupted) {
      disconnect();
      throw interrupted;
    } catch (IOException | TimeoutException | ShutdownSignalException error) {
      // Discard the channel and its callbacks so a late confirm cannot complete another send.
      disconnect();
      throw new RelayException(classify(error), error);
    }
  }

  private void connect() throws IOException, TimeoutException {
    disconnect();
    connection = factory.newConnection("relay-java");
    channel = connection.createChannel();
    if (channel == null) throw new IOException("RabbitMQ channel unavailable");
    channel.confirmSelect();
    var flag = new AtomicBoolean();
    channel.addReturnListener(reply -> flag.set(true));
    returned = flag;
  }

  private static BrokerFailure classify(Throwable failure) {
    for (Throwable e = failure; e != null; e = e.getCause()) {
      if (e instanceof SSLException) return TLS;
      if (e instanceof AuthenticationFailureException) return ACCESS;
      if (e instanceof TimeoutException || e instanceof SocketTimeoutException) return TIMEOUT;
      if (e instanceof ShutdownSignalException shutdown) {
        if (shutdown.getReason() instanceof AMQP.Channel.Close close) {
          if (close.getReplyCode() == 403) return ACCESS;
          if (close.getReplyCode() == 404 || close.getReplyCode() == 406) return EXCHANGE;
        }
        if (shutdown.getReason() instanceof AMQP.Connection.Close close
            && (close.getReplyCode() == 403 || close.getReplyCode() == 530)) return ACCESS;
      }
    }
    return CONNECTION;
  }

  private void disconnect() {
    if (connection != null) connection.abort(1000);
    connection = null;
    channel = null;
  }

  @Override
  public synchronized void close() {
    closed = true;
    disconnect();
  }
}
