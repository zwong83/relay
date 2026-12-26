package app.relay;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@org.springframework.scheduling.annotation.EnableScheduling
@SpringBootApplication
public class Relay {
  public static void main(String[] args) {
    SpringApplication.run(Relay.class, args);
  }

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
