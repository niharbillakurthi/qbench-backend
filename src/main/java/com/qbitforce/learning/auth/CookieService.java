package com.qbitforce.learning.auth;

import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.AppProperties;
import com.qbitforce.learning.security.Tokens;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

@Component
public class CookieService {

  public static final String REFRESH = "qb_refresh";
  public static final String CSRF = "qb_csrf";

  private final AppProperties properties;

  public CookieService(AppProperties properties) {
    this.properties = properties;
  }

  public void setSessionCookies(HttpServletResponse response, String refreshToken) {
    Duration maxAge = Duration.ofDays(properties.refreshTtlDays());
    add(
        response,
        ResponseCookie.from(REFRESH, refreshToken)
            .httpOnly(true)
            .secure(properties.cookieSecure())
            .sameSite("Strict")
            .path("/api/auth")
            .maxAge(maxAge)
            .build());
    add(response, csrfCookie(Tokens.randomUrlToken(), maxAge));
  }

  public void clearRefresh(HttpServletResponse response) {
    add(
        response,
        ResponseCookie.from(REFRESH, "")
            .httpOnly(true)
            .secure(properties.cookieSecure())
            .sameSite("Strict")
            .path("/api/auth")
            .maxAge(0)
            .build());
    // Drop CSRF too — leftover CSRF alone makes every page load POST /refresh → 401.
    add(response, csrfCookie("", Duration.ZERO));
  }

  public void requireCsrf(HttpServletRequest request) {
    String header = request.getHeader("X-CSRF-Token");
    String cookie = read(request, CSRF);
    if (header == null
        || cookie == null
        || header.isBlank()
        || !MessageDigest.isEqual(
            header.getBytes(StandardCharsets.UTF_8), cookie.getBytes(StandardCharsets.UTF_8))) {
      throw new ApiException(403, "CSRF token is invalid", "CSRF");
    }
  }

  public String read(HttpServletRequest request, String name) {
    Cookie[] cookies = request.getCookies();
    if (cookies == null) {
      return null;
    }
    for (Cookie cookie : cookies) {
      if (name.equals(cookie.getName())) {
        return cookie.getValue();
      }
    }
    return null;
  }

  private ResponseCookie csrfCookie(String token, Duration maxAge) {
    return ResponseCookie.from(CSRF, token)
        .httpOnly(false)
        .secure(properties.cookieSecure())
        .sameSite("Strict")
        .path("/")
        .maxAge(maxAge)
        .build();
  }

  private static void add(HttpServletResponse response, ResponseCookie cookie) {
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
  }
}
