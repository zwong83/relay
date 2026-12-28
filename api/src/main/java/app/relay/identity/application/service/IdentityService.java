package app.relay.identity.application.service;

import app.relay.identity.api.CredentialVerifier;
import app.relay.shared.application.Upload;
import java.io.IOException;
import java.util.Map;

public interface IdentityService extends CredentialVerifier {
  Map<String, Object> info();

  void invite(Map<String, String> input);

  void code(Map<String, String> input);

  void register(Map<String, String> input);

  Map<String, Object> login(Map<String, String> input, String agent);

  Object devices();

  void revoke(Map<String, String> input);

  void logout();

  void reset(Map<String, String> input);

  void change(Map<String, String> input);

  void email(Map<String, String> input);

  void profile(Map<String, String> input);

  void status(Map<String, String> input);

  void picture(Upload file) throws IOException;

  Object delete(Map<String, String> input);

  void restore(Map<String, String> input);

  String password(Map<String, String> input);
}
