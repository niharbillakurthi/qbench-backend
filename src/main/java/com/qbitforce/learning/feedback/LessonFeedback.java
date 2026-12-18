package com.qbitforce.learning.feedback;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "lesson_feedback")
public class LessonFeedback extends FeedbackRow {

  @Column(name = "module_id", nullable = false)
  private Long moduleId;

  @Column(name = "understood", nullable = false)
  private boolean understood;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "reasons", nullable = false, columnDefinition = "json")
  private List<String> reasons = new ArrayList<>();

  public Long getModuleId() {
    return moduleId;
  }

  public void setModuleId(Long moduleId) {
    this.moduleId = moduleId;
  }

  public boolean isUnderstood() {
    return understood;
  }

  public void setUnderstood(boolean understood) {
    this.understood = understood;
  }

  public List<String> getReasons() {
    return reasons;
  }

  public void setReasons(List<String> reasons) {
    this.reasons = reasons;
  }
}
