package app.relay.shared.controller;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
class Guard extends OncePerRequestFilter {
  record Attempts(long minute, int count) {}

  private final Map<String, Attempts> counters = new ConcurrentHashMap<>();

  @Override
  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws IOException, ServletException {
    res.setHeader("Cache-Control", "no-store");
    res.setHeader("X-Content-Type-Options", "nosniff");
    res.setHeader("Referrer-Policy", "no-referrer");
    if (req.getRequestURI().startsWith("/api/")) {
      boolean publisher = req.getRequestURI().startsWith("/api/v1/");
      if ((!publisher && !"1".equals(req.getHeader("X-Relay")))
          || "cross-site".equals(req.getHeader("Sec-Fetch-Site"))) {
        res.sendError(403);
        return;
      }
      if ((publisher || req.getRequestURI().startsWith("/api/notification-studio"))
          && !req.getMethod().equals("GET")) {
        if (req.getContentLengthLong() < 0 || req.getContentLengthLong() > 256000) {
          res.sendError(req.getContentLengthLong() < 0 ? 411 : 413);
          return;
        }
      }
      if (publisher
          || (req.getRequestURI().startsWith("/api/auth/") && req.getMethod().equals("POST"))) {
        long minute = System.currentTimeMillis() / 60000;
        if (counters.size() > 4096) counters.values().removeIf(a -> a.minute() < minute);
        String key = req.getRemoteAddr() + (publisher ? "/api/v1" : req.getRequestURI());
        var hits =
            counters.compute(
                key,
                (k, a) ->
                    new Attempts(minute, a == null || a.minute() != minute ? 1 : a.count() + 1));
        if (hits.count() > (publisher ? 300 : 30)) {
          res.sendError(429);
          return;
        }
      }
    }
    chain.doFilter(req, res);
  }
}
