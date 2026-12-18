package com.qbitforce.learning.quiz;

import java.io.Serializable;
import java.util.Objects;

public class QuizAttemptQuestionId implements Serializable {

  private Long attemptId;
  private Long questionId;

  public QuizAttemptQuestionId() {}

  public QuizAttemptQuestionId(Long attemptId, Long questionId) {
    this.attemptId = attemptId;
    this.questionId = questionId;
  }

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

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (other == null || getClass() != other.getClass()) {
      return false;
    }
    QuizAttemptQuestionId that = (QuizAttemptQuestionId) other;
    return Objects.equals(attemptId, that.attemptId) && Objects.equals(questionId, that.questionId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(attemptId, questionId);
  }
}