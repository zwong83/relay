package app.relay.groups.api;

import java.util.List;

public interface GroupAccess {
  List<String> members(String id);

  boolean member(String id, String who);

  void broadcast(String id, String... extra);

  void transfer(String id, String target);
}
