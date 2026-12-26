package app.relay;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;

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
      if (!"1".equals(req.getHeader("X-Relay"))
          || "cross-site".equals(req.getHeader("Sec-Fetch-Site"))) {
        res.sendError(403);
        return;
      }
      if (req.getRequestURI().startsWith("/api/auth/") && req.getMethod().equals("POST")) {
        long minute = System.currentTimeMillis() / 60000;
        if (counters.size() > 4096) counters.values().removeIf(a -> a.minute() < minute);
        String key = req.getRemoteAddr() + req.getRequestURI();
        var hits =
            counters.compute(
                key,
                (k, a) ->
                    new Attempts(minute, a == null || a.minute() != minute ? 1 : a.count() + 1));
        if (hits.count() > 30) {
          res.sendError(429);
          return;
        }
      }
    }
    chain.doFilter(req, res);
  }
}

@RestControllerAdvice
class Errors {
  @ExceptionHandler(ResponseStatusException.class)
  Map<String, String> rejected(ResponseStatusException e, HttpServletResponse res) {
    res.setStatus(e.getStatusCode().value());
    return Map.of("error", Objects.requireNonNullElse(e.getReason(), "Unavailable."));
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  @ResponseStatus(org.springframework.http.HttpStatus.CONFLICT)
  Map<String, String> duplicate() {
    return Map.of("error", "Already in use or changed. Check the details and try again.");
  }

  @ExceptionHandler(MailException.class)
  @ResponseStatus(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE)
  Map<String, String> mail() {
    return Map.of("error", "Email unavailable. Try again or contact support.");
  }
}
