package si.fri.rso.auctions.catalog.photos;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/** Image formats sellers may upload, recognized by their first bytes: the request's Content-Type is only a claim. */
public enum PhotoType {
  JPEG("image/jpeg"),
  PNG("image/png"),
  WEBP("image/webp");

  private static final byte[] JPEG_START = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
  private static final byte[] PNG_START = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

  private final String mediaType;

  PhotoType(String mediaType) {
    this.mediaType = mediaType;
  }

  public String mediaType() {
    return mediaType;
  }

  public static Optional<PhotoType> of(byte[] content) {
    if (startsWith(content, 0, JPEG_START)) {
      return Optional.of(JPEG);
    }
    if (startsWith(content, 0, PNG_START)) {
      return Optional.of(PNG);
    }
    // RIFF <4 bytes of length> WEBP
    if (startsWith(content, 0, ascii("RIFF")) && startsWith(content, 8, ascii("WEBP"))) {
      return Optional.of(WEBP);
    }
    return Optional.empty();
  }

  private static byte[] ascii(String text) {
    return text.getBytes(StandardCharsets.US_ASCII);
  }

  private static boolean startsWith(byte[] content, int offset, byte[] start) {
    if (content.length < offset + start.length) {
      return false;
    }
    for (int i = 0; i < start.length; i++) {
      if (content[offset + i] != start[i]) {
        return false;
      }
    }
    return true;
  }
}
