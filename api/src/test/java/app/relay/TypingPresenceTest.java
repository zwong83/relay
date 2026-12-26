package app.relay;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class TypingPresenceTest {
  @Test
  void expiresWithoutPersistingAndSeparatesTabsAndConversations() {
    Store store = mock(Store.class);
    var now = new AtomicLong(100);
    when(store.now()).thenAnswer(ignored -> now.get());
    var presence = new TypingPresence(store);
    var first = new TypingPresence.Key("a:b", "session-one", UUID.randomUUID());
    var otherTab = new TypingPresence.Key("a:b", "session-one", UUID.randomUUID());
    presence.update(first, "a", 0, true);
    presence.update(otherTab, "a", 0, true);
    assertEquals(2, presence.current("a:b").size());
    assertTrue(presence.current("a:c").isEmpty());
    presence.update(first, "a", 0, false);
    assertEquals(1, presence.current("a:b").size());
    now.set(4099);
    assertFalse(presence.current("a:b").isEmpty());
    now.set(4100);
    assertTrue(presence.current("a:b").isEmpty());
    presence.sweep();
  }
}
