package app.relay.operations.domain.repository;

import java.util.Map;

public interface OperationsRepository {

  Map<String, Object> activation(long start, long end);

  Map<String, Object> replies(long start, long end);

  long overdue(long now);
}
