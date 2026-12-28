package app.relay.identity.domain.repository;

public interface ProofRepository {

  int clearProofs(String email, String purpose, String holder);

  int insertProof(String token, String purpose, String email, String holder, long expires);

  int consumeProof(String token, String purpose, String email, String holder, long now);
}
