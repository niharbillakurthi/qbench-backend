package com.qbitforce.learning.content;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "courses")
public class Course {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, unique = true, length = 120)
  private String slug;

  @Column(nullable = false, length = 200)
  private String title;

  @Column(length = 160)
  private String subtitle;

  @Column(nullable = false, length = 8000)
  private String description;

  @Column(name = "cover_media_id")
  private Long coverMediaId;

  @Column(length = 20)
  private String level;

  @Column(name = "estimated_hours", precision = 6, scale = 1)
  private BigDecimal estimatedHours;

  @Column(name = "product_tag", length = 80)
  private String productTag;

  @Column(nullable = false, length = 20)
  private String status;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  @Column(name = "free_preview_module_id")
  private Long freePreviewModuleId;

  @Column(name = "video_complete_percent", nullable = false)
  private int videoCompletePercent = 90;

  @Column(name = "reading_min_ratio", nullable = false, precision = 4, scale = 2)
  private BigDecimal readingMinRatio = new BigDecimal("0.50");

  @Column(name = "reading_wpm", nullable = false)
  private int readingWpm = 200;

  @Column(name = "require_lessons_for_quiz", nullable = false)
  private boolean requireLessonsForQuiz = true;

  @Column(name = "sequential_modules", nullable = false)
  private boolean sequentialModules = true;

  @Column(name = "require_all_quizzes_for_final", nullable = false)
  private boolean requireAllQuizzesForFinal = true;

  @Column(name = "intro_video_type", nullable = false, length = 20)
  private String introVideoType = "NONE";

  @Column(name = "intro_video_url", length = 2000)
  private String introVideoUrl;

  @Column(name = "intro_video_media_id")
  private Long introVideoMediaId;

  @Column(name = "intro_video_poster_media_id")
  private Long introVideoPosterMediaId;

  @Column(name = "intro_video_title", length = 120)
  private String introVideoTitle;

  @Column(name = "intro_video_duration_seconds")
  private Integer introVideoDurationSeconds;

  @Column(name = "deleted_at")
  private LocalDateTime deletedAt;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Column(name = "created_by")
  private Long createdBy;

  @Column(name = "updated_by")
  private Long updatedBy;

  @Version
  @Column(nullable = false)
  private int version;

  @Column(name = "series_number")
  private Integer seriesNumber;

  @Column(length = 32)
  private String track;

  @Column(length = 240)
  private String tagline;

  @Column(name = "short_line", length = 320)
  private String shortLine;

  @Column(name = "accent_color", length = 40)
  private String accentColor;

  @Column(name = "series_status", nullable = false, length = 20)
  private String seriesStatus = "AVAILABLE";

  @Column(name = "duration_weeks")
  private Integer durationWeeks;

  @Column(length = 20)
  private String audience;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "key_facts", columnDefinition = "json")
  private String keyFacts;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "workflow_steps", columnDefinition = "json")
  private String workflowSteps;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "outcomes", columnDefinition = "json")
  private String outcomes;

  @Column(name = "journey_type", length = 20)
  private String journeyType;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "journey", columnDefinition = "json")
  private String journey;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "tiers", columnDefinition = "json")
  private String tiers;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "kit_items", columnDefinition = "json")
  private String kitItems;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "tools", columnDefinition = "json")
  private String tools;

  @Column(name = "bench_type", length = 20)
  private String benchType;

  @Column(name = "bench_model_media_id")
  private Long benchModelMediaId;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "bench_tour", columnDefinition = "json")
  private String benchTour;

  @Column(name = "bench_tour_url", length = 200)
  private String benchTourUrl;

  @Column(name = "diagram_media_id")
  private Long diagramMediaId;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "diagram_labels", columnDefinition = "json")
  private String diagramLabels;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "faq", columnDefinition = "json")
  private String faq;

  @Column(name = "next_course_id")
  private Long nextCourseId;

  @Column(name = "hero_media_id")
  private Long heroMediaId;

  @Column(name = "hero_video_media_id")
  private Long heroVideoMediaId;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "gallery", columnDefinition = "json")
  private String gallery;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "included_items", columnDefinition = "json")
  private String includedItems;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "experiments", columnDefinition = "json")
  private String experiments;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "product_specs", columnDefinition = "json")
  private String productSpecs;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "product_downloads", columnDefinition = "json")
  private String productDownloads;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "related_lab_ids", columnDefinition = "json")
  private String relatedLabIds;

  @Column(name = "overview_text", columnDefinition = "TEXT")
  private String overviewText;

  @Column(name = "overview_media_id")
  private Long overviewMediaId;

  public Long getId() {
    return id;
  }

  public String getSlug() {
    return slug;
  }

  public void setSlug(String slug) {
    this.slug = slug;
  }

  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public String getSubtitle() {
    return subtitle;
  }

  public void setSubtitle(String subtitle) {
    this.subtitle = subtitle;
  }

  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  /** @deprecated use {@link #getDescription()} */
  public String getSummary() {
    return description;
  }

  public Long getCoverMediaId() {
    return coverMediaId;
  }

  public void setCoverMediaId(Long coverMediaId) {
    this.coverMediaId = coverMediaId;
  }

  public String getLevel() {
    return level;
  }

  public void setLevel(String level) {
    this.level = level;
  }

  public BigDecimal getEstimatedHours() {
    return estimatedHours;
  }

  public void setEstimatedHours(BigDecimal estimatedHours) {
    this.estimatedHours = estimatedHours;
  }

  public String getProductTag() {
    return productTag;
  }

  public void setProductTag(String productTag) {
    this.productTag = productTag;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
  }

  public int getSortOrder() {
    return sortOrder;
  }

  public void setSortOrder(int sortOrder) {
    this.sortOrder = sortOrder;
  }

  public Long getFreePreviewModuleId() {
    return freePreviewModuleId;
  }

  public void setFreePreviewModuleId(Long freePreviewModuleId) {
    this.freePreviewModuleId = freePreviewModuleId;
  }

  public int getVideoCompletePercent() {
    return videoCompletePercent;
  }

  public void setVideoCompletePercent(int videoCompletePercent) {
    this.videoCompletePercent = videoCompletePercent;
  }

  public BigDecimal getReadingMinRatio() {
    return readingMinRatio;
  }

  public void setReadingMinRatio(BigDecimal readingMinRatio) {
    this.readingMinRatio = readingMinRatio;
  }

  public int getReadingWpm() {
    return readingWpm;
  }

  public void setReadingWpm(int readingWpm) {
    this.readingWpm = readingWpm;
  }

  public boolean isRequireLessonsForQuiz() {
    return requireLessonsForQuiz;
  }

  public void setRequireLessonsForQuiz(boolean requireLessonsForQuiz) {
    this.requireLessonsForQuiz = requireLessonsForQuiz;
  }

  public boolean isSequentialModules() {
    return sequentialModules;
  }

  public void setSequentialModules(boolean sequentialModules) {
    this.sequentialModules = sequentialModules;
  }

  public boolean isRequireAllQuizzesForFinal() {
    return requireAllQuizzesForFinal;
  }

  public void setRequireAllQuizzesForFinal(boolean requireAllQuizzesForFinal) {
    this.requireAllQuizzesForFinal = requireAllQuizzesForFinal;
  }

  public String getIntroVideoType() {
    return introVideoType;
  }

  public void setIntroVideoType(String introVideoType) {
    this.introVideoType = introVideoType;
  }

  public String getIntroVideoUrl() {
    return introVideoUrl;
  }

  public void setIntroVideoUrl(String introVideoUrl) {
    this.introVideoUrl = introVideoUrl;
  }

  public Long getIntroVideoMediaId() {
    return introVideoMediaId;
  }

  public void setIntroVideoMediaId(Long introVideoMediaId) {
    this.introVideoMediaId = introVideoMediaId;
  }

  public Long getIntroVideoPosterMediaId() {
    return introVideoPosterMediaId;
  }

  public void setIntroVideoPosterMediaId(Long introVideoPosterMediaId) {
    this.introVideoPosterMediaId = introVideoPosterMediaId;
  }

  public String getIntroVideoTitle() {
    return introVideoTitle;
  }

  public void setIntroVideoTitle(String introVideoTitle) {
    this.introVideoTitle = introVideoTitle;
  }

  public Integer getIntroVideoDurationSeconds() {
    return introVideoDurationSeconds;
  }

  public void setIntroVideoDurationSeconds(Integer introVideoDurationSeconds) {
    this.introVideoDurationSeconds = introVideoDurationSeconds;
  }

  public LocalDateTime getDeletedAt() {
    return deletedAt;
  }

  public void setDeletedAt(LocalDateTime deletedAt) {
    this.deletedAt = deletedAt;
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

  public int getVersion() {
    return version;
  }

  public void setVersion(int version) {
    this.version = version;
  }

  public Integer getSeriesNumber() {
    return seriesNumber;
  }

  public void setSeriesNumber(Integer seriesNumber) {
    this.seriesNumber = seriesNumber;
  }

  public String getTrack() {
    return track;
  }

  public void setTrack(String track) {
    this.track = track;
  }

  public String getTagline() {
    return tagline;
  }

  public void setTagline(String tagline) {
    this.tagline = tagline;
  }

  public String getShortLine() {
    return shortLine;
  }

  public void setShortLine(String shortLine) {
    this.shortLine = shortLine;
  }

  public String getAccentColor() {
    return accentColor;
  }

  public void setAccentColor(String accentColor) {
    this.accentColor = accentColor;
  }

  public String getSeriesStatus() {
    return seriesStatus;
  }

  public void setSeriesStatus(String seriesStatus) {
    this.seriesStatus = seriesStatus;
  }

  public Integer getDurationWeeks() {
    return durationWeeks;
  }

  public void setDurationWeeks(Integer durationWeeks) {
    this.durationWeeks = durationWeeks;
  }

  public String getAudience() {
    return audience;
  }

  public void setAudience(String audience) {
    this.audience = audience;
  }

  public String getKeyFacts() {
    return keyFacts;
  }

  public void setKeyFacts(String keyFacts) {
    this.keyFacts = keyFacts;
  }

  public String getWorkflowSteps() {
    return workflowSteps;
  }

  public void setWorkflowSteps(String workflowSteps) {
    this.workflowSteps = workflowSteps;
  }

  public String getOutcomes() {
    return outcomes;
  }

  public void setOutcomes(String outcomes) {
    this.outcomes = outcomes;
  }

  public String getJourneyType() {
    return journeyType;
  }

  public void setJourneyType(String journeyType) {
    this.journeyType = journeyType;
  }

  public String getJourney() {
    return journey;
  }

  public void setJourney(String journey) {
    this.journey = journey;
  }

  public String getTiers() {
    return tiers;
  }

  public void setTiers(String tiers) {
    this.tiers = tiers;
  }

  public String getKitItems() {
    return kitItems;
  }

  public void setKitItems(String kitItems) {
    this.kitItems = kitItems;
  }

  public String getTools() {
    return tools;
  }

  public void setTools(String tools) {
    this.tools = tools;
  }

  public String getBenchType() {
    return benchType;
  }

  public void setBenchType(String benchType) {
    this.benchType = benchType;
  }

  public Long getBenchModelMediaId() {
    return benchModelMediaId;
  }

  public void setBenchModelMediaId(Long benchModelMediaId) {
    this.benchModelMediaId = benchModelMediaId;
  }

  public String getBenchTour() {
    return benchTour;
  }

  public void setBenchTour(String benchTour) {
    this.benchTour = benchTour;
  }

  public String getBenchTourUrl() {
    return benchTourUrl;
  }

  public void setBenchTourUrl(String benchTourUrl) {
    this.benchTourUrl = benchTourUrl;
  }

  public Long getDiagramMediaId() {
    return diagramMediaId;
  }

  public void setDiagramMediaId(Long diagramMediaId) {
    this.diagramMediaId = diagramMediaId;
  }

  public String getDiagramLabels() {
    return diagramLabels;
  }

  public void setDiagramLabels(String diagramLabels) {
    this.diagramLabels = diagramLabels;
  }

  public String getFaq() {
    return faq;
  }

  public void setFaq(String faq) {
    this.faq = faq;
  }

  public Long getNextCourseId() {
    return nextCourseId;
  }

  public void setNextCourseId(Long nextCourseId) {
    this.nextCourseId = nextCourseId;
  }

  public Long getHeroMediaId() {
    return heroMediaId;
  }

  public void setHeroMediaId(Long heroMediaId) {
    this.heroMediaId = heroMediaId;
  }

  public Long getHeroVideoMediaId() {
    return heroVideoMediaId;
  }

  public void setHeroVideoMediaId(Long heroVideoMediaId) {
    this.heroVideoMediaId = heroVideoMediaId;
  }

  public String getGallery() {
    return gallery;
  }

  public void setGallery(String gallery) {
    this.gallery = gallery;
  }

  public String getIncludedItems() {
    return includedItems;
  }

  public void setIncludedItems(String includedItems) {
    this.includedItems = includedItems;
  }

  public String getExperiments() {
    return experiments;
  }

  public void setExperiments(String experiments) {
    this.experiments = experiments;
  }

  public String getProductSpecs() {
    return productSpecs;
  }

  public void setProductSpecs(String productSpecs) {
    this.productSpecs = productSpecs;
  }

  public String getProductDownloads() {
    return productDownloads;
  }

  public void setProductDownloads(String productDownloads) {
    this.productDownloads = productDownloads;
  }

  public String getRelatedLabIds() {
    return relatedLabIds;
  }

  public void setRelatedLabIds(String relatedLabIds) {
    this.relatedLabIds = relatedLabIds;
  }

  public String getOverviewText() {
    return overviewText;
  }

  public void setOverviewText(String overviewText) {
    this.overviewText = overviewText;
  }

  public Long getOverviewMediaId() {
    return overviewMediaId;
  }

  public void setOverviewMediaId(Long overviewMediaId) {
    this.overviewMediaId = overviewMediaId;
  }
}
