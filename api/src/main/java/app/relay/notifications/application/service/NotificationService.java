package app.relay.notifications.application.service;

import com.fasterxml.jackson.databind.JsonNode;

public interface NotificationService {
  Object studio();

  Object recipients(String appId, String query, int page);

  Object configure(JsonNode input);

  Object save(JsonNode input);

  Object channel(String bearer, String id, JsonNode input);

  Object template(String bearer, String id, JsonNode input);

  Object preview(String bearer, JsonNode input);

  Object publish(String bearer, JsonNode input);

  Object receipt(String bearer, long id);
}
