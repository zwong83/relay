package app.relay.contacts.domain.repository;

import java.util.List;
import java.util.Map;

public interface ContactRepository {

  boolean hasBlock(String holder, String peer);

  Map<String, Object> profile(String handle);

  List<Map<String, Object>> findLink(String first, String second);

  int connectionCount(String handle);

  boolean hasLink(String first, String second);

  int createLink(String first, String second);

  Map<String, Object> lockLink(String first, String second);

  int block(String holder, String peer);

  int unblock(String holder, String peer);

  int changeState(String state, String actor, long changed, String first, String second);

  int removeInvitations(String first, String second);
}
