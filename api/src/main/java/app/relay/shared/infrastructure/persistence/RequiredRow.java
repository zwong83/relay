package app.relay.shared.infrastructure.persistence;

import app.relay.shared.domain.exception.UnavailableException;
import java.util.List;

public final class RequiredRow {
  private RequiredRow() {}

  public static <T> T single(List<T> rows) {
    if (rows.size() != 1) throw new UnavailableException();
    return rows.getFirst();
  }
}
