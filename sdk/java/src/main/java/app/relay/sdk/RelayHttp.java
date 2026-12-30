package app.relay.sdk;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Set;
import javax.net.ssl.SSLException;

/** Shared transport for a single application token. */
final class RelayHttp {
  private static final Set<Integer> TRANSIENT = Set.of(408, 500, 502, 503, 504);
  private final URI root;
  private final String token;
  private final Duration timeout;
  private final int retries;
  private final HttpClient http;

  RelayHttp(String baseUrl, String token, Duration connectTimeout, Duration timeout, int retries) {
    URI uri = URI.create(Notification.requireText(baseUrl, "baseUrl"));
    if (uri.getHost() == null
        || uri.getRawUserInfo() != null
        || uri.getRawQuery() != null
        || uri.getRawFragment() != null
        || !("https".equalsIgnoreCase(uri.getScheme())
            || "http".equalsIgnoreCase(uri.getScheme()))) {
      throw new IllegalArgumentException(
          "Provide the HTTP(S) deployment URL without credentials, query or fragment.");
    }
    root = URI.create(baseUrl.replaceFirst("/+$", "") + "/api/v1/");
    this.token = Notification.requireText(token, "token");
    if (!token.matches("[!-~]+")) throw new IllegalArgumentException("Invalid token format.");
    if (timeout.isZero() || timeout.isNegative())
      throw new IllegalArgumentException("Request timeout must be positive.");
    if (retries < 0 || retries > 5) throw new IllegalArgumentException("Use 0 to 5 retries.");
    this.timeout = timeout;
    this.retries = retries;
    http =
        HttpClient.newBuilder()
            .connectTimeout(connectTimeout)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
  }

  JsonNode request(String method, String path, byte[] payload, boolean retryable) {
    var builder =
        HttpRequest.newBuilder(root.resolve(path))
            .timeout(timeout)
            .header("Authorization", "Bearer " + token)
            .header("Accept", "application/json");
    if (payload != null)
      builder
          .header("Content-Type", "application/json")
          .method(method, HttpRequest.BodyPublishers.ofByteArray(payload));
    var request = builder.build();
    int limit = retryable ? retries : 0;
    for (int attempt = 0; ; attempt++) {
      HttpResponse<byte[]> response;
      try {
        if (attempt > 0) Thread.sleep(200L << (attempt - 1));
        response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new RelayException(0, "Relay request interrupted.", e);
      } catch (IOException e) {
        if (attempt < limit && !(e instanceof SSLException)) continue;
        throw new RelayException(0, "Relay request failed.", e);
      }
      int status = response.statusCode();
      if (attempt < limit
          && TRANSIENT.contains(status)
          && response.headers().firstValue("Retry-After").isEmpty()) continue;
      JsonNode json = null;
      try {
        json = RelayJson.MAPPER.readTree(response.body());
      } catch (IOException ignored) {
        // Never put raw response bodies in exceptions.
      }
      if (status != 200) {
        String message = json == null ? null : json.path("error").textValue();
        if (message == null || message.isBlank() || message.length() > 500)
          message = "Relay returned HTTP " + status;
        throw new RelayException(
            status,
            message.replace(token, "[redacted]"),
            null,
            response.headers().firstValue("Retry-After").orElse(null));
      }
      if (json == null || !json.isObject()) throw malformed();
      return json;
    }
  }

  static RelayException malformed() {
    return new RelayException(200, "Invalid response from Relay.", null);
  }

  static String text(JsonNode row, String key) {
    String value = row.path(key).textValue();
    if (value == null || value.isBlank()) throw malformed();
    return value;
  }

  static long number(JsonNode row, String key) {
    var value = row.path(key);
    if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 0)
      throw malformed();
    return value.longValue();
  }
}
