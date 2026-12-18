package com.qbitforce.learning.quiz;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "quiz_attempt_questions")
@IdClass(QuizAttemptQuestionId.class)
public class QuizAttemptQuestion {

  @Id
  @Column(name = "attempt_id")
  private Long attemptId;

  @Id
  @Column(name = "question_id")
  private Long questionId;

  @Column(nullable = false)
  private int position;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "option_order", nullable = false, columnDefinition = "json")
  private List<Long> optionOrder;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "selected_option_ids", columnDefinition = "json")
  private List<Long> selectedOptionIds;

  @Column(name = "is_correct")
  private Boolean correct;

  public Long getAttemptId() {
    return attemptId;
  }

  public void setAttemptId(Long attemptId) {
    this.attemptId = attemptId;
  }

  public Long getQuestionId() {
    return questionId;
  }

  public void setQuestionId(Long questionId) {
    this.questionId = questionId;
  }

  public int getPosition() {
    return position;
  }

  public void setPosition(int position) {
    this.position = position;
  }

  public List<Long> getOptionOrder() {
    return optionOrder;
  }

  public void setOptionOrder(List<Long> optionOrder) {
    this.optionOrder = optionOrder;
  }

  public List<Long> getSelectedOptionIds() {
    return selectedOptionIds;
  }

  public void setSelectedOptionIds(List<Long> selectedOptionIds) {
    this.selectedOptionIds = selectedOptionIds;
  }

  public Boolean getCorrect() {
    return correct;
  }

  public void setCorrect(Boolean correct) {
    this.correct = correct;
  }
}