package com.qbitforce.learning.quiz;

import java.io.Serializable;
import java.util.Objects;

public class ModuleCompletionId implements Serializable {

  private Long userId;
  private Long moduleId;

  public ModuleCompletionId() {}

  public ModuleCompletionId(Long userId, Long moduleId) {
    this.userId = userId;
    this.moduleId = moduleId;
  }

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

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (other == null || getClass() != other.getClass()) {
      return false;
    }
    ModuleCompletionId that = (ModuleCompletionId) other;
    return Objects.equals(userId, that.userId) && Objects.equals(moduleId, that.moduleId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(userId, moduleId);
  }
}