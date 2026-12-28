package app.relay.access.infrastructure;

import static app.relay.shared.domain.Keys.hash;

import app.relay.access.domain.SessionCookie;
import jakarta.servlet.http.Cookie;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Component
public class HttpSessionCookie implements SessionCookie {
  @Value("${relay.secure}")
  private boolean secure;

  @Override
  public String token() {
    var attrs = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
    var cookies = attrs.getRequest().getCookies();
    if (cookies != null)
      for (Cookie c : cookies) if (c.getName().equals("relay_session")) return hash(c.getValue());
    return "";
  }

  @Override
  public void cookie(String value) {
    var attrs = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
    var c =
        ResponseCookie.from("relay_session", value)
            .httpOnly(true)
            .sameSite("Strict")
            .secure(secure)
            .path("/api")
            .maxAge(value.isEmpty() ? 0 : 30 * 86400)
            .build();
    Objects.requireNonNull(attrs.getResponse()).addHeader("Set-Cookie", c.toString());
  }
}
