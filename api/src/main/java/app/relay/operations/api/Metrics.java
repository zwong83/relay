package app.relay.operations.api;

import java.util.Map;

public interface Metrics {
  Map<String, Object> snapshot();
}
