package app.relay.identity.api;

public interface CredentialVerifier {
  void verify(String me, String raw);
}
