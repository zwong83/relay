package app.relay.identity.infrastructure.repository.impl;

import app.relay.identity.domain.repository.ProofRepository;
import app.relay.identity.infrastructure.mapper.ProofMapper;
import org.springframework.stereotype.Repository;

@Repository
public class ProofRepositoryImpl implements ProofRepository {
  private final ProofMapper mapper;

  public ProofRepositoryImpl(ProofMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public int clearProofs(String email, String purpose, String holder) {
    return mapper.clearProofs(email, purpose, holder);
  }

  @Override
  public int insertProof(String token, String purpose, String email, String holder, long expires) {
    return mapper.insertProof(token, purpose, email, holder, expires);
  }

  @Override
  public int consumeProof(String token, String purpose, String email, String holder, long now) {
    return mapper.consumeProof(token, purpose, email, holder, now);
  }
}
