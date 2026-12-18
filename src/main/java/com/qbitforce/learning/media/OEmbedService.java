package com.qbitforce.learning.media;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.content.VideoUrls;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Looks up a video title and thumbnail from YouTube or Vimeo. Only fixed oEmbed hosts are called.
 */
@Service
public class OEmbedService {

  private static final Duration TIMEOUT = Duration.ofSeconds(3);
  private static final int MAX_BYTES = 64 * 1024;

  private final HttpClient client =
      HttpClient.newBuilder()
          .connectTimeout(TIMEOUT)
          .followRedirects(HttpClient.Redirect.NEVER)
          .build();
  private final ObjectMapper json;

  public OEmbedService(ObjectMapper json) {
    this.json = json;
  }

  public Map<String, Object> lookup(String url) {
    VideoUrls.Parsed video = VideoUrls.parse(url);
    String endpoint =
        switch (video.provider()) {
          case "YOUTUBE" -> "https://www.youtube.com/oembed?format=json&url=" + encode(video.url());
          case "VIMEO" -> "https://vimeo.com/api/oembed.json?url=" + encode(video.url());
          default -> null;
        };
    Map<String, Object> body = new LinkedHashMap<>();
    if (endpoint == null) {
      return body;
    }
    try {
      HttpResponse<InputStream> response =
          client.send(
              HttpRequest.newBuilder(URI.create(endpoint)).timeout(TIMEOUT).GET().build(),
              HttpResponse.BodyHandlers.ofInputStream());
      try (InputStream stream = response.body()) {
        if (response.statusCode() != 200) {
          throw unavailable();
        }
        JsonNode node = json.readTree(stream.readNBytes(MAX_BYTES));
        String title = node.path("title").asText("");
        if (!title.isBlank()) {
          body.put("title", title.length() > 200 ? title.substring(0, 200) : title);
        }
        try {
          String thumbnail = VideoUrls.thumbnail(node.path("thumbnail_url").asText(""));
          if (thumbnail != null) {
            body.put("thumbnailUrl", thumbnail);
          }
        } catch (ApiException ignored) {
          // A thumbnail from any other host is dropped.
        }
      }
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw unavailable();
    } catch (IOException exception) {
      throw unavailable();
    }
    return body;
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  private static ApiException unavailable() {
    return new ApiException(502, "The video details could not be loaded", "UPSTREAM");
  }
}
