package app.relay.access.application.service;

public interface AccessService {
  String token();

  void cookie(String value);

  void log(String actor, String action, String subject, boolean auth);

  String session(boolean restricted);

  String me();

  void lockPeople(String... people);

  boolean isReviewer(String handle);

  String admin();

  void revoke(String handle);

  boolean isActive(String handle);

  void active(String handle);

  boolean blocked(String a, String b);

  boolean connected(String a, String b);
}
