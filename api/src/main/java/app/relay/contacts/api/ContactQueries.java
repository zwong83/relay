package app.relay.contacts.api;

import java.util.Map;

public interface ContactQueries {
  String state(String me, String peer, Map<String, Object> link);
}
