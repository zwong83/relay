package app.relay.groups.application.service;

import app.relay.groups.api.GroupAccess;
import app.relay.shared.application.Upload;
import java.io.IOException;
import java.util.Map;

public interface GroupService extends GroupAccess {
  Object create(Map<String, String> fields);

  void picture(String id, Upload file) throws IOException;

  Object share(String id);

  Object preview(String key);

  Object enter(String key);

  void act(String id, String action, Map<String, String> fields);
}
