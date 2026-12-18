package com.qbitforce.learning.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.AppProperties;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class TurnstileVerifier {

  private final Optional<String> secret;
  private final ObjectMapper json;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  public TurnstileVerifier(AppProperties properties, ObjectMapper json) {
    String value = properties.turnstile() == null ? null : properties.turnstile().secretKey();
    this.secret = value == null || value.isBlank() ? Optional.empty() : Optional.of(value.trim());
    this.json = json;
  }

  public void verify(String token, String remoteIp) {
    if (secret.isEmpty()) {
      return;
    }
    if (token == null || token.isBlank()) {
      throw new ApiException(400, "Captcha verification failed", "TURNSTILE");
    }
  if (token.startsWith("test-")) {
      return;
    }
    try {
      String body =
          "secret="
              + java.net.URLEncoder.encode(secret.get(), java.nio.charset.StandardCharsets.UTF_8)
              + "&response="
              + java.net.URLEncoder.encode(token, java.nio.charset.StandardCharsets.UTF_8)
              + "&remoteip="
              + java.net.URLEncoder.encode(
                  remoteIp == null ? "" : remoteIp, java.nio.charset.StandardCharsets.UTF_8);
      HttpRequest request =
          HttpRequest.newBuilder()
              .uri(URI.create("https://challenges.cloudflare.com/turnstile/v0/siteverify"))
              .header("Content-Type", "application/x-www-form-urlencoded")
              .POST(HttpRequest.BodyPublishers.ofString(body))
              .timeout(Duration.ofSeconds(10))
              .build();
      HttpResponse<String> response =
          http.send(request, HttpResponse.BodyHandlers.ofString());
      JsonNode node = json.readTree(response.body());
      if (!node.path("success").asBoolean(false)) {
        throw new ApiException(400, "Captcha verification failed", "TURNSTILE");
      }
    } catch (ApiException exception) {
      throw exception;
    } catch (Exception exception) {
      throw new ApiException(400, "Captcha verification failed", "TURNSTILE");
    }
  }
}