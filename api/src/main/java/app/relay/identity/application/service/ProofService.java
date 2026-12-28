package app.relay.identity.application.service;

public interface ProofService {
  void proof(String purpose, String email, String holder);

  void confirm(String purpose, String email, String holder, String code);
}
