package com.qbitforce.learning.progress;

import java.io.Serializable;
import java.util.Objects;

public class CourseProgressId implements Serializable {

  private Long userId;
  private Long courseId;

  public CourseProgressId() {}

  public CourseProgressId(Long userId, Long courseId) {
    this.userId = userId;
    this.courseId = courseId;
  }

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

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (other == null || getClass() != other.getClass()) {
      return false;
    }
    CourseProgressId that = (CourseProgressId) other;
    return Objects.equals(userId, that.userId) && Objects.equals(courseId, that.courseId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(userId, courseId);
  }
}