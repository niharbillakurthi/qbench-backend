package com.qbitforce.learning.media;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class MediaCleanupJob {

  private static final Logger log = LoggerFactory.getLogger(MediaCleanupJob.class);
  private final MediaUploadService uploads;

  public MediaCleanupJob(MediaUploadService uploads) {
    this.uploads = uploads;
  }

  @Scheduled(cron = "0 20 * * * *")
  public void cleanup() {
    int removed = uploads.cleanupAbandoned();
    if (removed > 0) {
      log.info("Removed {} abandoned media uploads", removed);
    }
  }
}
