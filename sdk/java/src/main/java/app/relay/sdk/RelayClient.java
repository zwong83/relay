package app.relay.sdk;

import app.relay.sdk.outbox.RelayOutbox;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;

/** Thread-safe client. Build one per Relay application and reuse it. */
public final class RelayClient implements AutoCloseable {
  private final RelayHttp http;
  private final Notifications notifications;
  private final RelayOutbox outbox;
  private final Channels channels = new Channels();
  private final Templates templates = new Templates();

  private RelayClient(Builder b) {
    http = new RelayHttp(b.baseUrl, b.token, b.connectTimeout, b.requestTimeout, b.maxRetries);
    notifications = new Notifications(http);
    outbox = b.database == null ? null : new RelayOutbox(b.database, b.application, this, b.lease);
  }

  public static Builder builder() {
    return new Builder();
  }

  public Notifications notifications() {
    return notifications;
  }

  /** Returns this client's configured outbox. Call initializeSchema and start explicitly. */
  public RelayOutbox outbox() {
    if (outbox == null) {
      throw new IllegalStateException(
          "Enable the outbox with builder.outbox(dataSource, application).");
    }
    return outbox;
  }

  /** Stops the optional worker. The application owns its data source. */
  @Override
  public void close() {
    if (outbox != null) outbox.close();
  }

  public Channels channels() {
    return channels;
  }

  public Templates templates() {
    return templates;
  }

  public static final class Builder {
    private String baseUrl, token;
    private Duration connectTimeout = Duration.ofSeconds(5);
    private Duration requestTimeout = Duration.ofSeconds(15);
    private int maxRetries = 2;
    private DataSource database;
    private String application;
    private Duration lease;

    private Builder() {}

    /** The deployment root, such as https://relay.example.com. */
    public Builder baseUrl(String url) {
      baseUrl = url;
      return this;
    }

    /** The raw application token without the Bearer prefix. */
    public Builder token(String value) {
      token = value;
      return this;
    }

    public Builder connectTimeout(Duration value) {
      connectTimeout = value;
      return this;
    }

    public Builder requestTimeout(Duration value) {
      requestTimeout = value;
      return this;
    }

    /** Extra attempts for sends and receipt lookups. Set to zero to disable. */
    public Builder maxRetries(int count) {
      maxRetries = count;
      return this;
    }

    /** Enable persistent delivery without starting a worker or opening a database connection. */
    public Builder outbox(DataSource database, String application) {
      return outbox(database, application, Duration.ofMinutes(2));
    }

    /** Use a lease longer than the HTTP timeout plus database write time. */
    public Builder outbox(DataSource database, String application, Duration lease) {
      this.database = Objects.requireNonNull(database, "database");
      this.application = application;
      this.lease = Objects.requireNonNull(lease, "lease");
      return this;
    }

    public RelayClient build() {
      return new RelayClient(this);
    }
  }

  private String write(String resource, String id, Map<String, ?> body) {
    if (id != null && !id.matches("[a-zA-Z0-9_-]+"))
      throw new IllegalArgumentException("Invalid resource ID.");
    String path = id == null ? resource : resource + "/" + id;
    return RelayHttp.text(
        http.request(id == null ? "POST" : "PATCH", path, RelayJson.encode(body), false), "id");
  }

  public final class Channels {
    private Channels() {}

    public String create(String name) {
      return create(name, null, null);
    }

    public String create(String name, String description, String avatar) {
      return save(null, Notification.requireText(name, "name"), description, avatar);
    }

    /** Null keeps the current field. Empty description or avatar clears it. */
    public String update(String channelId, String name, String description, String avatar) {
      return save(Notification.requireText(channelId, "channelId"), name, description, avatar);
    }

    private String save(String id, String name, String description, String avatar) {
      var body = new LinkedHashMap<String, String>();
      if (name != null) body.put("name", name);
      if (description != null) body.put("description", description);
      if (avatar != null) body.put("avatar", avatar);
      return write("channels", id, body);
    }
  }

  public final class Templates {
    private Templates() {}

    public String create(String channelId, String name, Map<String, ?> layout) {
      return save(null, channelId, name, layout);
    }

    public String update(String templateId, String channelId, String name, Map<String, ?> layout) {
      return save(Notification.requireText(templateId, "templateId"), channelId, name, layout);
    }

    private String save(String id, String channelId, String name, Map<String, ?> layout) {
      var body = new LinkedHashMap<String, Object>(Notification.checkedLayout(layout));
      body.put("channelId", Notification.requireText(channelId, "channelId"));
      body.put("name", Notification.requireText(name, "name"));
      return write("templates", id, body);
    }
  }
}
