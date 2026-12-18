package com.qbitforce.learning.progress;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "course_progress")
@IdClass(CourseProgressId.class)
public class CourseProgress {

  @Id
  @Column(name = "user_id")
  private Long userId;

  @Id
  @Column(name = "course_id")
  private Long courseId;

  @Column(name = "lessons_completed", nullable = false)
  private int lessonsCompleted;

  @Column(name = "lessons_total", nullable = false)
  private int lessonsTotal;

  @Column(name = "quizzes_passed", nullable = false)
  private int quizzesPassed;

  @Column(name = "quizzes_total", nullable = false)
  private int quizzesTotal;

  @Column(name = "final_passed", nullable = false)
  private boolean finalPassed;

  @Column(nullable = false, precision = 5, scale = 2)
  private BigDecimal percent = BigDecimal.ZERO;

  @Column(name = "active_seconds_total", nullable = false)
  private int activeSecondsTotal;

  @Column(name = "last_module_id")
  private Long lastModuleId;

  @Column(name = "last_activity_at")
  private LocalDateTime lastActivityAt;

  @Column(name = "completed_at")
  private LocalDateTime completedAt;

  public Long getUserId() {
    return userId;
  }

  public void setUserId(Long userId) {
    this.userId = userId;
  }

  public Long getCourseId() {
    return courseId;
  }

  public void setCourseId(Long courseId) {
    this.courseId = courseId;
  }

  public int getLessonsCompleted() {
    return lessonsCompleted;
  }

  public void setLessonsCompleted(int lessonsCompleted) {
    this.lessonsCompleted = lessonsCompleted;
  }

  public int getLessonsTotal() {
    return lessonsTotal;
  }

  public void setLessonsTotal(int lessonsTotal) {
    this.lessonsTotal = lessonsTotal;
  }

  public int getQuizzesPassed() {
    return quizzesPassed;
  }

  public void setQuizzesPassed(int quizzesPassed) {
    this.quizzesPassed = quizzesPassed;
  }

  public int getQuizzesTotal() {
    return quizzesTotal;
  }

  public void setQuizzesTotal(int quizzesTotal) {
    this.quizzesTotal = quizzesTotal;
  }

  public boolean isFinalPassed() {
    return finalPassed;
  }

  public void setFinalPassed(boolean finalPassed) {
    this.finalPassed = finalPassed;
  }

  public BigDecimal getPercent() {
    return percent;
  }

  public void setPercent(BigDecimal percent) {
    this.percent = percent == null ? BigDecimal.ZERO : percent;
  }

  public int getActiveSecondsTotal() {
    return activeSecondsTotal;
  }

  public void setActiveSecondsTotal(int activeSecondsTotal) {
    this.activeSecondsTotal = activeSecondsTotal;
  }

  public Long getLastModuleId() {
    return lastModuleId;
  }

  public void setLastModuleId(Long lastModuleId) {
    this.lastModuleId = lastModuleId;
  }

  public LocalDateTime getLastActivityAt() {
    return lastActivityAt;
  }

  public void setLastActivityAt(LocalDateTime lastActivityAt) {
    this.lastActivityAt = lastActivityAt;
  }

  public LocalDateTime getCompletedAt() {
    return completedAt;
  }

  public void setCompletedAt(LocalDateTime completedAt) {
    this.completedAt = completedAt;
  }
}