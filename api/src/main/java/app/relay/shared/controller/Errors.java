package app.relay.shared.controller;

import app.relay.access.domain.SessionRequiredException;
import app.relay.shared.domain.ConflictException;
import app.relay.shared.domain.exception.UnavailableException;
import java.util.Map;
import java.util.Objects;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mail.MailException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
class Errors {
  @ExceptionHandler({ConflictException.class, UnavailableException.class})
  @ResponseStatus(org.springframework.http.HttpStatus.CONFLICT)
  Map<String, String> conflict(RuntimeException error) {
    return Map.of("error", error.getMessage());
  }

  @ExceptionHandler(SessionRequiredException.class)
  @ResponseStatus(org.springframework.http.HttpStatus.UNAUTHORIZED)
  Map<String, String> unauthorized(SessionRequiredException error) {
    return Map.of("error", error.getMessage());
  }

  @ExceptionHandler(ResponseStatusException.class)
  Map<String, String> rejected(
      ResponseStatusException e, jakarta.servlet.http.HttpServletResponse res) {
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
