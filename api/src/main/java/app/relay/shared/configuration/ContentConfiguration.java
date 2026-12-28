package app.relay.shared.configuration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.encrypt.Encryptors;
import org.springframework.security.crypto.encrypt.TextEncryptor;

@Configuration
class ContentConfiguration {
  @Bean
  TextEncryptor content(@Value("${RELAY_CONTENT_KEY}") String key) {
    if (key.length() < 32)
      throw new IllegalArgumentException("A persistent content key is required.");
    return Encryptors.delux(key, "b579fcf730a141c5955ef0790264c511");
  }
}
