package com.qbitforce.learning.media;

import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.AppProperties;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.tika.Tika;
import org.springframework.stereotype.Component;

@Component
public class MediaKinds {

  private static final Tika TIKA = new Tika();
  private static final Map<String, Set<String>> EXT =
      Map.of(
          "VIDEO", Set.of("mp4", "webm", "mov"),
          "IMAGE", Set.of("jpg", "jpeg", "png", "webp", "gif"),
          "FILE", Set.of("pdf", "csv", "txt", "json", "py", "ipynb", "zip", "s1p", "s2p"));
  private static final Map<String, Set<String>> MIME =
      Map.of(
          "VIDEO",
          Set.of("video/mp4", "video/webm", "video/quicktime"),
          "IMAGE",
          Set.of("image/jpeg", "image/png", "image/webp", "image/gif"),
          "FILE",
          Set.of(
              "application/pdf",
              "text/csv",
              "text/plain",
              "application/json",
              "text/x-python",
              "application/x-ipynb+json",
              "application/zip",
              "application/x-zip-compressed",
              "application/octet-stream"));

  private final AppProperties.Media limits;

  public MediaKinds(AppProperties properties) {
    this.limits = properties.media();
  }

  public long maxBytes(String kind) {
    return switch (kind) {
      case "VIDEO" -> limits.videoMaxBytes();
      case "IMAGE" -> limits.imageMaxBytes();
      case "FILE" -> limits.fileMaxBytes();
      default -> throw bad("Unknown media kind");
    };
  }

  public void validateInit(String kind, String fileName, long size, String contentType) {
    if (!EXT.containsKey(kind)) {
      throw bad("Kind must be VIDEO, IMAGE, or FILE");
    }
    if (size <= 0 || size > maxBytes(kind)) {
      throw bad("File size is outside the allowed limit for " + kind);
    }
    String ext = extension(fileName);
    if (!EXT.get(kind).contains(ext)) {
      throw bad("File type is not allowed for " + kind);
    }
    if ("IMAGE".equals(kind) && "svg".equals(ext)) {
      throw bad("SVG uploads are not allowed");
    }
    if (contentType != null && !contentType.isBlank()) {
      String mime = contentType.toLowerCase(Locale.ROOT).split(";")[0].trim();
      if (!MIME.get(kind).contains(mime) && !"application/octet-stream".equals(mime)) {
        // declared type is advisory; magic bytes decide at complete
      }
    }
  }

  public String detectMime(byte[] head, String fileName) {
    try {
      return TIKA.detect(head, fileName);
    } catch (Exception exception) {
      throw bad("File type could not be detected");
    }
  }

  public void assertMagic(String kind, String detectedMime, String fileName) {
    String mime = detectedMime == null ? "" : detectedMime.toLowerCase(Locale.ROOT);
    String ext = extension(fileName);
    boolean ok =
        switch (kind) {
          case "VIDEO" ->
              mime.startsWith("video/")
                  || (mime.equals("application/mp4") && Set.of("mp4", "mov").contains(ext));
          case "IMAGE" -> mime.startsWith("image/") && !mime.contains("svg");
          case "FILE" ->
              EXT.get("FILE").contains(ext)
                  && (MIME.get("FILE").contains(mime)
                      || mime.startsWith("text/")
                      || mime.equals("application/octet-stream")
                      || mime.equals("application/zip"));
          default -> false;
        };
    if (!ok) {
      throw bad("File content does not match the declared type");
    }
  }

  public static String extension(String fileName) {
    if (fileName == null) {
      return "";
    }
    String name = fileName.replace('\\', '/');
    int slash = name.lastIndexOf('/');
    if (slash >= 0) {
      name = name.substring(slash + 1);
    }
    int dot = name.lastIndexOf('.');
    return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }

  public static String safeName(String originalName) {
    String name = originalName == null ? "file" : originalName.replace('\\', '/');
    int slash = name.lastIndexOf('/');
    if (slash >= 0) {
      name = name.substring(slash + 1);
    }
    name = name.replaceAll("[^A-Za-z0-9._-]", "");
    if (name.isBlank()) {
      return "file";
    }
    return name.length() > 200 ? name.substring(0, 200) : name;
  }

  private static ApiException bad(String message) {
    return new ApiException(400, message, "VALIDATION");
  }
}
