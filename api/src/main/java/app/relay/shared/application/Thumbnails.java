package app.relay.shared.application;

import static app.relay.shared.domain.Rules.check;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;
import javax.imageio.ImageIO;

public final class Thumbnails {
  private Thumbnails() {}

  public static String thumbnail(Upload file) throws IOException {
    check(file.size() <= 1024 * 1024, "Choose an image smaller than 1 MB.");
    try (var stream = ImageIO.createImageInputStream(file.stream())) {
      var formats = ImageIO.getImageReaders(stream);
      check(formats.hasNext(), "Choose a PNG or JPEG image.");
      var reader = formats.next();
      try {
        reader.setInput(stream);
        check(
            Set.of("JPEG", "PNG").contains(reader.getFormatName().toUpperCase(Locale.ROOT))
                && reader.getWidth(0) <= 4096
                && reader.getHeight(0) <= 4096,
            "Choose a smaller PNG or JPEG.");
        var image = reader.read(0);
        var thumb = new BufferedImage(96, 96, BufferedImage.TYPE_INT_RGB);
        var g = thumb.createGraphics();
        int side = Math.min(image.getWidth(), image.getHeight());
        int x = (image.getWidth() - side) / 2, y = (image.getHeight() - side) / 2;
        g.drawImage(image, 0, 0, 96, 96, x, y, x + side, y + side, null);
        g.dispose();
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(thumb, "jpg", bytes);
        return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
      } finally {
        reader.dispose();
      }
    }
  }
}
