package com.qbitforce.learning.quiz;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "module_completions")
@IdClass(ModuleCompletionId.class)
public class ModuleCompletion {

  @Id
  @Column(name = "user_id")
  private Long userId;

  @Id
  @Column(name = "module_id")
  private Long moduleId;

  @Column(name = "completed_at", nullable = false)
  private LocalDateTime completedAt;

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

  public LocalDateTime getCompletedAt() {
    return completedAt;
  }

  public void setCompletedAt(LocalDateTime completedAt) {
    this.completedAt = completedAt;
  }
}