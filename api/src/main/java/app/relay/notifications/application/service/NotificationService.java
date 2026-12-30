package app.relay.notifications.application.service;

import com.fasterxml.jackson.databind.JsonNode;

public interface NotificationService {
  Object studio();

  Object configure(JsonNode input);

  Object save(JsonNode input);

  Object channel(String bearer, String id, JsonNode input);

  Object template(String bearer, String id, JsonNode input);

  Object preview(String bearer, JsonNode input);

  Object publish(String bearer, JsonNode input);

  // Only for the broker adapter after verifying the application's exchange.
  void publishFromBroker(String publisher, JsonNode input);

  Object receipt(String bearer, long id);
}
