package app.relay.operations.infrastructure.repository.impl;

import app.relay.operations.domain.repository.OperationsRepository;
import app.relay.operations.infrastructure.mapper.OperationsMapper;
import app.relay.shared.infrastructure.persistence.RequiredRow;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class OperationsRepositoryImpl implements OperationsRepository {
  private final OperationsMapper mapper;

  public OperationsRepositoryImpl(OperationsMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public Map<String, Object> activation(long start, long end) {
    return RequiredRow.single(mapper.activation(start, end));
  }

  @Override
  public Map<String, Object> replies(long start, long end) {
    return RequiredRow.single(mapper.replies(start, end));
  }

  @Override
  public long overdue(long now) {
    return mapper.overdue(now);
  }
}
