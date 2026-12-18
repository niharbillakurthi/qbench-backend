package com.qbitforce.learning.access;

import com.qbitforce.learning.config.Time;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class CourseAccessExpiryJob {

  private static final Logger log = LoggerFactory.getLogger(CourseAccessExpiryJob.class);

  private final CourseAccessRepository access;

  public CourseAccessExpiryJob(CourseAccessRepository access) {
    this.access = access;
  }

  @Scheduled(cron = "0 5 0 * * *")
  @Transactional(readOnly = true)
  public void logExpired() {
    LocalDateTime now = Time.now();
    long expired =
        access.findAll().stream()
            .filter(
                row ->
                    row.getRevokedAt() == null
                        && row.getExpiresAt() != null
                        && !row.getExpiresAt().isAfter(now))
            .count();
    if (expired > 0) {
      log.info("Course access rows past expiry (still revoked_at null): {}", expired);
    }
  }
}