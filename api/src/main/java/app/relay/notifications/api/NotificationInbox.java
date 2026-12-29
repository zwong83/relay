package app.relay.notifications.api;

import java.util.List;
import java.util.Map;

public interface NotificationInbox {
  List<String> assignments(String me);

  List<Map<String, Object>> inbox(String me);

  List<Map<String, Object>> history(String me, String channel, long before);

  void read(String me, String channel, long id);

  void mute(String me, String channel, boolean muted);

  void pin(String me, String channel, boolean pinned);
}
