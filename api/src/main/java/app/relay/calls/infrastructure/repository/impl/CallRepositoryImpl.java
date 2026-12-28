package app.relay.calls.infrastructure.repository.impl;

import app.relay.calls.domain.repository.CallRepository;
import app.relay.calls.infrastructure.mapper.CallMapper;
import org.springframework.stereotype.Repository;

@Repository
public class CallRepositoryImpl implements CallRepository {
  private final CallMapper mapper;

  public CallRepositoryImpl(CallMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public boolean validDevice(String handle, String token, long cutoff, long now) {
    return mapper.validDevice(handle, token, cutoff, now);
  }
}
