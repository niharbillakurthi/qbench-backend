package com.qbitforce.learning.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
    Jwt jwt,
    int refreshTtlDays,
    String totpEncryptionKey,
    String corsAllowedOrigins,
    boolean cookieSecure,
    SuperAdmin superadmin,
    RateLimit rateLimit,
    Lockout lockout,
    Password password,
    String seedModulesPath,
    String uploadDir,
    List<String> embedAllowHosts,
    Storage storage,
    Media media,
    Mail mail,
    Session session,
    Turnstile turnstile) {

  public AppProperties {
    if (mail == null) {
      mail = new Mail("noreply@qbitforce.example", "http://localhost:5173");
    }
    if (session == null) {
      session = new Session(7, 30, 12);
    }
    if (turnstile == null) {
      turnstile = new Turnstile("", "");
    }
  }

  public record Jwt(
      String privateKeyPath, String publicKeyPath, String issuer, int accessTtlMinutes) {}

  public record SuperAdmin(String email, String name, String initialPassword, String recoveryEmail) {
    public SuperAdmin {
      if (recoveryEmail == null) {
        recoveryEmail = "";
      }
    }

    public boolean recoveryEnabled() {
      return recoveryEmail != null && !recoveryEmail.isBlank();
    }

    public String recoveryEmailNormalized() {
      return recoveryEnabled() ? recoveryEmail.trim().toLowerCase() : "";
    }
  }

  public record RateLimit(
      boolean enabled, int loginPerMinute, int twoFactorPerMinute, int refreshPerMinute) {}

  public record Lockout(int maxFailures, int minutes) {}

  public record Password(int memoryKib, int iterations) {}

  public record Storage(String driver, String root, String bucket, String region, String endpoint) {
    public String driverOrLocal() {
      return driver == null || driver.isBlank() ? "local" : driver;
    }

    public String rootOrDefault(String uploadDir) {
      if (root != null && !root.isBlank()) {
        return root;
      }
      return uploadDir == null || uploadDir.isBlank() ? "./storage" : uploadDir;
    }
  }

  public record Media(
      int uploadPerMinute,
      long videoMaxBytes,
      long imageMaxBytes,
      long fileMaxBytes,
      int imageMaxPixels,
      int signedUrlMinutes) {}

  public record Mail(String from, String baseUrl) {}

  public record Session(int studentRefreshDays, int adminIdleMinutes, int adminMaxHours) {}

  public record Turnstile(String siteKey, String secretKey) {}
}
