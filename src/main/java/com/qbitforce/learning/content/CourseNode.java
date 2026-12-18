package com.qbitforce.learning.content;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "modules")
public class CourseNode {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "course_id", nullable = false)
  private Course course;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "parent_id")
  private CourseNode parent;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  @Column(name = "number_mode", nullable = false, length = 20)
  private String numberMode;

  @Column(name = "custom_number", length = 20)
  private String customNumber;

  @Column(nullable = false, length = 200)
  private String title;

  @Column(nullable = false, length = 160)
  private String slug;

  @Column(nullable = false, length = 2000)
  private String summary;

  @Column(nullable = false, length = 20)
  private String status;

  @Column(name = "estimated_minutes")
  private Integer estimatedMinutes;

  @Column(name = "cover_image_url", length = 2000)
  private String coverImageUrl;

  @Column(name = "cover_alt", length = 300)
  private String coverAlt;

  @Column(name = "auto_link_keywords", nullable = false)
  private boolean autoLinkKeywords = true;

  @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
  @Column(name = "keyword_never_link", columnDefinition = "json")
  private java.util.List<Long> keywordNeverLink;

  @Column(name = "row_version", nullable = false)
  private int rowVersion;

  @Column(name = "created_by")
  private Long createdBy;

  @Column(name = "updated_by")
  private Long updatedBy;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Column(name = "deleted_at")
  private LocalDateTime deletedAt;

  public Long getId() {
    return id;
  }

  public Course getCourse() {
    return course;
  }

  public void setCourse(Course course) {
    this.course = course;
  }

  public CourseNode getParent() {
    return parent;
  }

  public void setParent(CourseNode parent) {
    this.parent = parent;
  }

  public int getSortOrder() {
    return sortOrder;
  }

  public void setSortOrder(int sortOrder) {
    this.sortOrder = sortOrder;
  }

  public String getNumberMode() {
    return numberMode;
  }

  public void setNumberMode(String numberMode) {
    this.numberMode = numberMode;
  }

  public String getCustomNumber() {
    return customNumber;
  }

  public void setCustomNumber(String customNumber) {
    this.customNumber = customNumber;
  }

  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public String getSlug() {
    return slug;
  }

  public void setSlug(String slug) {
    this.slug = slug;
  }

  public String getSummary() {
    return summary;
  }

  public void setSummary(String summary) {
    this.summary = summary;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
  }

  public Integer getEstimatedMinutes() {
    return estimatedMinutes;
  }

  public void setEstimatedMinutes(Integer estimatedMinutes) {
    this.estimatedMinutes = estimatedMinutes;
  }

  public String getCoverImageUrl() {
    return coverImageUrl;
  }

  public void setCoverImageUrl(String coverImageUrl) {
    this.coverImageUrl = coverImageUrl;
  }

  public String getCoverAlt() {
    return coverAlt;
  }

  public void setCoverAlt(String coverAlt) {
    this.coverAlt = coverAlt;
  }

  public boolean isAutoLinkKeywords() {
    return autoLinkKeywords;
  }

  public void setAutoLinkKeywords(boolean autoLinkKeywords) {
    this.autoLinkKeywords = autoLinkKeywords;
  }

  public java.util.List<Long> getKeywordNeverLink() {
    return keywordNeverLink;
  }

  public void setKeywordNeverLink(java.util.List<Long> keywordNeverLink) {
    this.keywordNeverLink = keywordNeverLink;
  }

  public int getRowVersion() {
    return rowVersion;
  }

  public void setRowVersion(int rowVersion) {
    this.rowVersion = rowVersion;
  }

  public Long getCreatedBy() {
    return createdBy;
  }

  public void setCreatedBy(Long createdBy) {
    this.createdBy = createdBy;
  }

  public Long getUpdatedBy() {
    return updatedBy;
  }

  public void setUpdatedBy(Long updatedBy) {
    this.updatedBy = updatedBy;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(LocalDateTime createdAt) {
    this.createdAt = createdAt;
  }

  public LocalDateTime getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(LocalDateTime updatedAt) {
    this.updatedAt = updatedAt;
  }

  public LocalDateTime getDeletedAt() {
    return deletedAt;
  }

  public void setDeletedAt(LocalDateTime deletedAt) {
    this.deletedAt = deletedAt;
  }
}
