package com.qbitforce.learning.quiz;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "quiz_settings")
public class QuizSettings {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, length = 20)
  private String scope;

  @Column(name = "scope_id")
  private Long scopeId;

  @Column(name = "question_count", nullable = false)
  private int questionCount;

  @Column(name = "easy_count", nullable = false)
  private int easyCount;

  @Column(name = "medium_count", nullable = false)
  private int mediumCount;

  @Column(name = "hard_count", nullable = false)
  private int hardCount;

  @Column(name = "pass_percent", nullable = false)
  private int passPercent;

  @Column(name = "time_limit_minutes")
  private Integer timeLimitMinutes;

  @Column(name = "max_attempts")
  private Integer maxAttempts;

  @Column(name = "cooldown_minutes", nullable = false)
  private int cooldownMinutes;

  @Column(name = "shuffle_options", nullable = false)
  private boolean shuffleOptions;

  @Column(name = "show_answers_after_submit", nullable = false, length = 20)
  private String showAnswersAfterSubmit;

  @Column(name = "require_module_completion", nullable = false)
  private boolean requireModuleCompletion;

  @Column(length = 30)
  private String source;

  @Column(name = "require_all_module_quizzes_passed", nullable = false)
  private boolean requireAllModuleQuizzesPassed = true;

  @Column(name = "advance_to_next_on_pass", nullable = false)
  private boolean advanceToNextOnPass = true;

  @Column(name = "updated_by")
  private Long updatedBy;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  public Long getId() {
    return id;
  }

  public String getScope() {
    return scope;
  }

  public void setScope(String scope) {
    this.scope = scope;
  }

  public Long getScopeId() {
    return scopeId;
  }

  public void setScopeId(Long scopeId) {
    this.scopeId = scopeId;
  }

  public int getQuestionCount() {
    return questionCount;
  }

  public void setQuestionCount(int questionCount) {
    this.questionCount = questionCount;
  }

  public int getEasyCount() {
    return easyCount;
  }

  public void setEasyCount(int easyCount) {
    this.easyCount = easyCount;
  }

  public int getMediumCount() {
    return mediumCount;
  }

  public void setMediumCount(int mediumCount) {
    this.mediumCount = mediumCount;
  }

  public int getHardCount() {
    return hardCount;
  }

  public void setHardCount(int hardCount) {
    this.hardCount = hardCount;
  }

  public int getPassPercent() {
    return passPercent;
  }

  public void setPassPercent(int passPercent) {
    this.passPercent = passPercent;
  }

  public Integer getTimeLimitMinutes() {
    return timeLimitMinutes;
  }

  public void setTimeLimitMinutes(Integer timeLimitMinutes) {
    this.timeLimitMinutes = timeLimitMinutes;
  }

  public Integer getMaxAttempts() {
    return maxAttempts;
  }

  public void setMaxAttempts(Integer maxAttempts) {
    this.maxAttempts = maxAttempts;
  }

  public int getCooldownMinutes() {
    return cooldownMinutes;
  }

  public void setCooldownMinutes(int cooldownMinutes) {
    this.cooldownMinutes = cooldownMinutes;
  }

  public boolean isShuffleOptions() {
    return shuffleOptions;
  }

  public void setShuffleOptions(boolean shuffleOptions) {
    this.shuffleOptions = shuffleOptions;
  }

  public String getShowAnswersAfterSubmit() {
    return showAnswersAfterSubmit;
  }

  public void setShowAnswersAfterSubmit(String showAnswersAfterSubmit) {
    this.showAnswersAfterSubmit = showAnswersAfterSubmit;
  }

  public boolean isRequireModuleCompletion() {
    return requireModuleCompletion;
  }

  public void setRequireModuleCompletion(boolean requireModuleCompletion) {
    this.requireModuleCompletion = requireModuleCompletion;
  }

  public String getSource() {
    return source;
  }

  public void setSource(String source) {
    this.source = source;
  }

  public boolean isRequireAllModuleQuizzesPassed() {
    return requireAllModuleQuizzesPassed;
  }

  public void setRequireAllModuleQuizzesPassed(boolean requireAllModuleQuizzesPassed) {
    this.requireAllModuleQuizzesPassed = requireAllModuleQuizzesPassed;
  }

  public boolean isAdvanceToNextOnPass() {
    return advanceToNextOnPass;
  }

  public void setAdvanceToNextOnPass(boolean advanceToNextOnPass) {
    this.advanceToNextOnPass = advanceToNextOnPass;
  }

  public Long getUpdatedBy() {
    return updatedBy;
  }

  public void setUpdatedBy(Long updatedBy) {
    this.updatedBy = updatedBy;
  }

  public LocalDateTime getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(LocalDateTime updatedAt) {
    this.updatedAt = updatedAt;
  }
}