package app.relay.operations.infrastructure;

import app.relay.operations.api.Metrics;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

// Keep bounded latency buckets. Never capture request bodies, query strings, IDs or credentials.
@Component
class Observations extends OncePerRequestFilter implements Metrics {
  @Override
  public Map<String, Object> snapshot() {
    var stats = new TreeMap<String, Object>();
    samples.forEach((key, value) -> stats.put(key, value.snapshot()));
    return stats;
  }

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
