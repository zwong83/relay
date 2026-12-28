package app.relay.operations.application.service.impl;

import static app.relay.shared.domain.Rules.DAY;

import app.relay.access.application.service.AccessService;
import app.relay.operations.api.Metrics;
import app.relay.operations.application.service.OperationsService;
import app.relay.operations.domain.repository.OperationsRepository;
import java.time.Clock;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OperationsServiceImpl implements OperationsService {
  private final OperationsRepository repository;
  private final Clock clock;
  private final Metrics observations;
  private final AccessService access;

  public OperationsServiceImpl(
      OperationsRepository repository, Clock clock, Metrics observations, AccessService access) {
    this.repository = repository;
    this.clock = clock;
    this.observations = observations;
    this.access = access;
  }

  @Transactional
  @Override
  public Object summary() {
    access.admin();
    var stats = observations.snapshot();
    long end = clock.millis() - 7 * DAY, start = end - 7 * DAY;
    var cohort = repository.activation(start, end);
    var replies = repository.replies(start, end);
    return Map.of(
        "operations",
        stats,
        "cohort",
        cohort,
        "direct",
        replies,
        "start",
        start,
        "end",
        end,
        "overdue",
        repository.overdue(clock.millis()));
  }
}
