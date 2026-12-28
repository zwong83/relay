package app.relay.calls.domain.repository;

public interface CallRepository {

  boolean validDevice(String handle, String token, long cutoff, long now);
}
