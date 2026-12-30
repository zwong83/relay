package app.relay.notifications.domain;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ApplicationIdTest {
  @Test
  void usesLowercaseBase36AndNeverTruncatesSequenceDigits() {
    assertEquals("hr-system-0000sg", ApplicationId.generate("HR System", 1024));
    assertEquals("cafe-00000z", ApplicationId.generate(" Café! ", 35));
    assertEquals("hr-000010", ApplicationId.generate("HR", 36));
    assertEquals("app-000001", ApplicationId.generate("通知", 1));
    assertEquals("app-123-000002", ApplicationId.generate("123", 2));
    assertEquals("x".repeat(28) + "-1000000", ApplicationId.generate("x".repeat(64), 2176782336L));
    String longest = ApplicationId.generate("abc-".repeat(16), Long.MAX_VALUE);
    assertTrue(ApplicationId.valid(longest));
    assertTrue(longest.endsWith("-" + Long.toString(Long.MAX_VALUE, 36)));
  }
}
