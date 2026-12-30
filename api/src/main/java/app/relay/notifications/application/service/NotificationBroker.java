package app.relay.notifications.application.service;

import java.util.Map;

public interface NotificationBroker {
  Map<String, Object> connection(String publisher, boolean pending);
}
