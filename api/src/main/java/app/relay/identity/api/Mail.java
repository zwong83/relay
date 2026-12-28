package app.relay.identity.api;

public interface Mail {
  String support();

  String reviewer();

  String invites();

  void send(String to, String subject, String text);
}
