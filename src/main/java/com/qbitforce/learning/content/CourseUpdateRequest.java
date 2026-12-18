package com.qbitforce.learning.content;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public final class CourseUpdateRequest {

  private CourseUpdateRequest() {}

  public record Body(
      @NotBlank @Size(max = 200) String title,
      @Size(max = 120) String slug,
      @Size(max = 160) String subtitle,
      @Size(max = 8000) String description,
      Long coverMediaId,
      String level,
      @DecimalMin("0.1") @DecimalMax("9999.9") BigDecimal estimatedHours,
      @Size(max = 80) String productTag,
      Long freePreviewModuleId,
      @Size(max = 20) String introVideoType,
      @Size(max = 2000) String introVideoUrl,
      Long introVideoMediaId,
      Long introVideoPosterMediaId,
      @Size(max = 120) String introVideoTitle,
      Integer introVideoDurationSeconds,
      Integer videoCompletePercent,
      @DecimalMin("0.01") @DecimalMax("1.00") BigDecimal readingMinRatio,
      Integer readingWpm,
      Boolean requireLessonsForQuiz,
      Boolean sequentialModules,
      Boolean requireAllQuizzesForFinal,
      @NotNull Integer version,
      SeriesPage seriesPage) {}

  public record SeriesPage(
      Integer seriesNumber,
      @Size(max = 32) String track,
      @Size(max = 240) String tagline,
      @Size(max = 320) String shortLine,
      @Size(max = 40) String accentColor,
      @Size(max = 20) String seriesStatus,
      Integer durationWeeks,
      @Size(max = 20) String audience,
      JsonNode keyFacts,
      JsonNode workflowSteps,
      JsonNode outcomes,
      @Size(max = 20) String journeyType,
      JsonNode journey,
      JsonNode tiers,
      JsonNode kitItems,
      JsonNode tools,
      @Size(max = 20) String benchType,
      Long benchModelMediaId,
      JsonNode benchTour,
      @Size(max = 200) String benchTourUrl,
      Long diagramMediaId,
      JsonNode diagramLabels,
      JsonNode faq,
      Long nextCourseId,
      Long heroMediaId,
      Long heroVideoMediaId,
      JsonNode gallery,
      JsonNode includedItems,
      JsonNode experiments,
      JsonNode productSpecs,
      JsonNode productDownloads,
      JsonNode relatedLabIds,
      @Size(max = 20000) String overviewText,
      Long overviewMediaId) {}
}