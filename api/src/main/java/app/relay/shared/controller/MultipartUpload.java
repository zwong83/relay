package app.relay.shared.controller;

import app.relay.shared.application.Upload;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.web.multipart.MultipartFile;

public record MultipartUpload(MultipartFile file) implements Upload {
  @Override
  public String name() {
    return file.getOriginalFilename();
  }

  @Override
  public String contentType() {
    return file.getContentType();
  }

  @Override
  public long size() {
    return file.getSize();
  }

  @Override
  public byte[] bytes() throws IOException {
    return file.getBytes();
  }

  @Override
  public InputStream stream() throws IOException {
    return file.getInputStream();
  }
}
