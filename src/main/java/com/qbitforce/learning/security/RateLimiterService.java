package com.qbitforce.learning.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.AppProperties;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import java.time.Duration;
import org.springframework.stereotype.Component;

@Component
public class RateLimiterService {

  private final boolean enabled;
  private final int loginPerMinute;
  private final int twoFactorPerMinute;
  private final int refreshPerMinute;
  private final int uploadPerMinute;
  private final Cache<String, Bucket> buckets =
      Caffeine.newBuilder().maximumSize(100_000).expireAfterAccess(Duration.ofMinutes(10)).build();

  public RateLimiterService(AppProperties properties) {
    AppProperties.RateLimit rateLimit = properties.rateLimit();
    this.enabled = rateLimit.enabled();
    this.loginPerMinute = rateLimit.loginPerMinute();
    this.twoFactorPerMinute = rateLimit.twoFactorPerMinute();
    this.refreshPerMinute = rateLimit.refreshPerMinute();
    this.uploadPerMinute =
        properties.media() == null ? 20 : properties.media().uploadPerMinute();
  }

  public void checkLogin(String ip, String email) {
    consume("login:ip:" + ip, loginPerMinute);
    consume("login:email:" + email, loginPerMinute);
  }

  public void checkTwoFactor(String ip) {
    consume("2fa:ip:" + ip, twoFactorPerMinute);
  }

  public void checkRefresh(String ip) {
    consume("refresh:ip:" + ip, refreshPerMinute);
  }

  // shortcut: fixed 20 per minute per admin, move to app.rate-limit if it needs tuning
  public void checkOEmbed(Long userId) {
    consume("oembed:user:" + userId, 20);
  }

  // shortcut: same cadence as login until app.rate-limit grows dedicated knobs
  public void checkPasswordChange(String ip, Long userId) {
    consume("password:ip:" + ip, loginPerMinute);
    consume("password:user:" + userId, loginPerMinute);
  }

  public void checkTwoFactorSetup(String ip, Long userId) {
    consume("2fa-setup:ip:" + ip, twoFactorPerMinute);
    consume("2fa-setup:user:" + userId, twoFactorPerMinute);
  }

  public void checkUpload(Long userId) {
    consume("upload:user:" + userId, uploadPerMinute);
  }

  public void checkSearch(String ip) {
    consume("search:ip:" + ip, 60);
  }

  public void checkLinkProbe(Long userId) {
    consume("link-probe:user:" + userId, 30);
  }

  public void checkEnquiry(String ip) {
    consumeInterval("enquiry:ip:" + ip, 5, Duration.ofHours(1));
  }

  // shortcut: fixed 30 writes per hour per student (lesson feedback + module ratings together)
  public void checkFeedbackWrite(Long userId) {
    consumeInterval("feedback:user:" + userId, 30, Duration.ofHours(1));
  }

  public void checkForgotPassword(String ip, String email) {
    consume("forgot:ip:" + ip, loginPerMinute);
    consume("forgot:email:" + email, loginPerMinute);
  }

  public void checkSuperAdminRecovery(String ip) {
    consumeInterval("superadmin-recovery:ip:" + ip, 3, Duration.ofHours(1));
    consumeInterval("superadmin-recovery:global", 5, Duration.ofDays(1));
  }

  public void checkQuizAttempt(Long userId) {
    consume("quiz-attempt:user:" + userId, 10);
  }

  // shortcut: 4 heartbeats/minute per student, upgrade if lesson pages need more headroom
  public void checkProgressHeartbeat(Long userId) {
    consume("progress:user:" + userId, 4);
  }

  // shortcut: 3 bulk imports per hour per college admin
  public void checkCollegeBulkImport(Long actorId) {
    consumeInterval("college-import:user:" + actorId, 3, Duration.ofHours(1));
  }

  // shortcut: 10 student password resets per hour per college admin
  public void checkCollegePasswordReset(Long actorId) {
    consumeInterval("college-pwd:user:" + actorId, 10, Duration.ofHours(1));
  }

  // shortcut: 10 admin password resets per hour per admin
  public void checkAdminPasswordReset(Long actorId) {
    consumeInterval("admin-pwd:user:" + actorId, 10, Duration.ofHours(1));
  }

  private void consume(String key, int perMinute) {
    consumeInterval(key, perMinute, Duration.ofMinutes(1));
  }

  private void consumeInterval(String key, int capacity, Duration window) {
    if (!enabled) {
      return;
    }
    Bucket bucket =
        buckets.get(
            key,
            ignored ->
                Bucket.builder()
                    .addLimit(
                        Bandwidth.builder()
                            .capacity(capacity)
                            .refillIntervally(capacity, window)
                            .build())
                    .build());
    if (!bucket.tryConsume(1)) {
      throw new ApiException(429, "Too many attempts. Try again later.", "RATE_LIMIT");
    }
  }
}
