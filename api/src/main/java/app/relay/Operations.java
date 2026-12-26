package app.relay;

import static app.relay.Store.DAY;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.filter.OncePerRequestFilter;

// Keep bounded latency buckets. Never capture request bodies, query strings, IDs or credentials.
@Component
class Observations extends OncePerRequestFilter {
  final Map<String, Sample> samples = new ConcurrentHashMap<>();

  static class Sample {
    final long[] thresholds = {50, 100, 250, 500, 1000, 2000, 5000, 10000};
    final LongAdder errors = new LongAdder();
    final LongAdder[] counts =
        Arrays.stream(thresholds).mapToObj(x -> new LongAdder()).toArray(LongAdder[]::new);
    final LongAdder total = new LongAdder();

    void add(int status, long ms) {
      if (status >= 400) {
        errors.increment();
        return;
      }
      for (int i = 0; i < thresholds.length; i++) if (ms <= thresholds[i]) counts[i].increment();
      total.increment();
    }

    Object snapshot() {
      long n = total.sum();
      String bound = n == 0 ? "No samples" : "> 10 s";
      for (int i = 0; n > 0 && i < counts.length; i++)
        if (counts[i].sum() >= n * .95) {
          bound = "≤ " + thresholds[i] + " ms";
          break;
        }
      return Map.of("success", n, "failures", errors.sum(), "p95", bound);
    }
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws IOException, ServletException {
    String path = req.getRequestURI();
    String op =
        switch (path) {
          case "/api/auth/login" -> "Sign in";
          case "/api/inbox" -> "Inbox";
          case "/api/groups" -> "Group creation";
          case "/api/contacts" -> "Lookup";
          default ->
              path.startsWith("/api/threads/")
                  ? (path.endsWith("/messages")
                      ? "Send"
                      : req.getMethod().equals("GET") ? "History" : null)
                  : null;
        };
    long start = System.nanoTime();
    boolean done = false;
    try {
      chain.doFilter(req, res);
      done = true;
    } finally {
      if (op != null)
        samples
            .computeIfAbsent(op, k -> new Sample())
            .add(done ? res.getStatus() : 500, (System.nanoTime() - start) / 1000000);
    }
  }
}

@RestController
class Operations {
  private final Observations observations;
  private final Store s;

  Operations(Observations observations, Store s) {
    this.observations = observations;
    this.s = s;
  }

  @GetMapping("/api/operations")
  @Transactional
  Object summary() {
    s.admin();
    var stats = new TreeMap<String, Object>();
    observations.samples.forEach((key, value) -> stats.put(key, value.snapshot()));
    long end = s.now() - 7 * DAY, start = end - 7 * DAY;
    var cohort =
        s.one(
            """
            select count(*) as eligible,count(case when exists(
              select 1 from posts p where p.author=a.handle and p.sent_at<a.created+604800000
                and p.channel like '%:%') then 1 end) as activated
            from accounts a where not a.deleted and a.created>=? and a.created<?
              and not a.reviewer and a.email not like '%@relay.test'
            """,
            start, end);
    var replies =
        s.one(
            """
select count(*) as threads,count(case when exists(
    select 1 from posts p where p.channel=f.channel and p.author<>f.author
        and p.sent_at<f.sent_at+604800000) then 1 end) as replied
from posts f join accounts a on a.handle=f.author
where f.sent_at>=? and f.sent_at<? and f.channel like '%:%'
  and not a.reviewer and a.email not like '%@relay.test'
  and not exists(select 1 from posts earlier where earlier.channel=f.channel and earlier.id<f.id)
""",
            start, end);
    return Map.of(
        "operations",
        stats,
        "cohort",
        cohort,
        "direct",
        replies,
        "start",
        start,
        "end",
        end,
        "overdue",
        s.db.queryForObject(
            "select count(*) from tickets where responded is null and due_at<?",
            Long.class,
            s.now()));
  }
}
