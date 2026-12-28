package app.relay.shared.application;

import java.io.IOException;
import java.io.InputStream;

public interface Upload {
  String name();

  String contentType();

  long size();

  byte[] bytes() throws IOException;

  InputStream stream() throws IOException;
}
