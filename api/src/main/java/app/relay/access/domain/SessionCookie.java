package app.relay.access.domain;

public interface SessionCookie {
  String token();

  void cookie(String value);
}
