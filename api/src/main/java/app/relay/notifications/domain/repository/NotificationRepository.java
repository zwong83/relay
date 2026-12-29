package app.relay.notifications.domain.repository;

import java.util.List;
import java.util.Map;

public interface NotificationRepository {
  List<Map<String, Object>> apps(String handle, boolean reviewer);

  List<String> assignments(String handle);

  List<Map<String, Object>> maintainers(String app);

  int addMaintainer(String app, String handle);

  int removeMaintainer(String app, String handle);

  void touchChannel(String id);

  void createApp(String id, String name);

  String lockApp(String id);

  String authenticate(String hash);

  void token(String id, String hash);

  String firstRecipient(String app);

  List<String> existingRecipients(String app, List<String> handles);

  int recipientCount(String app, String query);

  List<Map<String, Object>> recipients(String app, String query, int limit, int offset);

  int removeRecipient(String app, String recipient);

  void grantRecipient(String app, String recipient);

  List<Map<String, Object>> channels(String app);

  Map<String, Object> channel(String app, String id);

  void createChannel(String id, String app, String name, String description, String avatar);

  void updateChannel(String id, String name, String description, String avatar);

  List<String> subscribers(String channel);

  List<Map<String, Object>> templates(String app);

  Map<String, Object> template(String channel, String id);

  void createTemplate(String id, String channel, String name, String layout);

  void updateTemplate(String id, String name, String layout);

  Map<String, Object> prior(String app, String event);

  Map<String, Object> receipt(String app, long id);

  void ensureThread(String channel, String recipient);

  void publish(
      String app,
      String channel,
      String recipient,
      String event,
      String fingerprint,
      long sent,
      String snapshot);

  List<Map<String, Object>> threads(String me);

  List<Map<String, Object>> history(String channel, String me, long before);

  int read(String channel, String me, long id);

  int mute(String channel, String me, boolean muted);

  int pin(String channel, String me, long time);
}
