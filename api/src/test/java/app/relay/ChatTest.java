package app.relay;

import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:chat", "relay.events="})
class ChatTest {
    @Autowired Chat chat;

    private Chat.ThreadView thread(String me, String peer) {
        return chat.inbox(me).threads().stream().filter(t -> t.peer().equals(peer)).findFirst().orElseThrow();
    }

    @Test
    void consentAndLossOfAccess() {
        var msg = new Chat.Submission(UUID.randomUUID(), "hello");
        chat.change("noah", "iris", "request");
        assertThrows(ResponseStatusException.class, () -> chat.send("noah", "iris", msg));
        assertThrows(ResponseStatusException.class, () -> chat.change("noah", "iris", "accept"));
        chat.change("iris", "noah", "accept");
        chat.send("noah", "iris", msg);
        chat.change("iris", "noah", "block");
        assertThrows(ResponseStatusException.class, () -> chat.change("noah", "iris", "request"));
        chat.change("iris", "noah", "unblock");
        assertThrows(ResponseStatusException.class, () -> chat.send("noah", "iris", new Chat.Submission(UUID.randomUUID(), "new")));
        assertEquals(1, thread("iris", "noah").messages().size());
    }

    @Test
    void concurrentRetryAndDeliberateRepeat() throws Exception {
        var msg = new Chat.Submission(UUID.randomUUID(), "same");
        int before = thread("alex", "maya").messages().size();
        try (var pool = Executors.newFixedThreadPool(4)) {
            var work = IntStream.range(0, 4).mapToObj(i -> pool.submit(() -> chat.send("alex", "maya", msg))).toList();
            for (var future : work) future.get();
        }
        chat.send("alex", "maya", new Chat.Submission(UUID.randomUUID(), "same"));
        var messages = thread("maya", "alex").messages();
        assertEquals(before + 2, messages.size());
        long latest = messages.getLast().id();
        chat.read("maya", "alex", latest);
        chat.read("maya", "alex", messages.getFirst().id());
        assertEquals(latest, thread("maya", "alex").seen());
        assertEquals(0, thread("alex", "maya").seen());
        assertThrows(ResponseStatusException.class, () -> chat.read("leo", "alex", latest));
    }

    @Test
    void graphemeBoundaries() {
        String text = "👨‍👩‍👧‍👦".repeat(4000);
        chat.send("leo", "alex", new Chat.Submission(UUID.randomUUID(), text));
        for (String invalid : new String[]{"  ", text + "a"}) {
            assertThrows(ResponseStatusException.class, () ->
                chat.send("leo", "alex", new Chat.Submission(UUID.randomUUID(), invalid)));
        }
    }
}
