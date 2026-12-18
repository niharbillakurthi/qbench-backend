package com.qbitforce.learning.content;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "course_slug_redirects")
public class CourseSlugRedirect {

  @Id
  @Column(name = "old_slug", length = 120)
  private String oldSlug;

  @Column(name = "course_id", nullable = false)
  private Long courseId;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  public String getOldSlug() {
    return oldSlug;
  }

  public void setOldSlug(String oldSlug) {
    this.oldSlug = oldSlug;
  }

  public Long getCourseId() {
    return courseId;
  }

  public void setCourseId(Long courseId) {
    this.courseId = courseId;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(LocalDateTime createdAt) {
    this.createdAt = createdAt;
  }
}
