package app.relay.sdk;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;

final class RelayJson {
  // Relay fingerprints request JSON including key order. Sort nested maps as well.
  static final JsonMapper MAPPER =
      JsonMapper.builder()
          .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .build();

  private RelayJson() {}

  static byte[] encode(Object value) {
    try {
      byte[] bytes = MAPPER.writeValueAsBytes(value);
      if (bytes.length > 256_000)
        throw new IllegalArgumentException("Relay requests are limited to 256,000 bytes.");
      return bytes;
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("Cannot serialize Relay request.", e);
    }
  }
}
