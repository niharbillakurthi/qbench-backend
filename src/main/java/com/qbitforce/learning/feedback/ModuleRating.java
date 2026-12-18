package com.qbitforce.learning.feedback;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "module_rating")
public class ModuleRating extends FeedbackRow {

  @Column(name = "top_module_id", nullable = false)
  private Long topModuleId;

  @Column(name = "stars", nullable = false)
  private int stars;

  public Long getTopModuleId() {
    return topModuleId;
  }

  public void setTopModuleId(Long topModuleId) {
    this.topModuleId = topModuleId;
  }

  public int getStars() {
    return stars;
  }

  public void setStars(int stars) {
    this.stars = stars;
  }
}
