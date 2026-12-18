package com.qbitforce.learning.progress;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "lesson_progress")
@IdClass(LessonProgressId.class)
public class LessonProgress {

  @Id
  @Column(name = "user_id")
  private Long userId;

  @Id
  @Column(name = "module_id")
  private Long moduleId;

  @Column(name = "video_duration_seconds")
  private Integer videoDurationSeconds;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "watched_ranges", columnDefinition = "json")
  private List<List<Integer>> watchedRanges = new ArrayList<>();

  @Column(name = "video_percent", nullable = false, precision = 5, scale = 2)
  private BigDecimal videoPercent = BigDecimal.ZERO;

  @Column(name = "reading_active_seconds", nullable = false)
  private int readingActiveSeconds;

  @Column(name = "expected_reading_seconds", nullable = false)
  private int expectedReadingSeconds;

  @Column(name = "scrolled_to_end", nullable = false)
  private boolean scrolledToEnd;

  @Column(name = "first_opened_at", nullable = false)
  private LocalDateTime firstOpenedAt;

  @Column(name = "last_seen_at", nullable = false)
  private LocalDateTime lastSeenAt;

  @Column(name = "completed_at")
  private LocalDateTime completedAt;

  @Column(name = "completion_source", length = 20)
  private String completionSource;

  public Long getUserId() {
    return userId;
  }

  public void setUserId(Long userId) {
    this.userId = userId;
  }

  public Long getModuleId() {
    return moduleId;
  }

  public void setModuleId(Long moduleId) {
    this.moduleId = moduleId;
  }

  public Integer getVideoDurationSeconds() {
    return videoDurationSeconds;
  }

  public void setVideoDurationSeconds(Integer videoDurationSeconds) {
    this.videoDurationSeconds = videoDurationSeconds;
  }

  public List<List<Integer>> getWatchedRanges() {
    return watchedRanges;
  }

  public void setWatchedRanges(List<List<Integer>> watchedRanges) {
    this.watchedRanges = watchedRanges == null ? new ArrayList<>() : watchedRanges;
  }

  public BigDecimal getVideoPercent() {
    return videoPercent;
  }

  public void setVideoPercent(BigDecimal videoPercent) {
    this.videoPercent = videoPercent == null ? BigDecimal.ZERO : videoPercent;
  }

  public int getReadingActiveSeconds() {
    return readingActiveSeconds;
  }

  public void setReadingActiveSeconds(int readingActiveSeconds) {
    this.readingActiveSeconds = readingActiveSeconds;
  }

  public int getExpectedReadingSeconds() {
    return expectedReadingSeconds;
  }

  public void setExpectedReadingSeconds(int expectedReadingSeconds) {
    this.expectedReadingSeconds = expectedReadingSeconds;
  }

  public boolean isScrolledToEnd() {
    return scrolledToEnd;
  }

  public void setScrolledToEnd(boolean scrolledToEnd) {
    this.scrolledToEnd = scrolledToEnd;
  }

  public LocalDateTime getFirstOpenedAt() {
    return firstOpenedAt;
  }

  public void setFirstOpenedAt(LocalDateTime firstOpenedAt) {
    this.firstOpenedAt = firstOpenedAt;
  }

  public LocalDateTime getLastSeenAt() {
    return lastSeenAt;
  }

  public void setLastSeenAt(LocalDateTime lastSeenAt) {
    this.lastSeenAt = lastSeenAt;
  }

  public LocalDateTime getCompletedAt() {
    return completedAt;
  }

  public void setCompletedAt(LocalDateTime completedAt) {
    this.completedAt = completedAt;
  }

  public String getCompletionSource() {
    return completionSource;
  }

  public void setCompletionSource(String completionSource) {
    this.completionSource = completionSource;
  }

  public boolean isComplete() {
    return completedAt != null;
  }
}