package app.relay;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class DemoProfiles implements ApplicationRunner {
    record Profile(String handle, String name) {}
    static final List<Profile> ALL = List.of(
        new Profile("alex", "Alex Morgan"), new Profile("maya", "Maya Chen"),
        new Profile("leo", "Leo Park"), new Profile("sofia", "Sofia Reyes"),
        new Profile("noah", "Noah Kim"), new Profile("iris", "Iris Tan")
    );

    private final JdbcTemplate db;
    private final Clock clock;

    DemoProfiles(JdbcTemplate db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (db.queryForObject("select count(*) from profiles", Integer.class) > 0) return;
        for (Profile p : ALL) {
            db.update("insert into profiles values (?,?)", p.handle(), p.name());
        }
        for (Profile p : ALL) {
            for (Profile q : ALL) {
                if (p.handle().compareTo(q.handle()) < 0) {
                    db.update("insert into pairs(a,b) values (?,?)", p.handle(), q.handle());
                }
            }
        }
        db.update("update pairs set status='connected' where a='alex' and b in ('maya','leo','sofia')");
        long now = clock.millis();
        seed("sofia", "sofia", now - 7200000, "I saved you a seat for Thursday!");
        seed("leo", "leo", now - 3600000, "Do you still have that bookstore map?");
        seed("maya", "maya", now - 1800000, "Hey Alex! Still up for the photo walk this weekend?");
        seed("maya", "alex", now - 1560000, "Absolutely. I finally got the film back from our last trip.");
        seed("maya", "maya", now - 1200000, "How did the night shots turn out?");
        seed("maya", "alex", now - 900000, "A little grainy, but I love the one with the neon reflections.");
        seed("maya", "alex", now - 880000, "Want to start by the old railway station this time?");
        seed("maya", "maya", now - 300000, "Yes! Let’s meet at the main entrance around 8. We can grab coffee on the way.");
    }

    private void seed(String peer, String sender, long time, String text) {
        db.update("insert into messages(a,b,author,request_id,body,sent_at) values('alex',?,?,?,?,?)",
            peer, sender, UUID.randomUUID(), text, time);
    }
}
