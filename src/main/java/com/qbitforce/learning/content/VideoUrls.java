package com.qbitforce.learning.content;

import com.qbitforce.learning.config.ApiException;
import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Accepts only known video hosts and rebuilds the address from the provider and id. */
public final class VideoUrls {

  private static final Pattern YOUTUBE_ID = Pattern.compile("^[A-Za-z0-9_-]{11}$");
  private static final Pattern YOUTUBE_PATH =
      Pattern.compile("^/(?:shorts|embed|live)/([A-Za-z0-9_-]{11})/?$");
  private static final Pattern YOUTUBE_SHORT_LINK = Pattern.compile("^/([A-Za-z0-9_-]{11})/?$");
  private static final Pattern VIMEO_PATH = Pattern.compile("^(?:/video)?/([0-9]{6,12})/?$");
  private static final Pattern THUMBNAIL =
      Pattern.compile(
          "^(?:/api/media/[0-9]+|https://(?:i\\.ytimg\\.com|i\\.vimeocdn\\.com)/\\S+)$");
  private static final Set<String> YOUTUBE_HOSTS =
      Set.of("youtube.com", "m.youtube.com", "youtube-nocookie.com");

  private VideoUrls() {}

  public record Parsed(String url, String provider, String videoId) {}

  public static Parsed parse(String raw) {
    String value = raw == null ? "" : raw.trim();
    URI uri;
    try {
      uri = URI.create(value);
    } catch (IllegalArgumentException exception) {
      throw invalid();
    }
    if (!"https".equalsIgnoreCase(uri.getScheme())
        || uri.getHost() == null
        || (uri.getPort() != -1 && uri.getPort() != 443)) {
      throw invalid();
    }
    String host = uri.getHost().toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
    String path = uri.getPath() == null ? "" : uri.getPath();
    if (YOUTUBE_HOSTS.contains(host)) {
      String id = path.equals("/watch") ? query(uri, "v") : match(YOUTUBE_PATH, path);
      if (id != null && YOUTUBE_ID.matcher(id).matches()) {
        return youtube(id);
      }
    }
    if (host.equals("youtu.be")) {
      String id = match(YOUTUBE_SHORT_LINK, path);
      if (id != null) {
        return youtube(id);
      }
    }
    if (host.equals("vimeo.com") || host.equals("player.vimeo.com")) {
      String id = match(VIMEO_PATH, path);
      if (id != null) {
        return new Parsed("https://vimeo.com/" + id, "VIMEO", id);
      }
    }
    if (path.toLowerCase(Locale.ROOT).endsWith(".mp4")) {
      return new Parsed(value, "MP4", null);
    }
    throw invalid();
  }

  /** A thumbnail is an uploaded file or an image from the two video hosts. */
  public static String thumbnail(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String trimmed = value.trim();
    if (!THUMBNAIL.matcher(trimmed).matches()) {
      throw new ApiException(
          400, "Thumbnail must be an uploaded image or a YouTube or Vimeo image", "VALIDATION");
    }
    return trimmed;
  }

  private static Parsed youtube(String id) {
    return new Parsed("https://www.youtube.com/watch?v=" + id, "YOUTUBE", id);
  }

  private static String match(Pattern pattern, String path) {
    Matcher matcher = pattern.matcher(path);
    return matcher.matches() ? matcher.group(1) : null;
  }

  private static String query(URI uri, String name) {
    String raw = uri.getRawQuery();
    if (raw == null) {
      return null;
    }
    for (String pair : raw.split("&")) {
      int eq = pair.indexOf('=');
      if (eq > 0 && pair.substring(0, eq).equals(name)) {
        return pair.substring(eq + 1);
      }
    }
    return null;
  }

  private static ApiException invalid() {
    return new ApiException(
        400, "Video URL must be an https YouTube, Vimeo, or MP4 link", "VALIDATION");
  }
}
