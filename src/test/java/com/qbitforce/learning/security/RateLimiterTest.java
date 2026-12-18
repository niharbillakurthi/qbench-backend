package com.qbitforce.learning.security;

import static org.junit.jupiter.api.Assertions.assertThrows;

import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.AppProperties;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

  private static RateLimiterService limiter() {
    return new RateLimiterService(
        new AppProperties(
            null,
            7,
            "key",
            "http://localhost:5173",
            false,
            null,
            new AppProperties.RateLimit(true, 2, 5, 30),
            null,
            null,
            null,
            "./storage",
            java.util.List.of("youtube-nocookie.com", "player.vimeo.com"),
            new AppProperties.Storage("local", "./storage", null, null, null),
            new AppProperties.Media(20, 2L << 30, 10L << 20, 25L << 20, 8000, 60),
            null,
            null,
            null));
  }

  @Test
  void loginIsLimitedPerIp() {
    RateLimiterService limiter = limiter();
    limiter.checkLogin("203.0.113.5", "one@example.com");
    limiter.checkLogin("203.0.113.5", "two@example.com");
    assertThrows(ApiException.class, () -> limiter.checkLogin("203.0.113.5", "three@example.com"));
  }

  @Test
  void feedbackWritesAreLimitedToThirtyPerHourPerStudent() {
    RateLimiterService limiter = limiter();
    for (int i = 0; i < 30; i++) {
      limiter.checkFeedbackWrite(7L);
    }
    assertThrows(ApiException.class, () -> limiter.checkFeedbackWrite(7L));
    limiter.checkFeedbackWrite(8L);
  }
}
