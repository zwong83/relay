package app.relay;

import java.time.Clock;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import static app.relay.LiveUpdates.Changed;

// Local sandbox only. The browser chooses a fictional identity per tab.
@RestController
@RequestMapping("/api")
class Chat {
    private final JdbcTemplate db;
    private final Clock clock;
    private final LiveUpdates live;
    private final ApplicationEventPublisher events;
    private static final Pattern CHARACTER = Pattern.compile("\\X");

    Chat(JdbcTemplate db, Clock clock, LiveUpdates live, ApplicationEventPublisher events) {
        this.db = db;
        this.clock = clock;
        this.live = live;
        this.events = events;
    }

    record Pair(String a, String b, String status, String actor, long changed) {
        String view(String me, long now) {
            long age = now - changed;
            boolean mine = me.equals(actor);
            return switch (status) {
                case "pending" -> age >= Duration.ofDays(30).toMillis() ? "none" : mine ? "sent" : "received";
                case "declined" -> !mine && age < Duration.ofDays(7).toMillis() ? "cooldown" : "none";
                case "blocked" -> mine ? "blocked" : "none";
                default -> status;
            };
        }
    }
    record Entry(long id, String author, UUID requestId, String body, long time) {}
    record ThreadView(String peer, String state, long seen, List<Entry> messages) {}
    record Inbox(UUID topic, List<ThreadView> threads) {}
    record Submission(UUID requestId, String body) {}
    record Problem(String error) {}

    @ExceptionHandler(ResponseStatusException.class)
    Problem failure(ResponseStatusException e, jakarta.servlet.http.HttpServletResponse res) {
        res.setStatus(e.getStatusCode().value());
        return new Problem(e.getReason());
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }

    private Pair lock(String me, String peer) {
        String a = me.compareTo(peer) < 0 ? me : peer;
        String b = a.equals(me) ? peer : me;
        var pairs = db.query("select * from pairs where a=? and b=? for update",
            (r, i) -> new Pair(a, b, r.getString("status"), r.getString("actor"), r.getLong("changed_at")), a, b);
        require(!pairs.isEmpty(), "Choose a different demo profile.");
        return pairs.getFirst();
    }

    @GetMapping("/profiles")
    List<DemoProfiles.Profile> profiles() {
        return DemoProfiles.ALL;
    }

    @GetMapping("/inbox")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Inbox inbox(@RequestHeader("X-Demo") String me) {
        require(DemoProfiles.ALL.stream().anyMatch(p -> p.handle().equals(me)), "Unknown profile.");
        var threads = db.query("""
            select p.*, coalesce(s.seen,0) as seen from pairs p
            left join read_positions s on s.reader=? and s.peer=case when p.a=? then p.b else p.a end
            where p.a=? or p.b=?
            """, (r, i) -> {
                var p = new Pair(r.getString("a"), r.getString("b"), r.getString("status"),
                    r.getString("actor"), r.getLong("changed_at"));
                var messages = db.query("select * from messages where a=? and b=? order by id",
                    (row, n) -> new Entry(row.getLong("id"), row.getString("author"),
                        row.getObject("request_id", UUID.class), row.getString("body"), row.getLong("sent_at")),
                    p.a, p.b);
                return new ThreadView(p.a.equals(me) ? p.b : p.a, p.view(me, clock.millis()),
                    r.getLong("seen"), messages);
            }, me, me, me, me);
        return new Inbox(live.topic(me), threads);
    }

    @PostMapping("/contacts/{peer}/{action}")
    @Transactional
    void change(@RequestHeader("X-Demo") String me, @PathVariable String peer, @PathVariable String action) {
        Pair p = lock(me, peer);
        long now = clock.millis();
        String view = p.view(me, now);
        if (action.equals("request") && view.equals("sent")) return;
        if (action.equals("accept") && view.equals("connected")) return;
        String next = switch (action) {
            case "request" -> view.equals("none") && !p.status.equals("blocked") ? "pending" : null;
            case "accept" -> view.equals("received") ? "connected" : null;
            case "decline" -> view.equals("received") ? "declined" : null;
            case "cancel" -> view.equals("sent") ? "none" : null;
            case "remove" -> view.equals("connected") ? "none" : null;
            case "block" -> !p.status.equals("blocked") ? "blocked" : null;
            case "unblock" -> view.equals("blocked") ? "none" : null;
            default -> null;
        };
        require(next != null, "That action is unavailable. Check the latest contact status.");
        db.update("update pairs set status=?, actor=?, changed_at=? where a=? and b=?", next, me, now, p.a, p.b);
        events.publishEvent(new Changed(me, peer));
    }

    @PostMapping("/threads/{peer}/messages")
    @Transactional
    void send(@RequestHeader("X-Demo") String me, @PathVariable String peer, @RequestBody Submission input) {
        require(input.requestId != null && input.body != null && !input.body.isBlank(), "Enter a message.");
        require(CHARACTER.matcher(input.body).results().limit(4001).count() <= 4000, "Use at most 4,000 characters.");
        Pair p = lock(me, peer);
        var previous = db.queryForList("select body from messages where a=? and b=? and author=? and request_id=?",
            String.class, p.a, p.b, me, input.requestId);
        if (!previous.isEmpty()) {
            require(previous.getFirst().equals(input.body), "The original message already has different text.");
            return;
        }
        require(p.status.equals("connected"), "You must be contacts to send messages.");
        db.update("insert into messages(a,b,author,request_id,body,sent_at) values(?,?,?,?,?,?)",
            p.a, p.b, me, input.requestId, input.body, clock.millis());
        events.publishEvent(new Changed(me, peer));
    }

    @PostMapping("/threads/{peer}/read/{id}")
    @Transactional
    void read(@RequestHeader("X-Demo") String me, @PathVariable String peer, @PathVariable long id) {
        Pair p = lock(me, peer);
        require(db.queryForObject("select count(*) from messages where a=? and b=? and id=?",
            Integer.class, p.a, p.b, id) == 1, "Message unavailable.");
        int written = db.update("""
            merge into read_positions r
            using (values (cast(? as varchar),cast(? as varchar),cast(? as bigint))) v(reader,peer,seen)
            on r.reader=v.reader and r.peer=v.peer
            when matched and r.seen < v.seen then update set seen=v.seen
            when not matched then insert (reader,peer,seen) values (v.reader,v.peer,v.seen)
            """, me, peer, id);
        if (written > 0) events.publishEvent(new Changed(me));
    }
}
