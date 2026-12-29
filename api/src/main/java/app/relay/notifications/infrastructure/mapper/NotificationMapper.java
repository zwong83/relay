package app.relay.notifications.infrastructure.mapper;

import app.relay.notifications.domain.repository.NotificationRepository;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface NotificationMapper extends NotificationRepository {
  @Override
  List<Map<String, Object>> apps(
      @Param("handle") String handle, @Param("reviewer") boolean reviewer);

  @Override
  List<String> assignments(@Param("handle") String handle);

  @Override
  List<Map<String, Object>> maintainers(@Param("app") String app);

  @Override
  int addMaintainer(@Param("app") String app, @Param("handle") String handle);

  @Override
  int removeMaintainer(@Param("app") String app, @Param("handle") String handle);

  @Override
  void touchChannel(@Param("id") String id);

  @Override
  void createApp(@Param("id") String id, @Param("name") String name);

  @Override
  String lockApp(@Param("id") String id);

  @Override
  String authenticate(@Param("hash") String hash);

  @Override
  void token(@Param("id") String id, @Param("hash") String hash);

  @Override
  String firstRecipient(@Param("app") String app);

  @Override
  List<String> existingRecipients(@Param("app") String app, @Param("handles") List<String> handles);

  @Override
  int recipientCount(@Param("app") String app, @Param("query") String query);

  @Override
  List<Map<String, Object>> recipients(
      @Param("app") String app,
      @Param("query") String query,
      @Param("limit") int limit,
      @Param("offset") int offset);

  @Override
  int removeRecipient(@Param("app") String app, @Param("recipient") String recipient);

  @Override
  void grantRecipient(@Param("app") String app, @Param("recipient") String recipient);

  @Override
  List<Map<String, Object>> channels(@Param("app") String app);

  @Override
  Map<String, Object> channel(@Param("app") String app, @Param("id") String id);

  @Override
  void createChannel(
      @Param("id") String id,
      @Param("app") String app,
      @Param("name") String name,
      @Param("description") String description,
      @Param("avatar") String avatar);

  @Override
  void updateChannel(
      @Param("id") String id,
      @Param("name") String name,
      @Param("description") String description,
      @Param("avatar") String avatar);

  @Override
  List<String> subscribers(@Param("channel") String channel);

  @Override
  List<Map<String, Object>> templates(@Param("app") String app);

  @Override
  Map<String, Object> template(@Param("channel") String channel, @Param("id") String id);

  @Override
  void createTemplate(
      @Param("id") String id,
      @Param("channel") String channel,
      @Param("name") String name,
      @Param("layout") String layout);

  @Override
  void updateTemplate(
      @Param("id") String id, @Param("name") String name, @Param("layout") String layout);

  @Override
  Map<String, Object> prior(@Param("app") String app, @Param("event") String event);

  @Override
  Map<String, Object> receipt(@Param("app") String app, @Param("id") long id);

  @Override
  void ensureThread(@Param("channel") String channel, @Param("recipient") String recipient);

  @Override
  void publish(
      @Param("app") String app,
      @Param("channel") String channel,
      @Param("recipient") String recipient,
      @Param("event") String event,
      @Param("fingerprint") String fingerprint,
      @Param("sent") long sent,
      @Param("snapshot") String snapshot);

  @Override
  List<Map<String, Object>> threads(@Param("me") String me);

  @Override
  List<Map<String, Object>> history(
      @Param("channel") String channel, @Param("me") String me, @Param("before") long before);

  @Override
  int read(@Param("channel") String channel, @Param("me") String me, @Param("id") long id);

  @Override
  int mute(@Param("channel") String channel, @Param("me") String me, @Param("muted") boolean muted);

  @Override
  int pin(@Param("channel") String channel, @Param("me") String me, @Param("time") long time);
}
