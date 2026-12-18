package com.qbitforce.learning.content;

import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.CourseUpdateRequest.Body;
import com.qbitforce.learning.content.CourseUpdateRequest.SeriesPage;
import com.qbitforce.learning.media.MediaAssetRepository;
import com.qbitforce.learning.quiz.QuizService;
import com.qbitforce.learning.security.AuthUser;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CourseService {

  private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");

  private final CourseRepository courses;
  private final CourseSlugRedirectRepository redirects;
  private final CourseNodeRepository nodes;
  private final Slugs slugs;
  private final AuditService audit;
  private final MediaAssetRepository mediaAssets;
  private final CacheManager cacheManager;
  private final ContentService content;
  private final QuizService quizzes;
  private final CoursePageFields pageFields;

  public CourseService(
      CourseRepository courses,
      CourseSlugRedirectRepository redirects,
      CourseNodeRepository nodes,
      Slugs slugs,
      AuditService audit,
      MediaAssetRepository mediaAssets,
      CacheManager cacheManager,
      @Lazy ContentService content,
      QuizService quizzes,
      CoursePageFields pageFields) {
    this.courses = courses;
    this.redirects = redirects;
    this.nodes = nodes;
    this.slugs = slugs;
    this.audit = audit;
    this.mediaAssets = mediaAssets;
    this.cacheManager = cacheManager;
    this.content = content;
    this.quizzes = quizzes;
    this.pageFields = pageFields;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> adminList(boolean deletedOnly) {
    List<Course> rows =
        deletedOnly
            ? courses.findByDeletedAtIsNotNullOrderByUpdatedAtDesc()
            : courses.findByDeletedAtIsNullOrderBySortOrderAscIdAsc();
    List<Map<String, Object>> body = new ArrayList<>();
    for (Course course : rows) {
      body.add(adminRow(course));
    }
    return body;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> adminGet(Long id) {
    return adminRow(requireAny(id));
  }

  @Transactional
  public Map<String, Object> create(AuthUser actor, String title, String ip) {
    int nextOrder =
        courses.findByDeletedAtIsNullOrderBySortOrderAscIdAsc().stream()
            .mapToInt(Course::getSortOrder)
            .max()
            .orElse(-1)
            + 1;
    LocalDateTime now = Time.now();
    Course course = new Course();
    course.setTitle(title.trim());
    course.setDescription("");
    course.setStatus("DRAFT");
    course.setSortOrder(nextOrder);
    course.setSlug(slugs.unique(title, slug -> courses.existsBySlug(slug)));
    course.setCreatedAt(now);
    course.setUpdatedAt(now);
    course.setCreatedBy(actor.id());
    course.setUpdatedBy(actor.id());
    courses.save(course);
    quizzes.ensureCourseQuizzes(course.getId());
    audit.record(
        actor.id(),
        actor.email(),
        "CREATE",
        "course",
        String.valueOf(course.getId()),
        null,
        snap(course),
        ip);
    return adminRow(course);
  }

  @Transactional
  public Map<String, Object> update(AuthUser actor, Long id, Body request, String ip) {
    Course course = requireAny(id);
    if (course.getDeletedAt() != null) {
      throw new ApiException(400, "That course is deleted", "VALIDATION");
    }
    checkVersion(course, request.version());
    assertMayChangeLearningRules(
        actor,
        course,
        request.freePreviewModuleId(),
        request.videoCompletePercent(),
        request.readingMinRatio(),
        request.readingWpm(),
        request.requireLessonsForQuiz(),
        request.sequentialModules(),
        request.requireAllQuizzesForFinal());
    Map<String, Object> before = snap(course);
    course.setTitle(request.title().trim());
    course.setSubtitle(blankToNull(request.subtitle()));
    course.setDescription(request.description() == null ? "" : request.description().trim());
    if (request.level() != null && !request.level().isBlank()) {
      if (!List.of("BEGINNER", "INTERMEDIATE", "ADVANCED").contains(request.level())) {
        throw new ApiException(400, "Level is not valid", "VALIDATION");
      }
      course.setLevel(request.level());
    } else {
      course.setLevel(null);
    }
    course.setEstimatedHours(request.estimatedHours());
    course.setProductTag(blankToNull(request.productTag()));
    if (request.coverMediaId() != null) {
      mediaAssets
          .findById(request.coverMediaId())
          .orElseThrow(() -> new ApiException(400, "Cover image was not found", "VALIDATION"));
    }
    course.setCoverMediaId(request.coverMediaId());
    if (request.freePreviewModuleId() != null) {
      CourseNode preview =
          nodes
              .findById(request.freePreviewModuleId())
              .orElseThrow(
                  () -> new ApiException(400, "Preview module was not found", "VALIDATION"));
      if (!preview.getCourse().getId().equals(id)) {
        throw new ApiException(400, "Preview module must belong to this course", "VALIDATION");
      }
      course.setFreePreviewModuleId(request.freePreviewModuleId());
    } else {
      course.setFreePreviewModuleId(null);
    }
    if (request.introVideoType() != null) {
      applyIntroVideo(
          course,
          request.introVideoType(),
          request.introVideoUrl(),
          request.introVideoMediaId(),
          request.introVideoPosterMediaId(),
          request.introVideoTitle(),
          request.introVideoDurationSeconds());
    }
    if (request.videoCompletePercent() != null) {
      if (request.videoCompletePercent() < 1 || request.videoCompletePercent() > 100) {
        throw new ApiException(400, "Video complete percent must be between 1 and 100", "VALIDATION");
      }
      course.setVideoCompletePercent(request.videoCompletePercent());
    }
    if (request.readingMinRatio() != null) {
      if (request.readingMinRatio().compareTo(BigDecimal.ZERO) <= 0
          || request.readingMinRatio().compareTo(BigDecimal.ONE) > 0) {
        throw new ApiException(400, "Reading minimum ratio must be between 0 and 1", "VALIDATION");
      }
      course.setReadingMinRatio(request.readingMinRatio());
    }
    if (request.readingWpm() != null) {
      if (request.readingWpm() < 60 || request.readingWpm() > 600) {
        throw new ApiException(400, "Reading speed is out of range", "VALIDATION");
      }
      course.setReadingWpm(request.readingWpm());
    }
    if (request.requireLessonsForQuiz() != null) {
      course.setRequireLessonsForQuiz(request.requireLessonsForQuiz());
    }
    if (request.sequentialModules() != null) {
      course.setSequentialModules(request.sequentialModules());
    }
    if (request.requireAllQuizzesForFinal() != null) {
      course.setRequireAllQuizzesForFinal(request.requireAllQuizzesForFinal());
    }
    if (request.seriesPage() != null) {
      applySeriesPage(course, id, request.seriesPage());
    }
    String slug = request.slug();
    String title = request.title();
    String nextSlug = slug == null || slug.isBlank() ? slugs.slugify(title) : slug.trim();
    if (!SLUG.matcher(nextSlug).matches() || nextSlug.length() > 120) {
      throw new ApiException(
          400, "Slug must be short lowercase words separated by hyphens", "VALIDATION");
    }
    if (!nextSlug.equals(course.getSlug())) {
      if (courses.existsBySlugAndIdNot(nextSlug, id)) {
        throw new ApiException(400, "That slug is already in use", "VALIDATION");
      }
      if ("PUBLISHED".equals(course.getStatus())) {
        recordRedirect(course.getSlug(), course.getId());
      }
      course.setSlug(nextSlug);
    }
    bump(course, actor.id());
    courses.save(course);
    audit.record(
        actor.id(),
        actor.email(),
        "UPDATE",
        "course",
        String.valueOf(id),
        before,
        snap(course),
        ip);
    evictPublicCache();
    return adminRow(course);
  }

  private void applyIntroVideo(
      Course course,
      String introVideoType,
      String introVideoUrl,
      Long introVideoMediaId,
      Long introVideoPosterMediaId,
      String introVideoTitle,
      Integer introVideoDurationSeconds) {
    String type =
        introVideoType == null || introVideoType.isBlank()
            ? "NONE"
            : introVideoType.trim().toUpperCase();
    if (!List.of("NONE", "LINK", "UPLOAD").contains(type)) {
      throw new ApiException(400, "Intro video type is not valid", "VALIDATION");
    }
    String title = blankToNull(introVideoTitle);
    if (title != null && title.length() > 120) {
      throw new ApiException(400, "Intro video title is too long", "VALIDATION");
    }
    if (introVideoDurationSeconds != null
        && (introVideoDurationSeconds < 0 || introVideoDurationSeconds > 86400)) {
      throw new ApiException(400, "Intro video duration is out of range", "VALIDATION");
    }
    Long posterId = introVideoPosterMediaId;
    if (posterId != null) {
      var poster =
          mediaAssets
              .findById(posterId)
              .orElseThrow(() -> new ApiException(400, "Poster image was not found", "VALIDATION"));
      if (!"READY".equals(poster.getStatus()) || !"IMAGE".equals(poster.getKind())) {
        throw new ApiException(400, "Poster must be a ready image", "VALIDATION");
      }
    }
    course.setIntroVideoTitle(title);
    course.setIntroVideoDurationSeconds(introVideoDurationSeconds);
    course.setIntroVideoPosterMediaId(posterId);
    switch (type) {
      case "NONE" -> {
        course.setIntroVideoType("NONE");
        course.setIntroVideoUrl(null);
        course.setIntroVideoMediaId(null);
      }
      case "LINK" -> {
        if (introVideoUrl == null || introVideoUrl.isBlank()) {
          throw new ApiException(400, "Paste a YouTube or Vimeo URL", "VALIDATION");
        }
        VideoUrls.Parsed parsed = VideoUrls.parse(introVideoUrl);
        if (!"YOUTUBE".equals(parsed.provider()) && !"VIMEO".equals(parsed.provider())) {
          throw new ApiException(400, "Intro video link must be YouTube or Vimeo", "VALIDATION");
        }
        course.setIntroVideoType("LINK");
        course.setIntroVideoUrl(parsed.url());
        course.setIntroVideoMediaId(null);
      }
      case "UPLOAD" -> {
        if (introVideoMediaId == null) {
          throw new ApiException(400, "Choose an uploaded video", "VALIDATION");
        }
        var video =
            mediaAssets
                .findById(introVideoMediaId)
                .orElseThrow(() -> new ApiException(400, "Intro video was not found", "VALIDATION"));
        if (!"READY".equals(video.getStatus()) || !"VIDEO".equals(video.getKind())) {
          throw new ApiException(400, "Intro media must be a ready video", "VALIDATION");
        }
        course.setIntroVideoType("UPLOAD");
        course.setIntroVideoUrl(null);
        course.setIntroVideoMediaId(introVideoMediaId);
      }
      default -> throw new ApiException(400, "Intro video type is not valid", "VALIDATION");
    }
  }

  @Transactional
  public Map<String, Object> publish(AuthUser actor, Long id, String ip) {
    Course course = requireActive(id);
    course.setStatus("PUBLISHED");
    bump(course, actor.id());
    courses.save(course);
    audit.record(
        actor.id(), actor.email(), "PUBLISH", "course", String.valueOf(id), null, snap(course), ip);
    evictPublicCache();
    return adminRow(course);
  }

  @Transactional
  public Map<String, Object> unpublish(AuthUser actor, Long id, String ip) {
    Course course = requireActive(id);
    course.setStatus("DRAFT");
    bump(course, actor.id());
    courses.save(course);
    audit.record(
        actor.id(),
        actor.email(),
        "UNPUBLISH",
        "course",
        String.valueOf(id),
        null,
        snap(course),
        ip);
    evictPublicCache();
    return adminRow(course);
  }

  @Transactional
  public List<Map<String, Object>> reorder(AuthUser actor, List<Long> ids, String ip) {
    if (ids == null || ids.isEmpty()) {
      throw new ApiException(400, "Course order is required", "VALIDATION");
    }
    List<Course> active = courses.findByDeletedAtIsNullOrderBySortOrderAscIdAsc();
    Map<Long, Course> byId = new LinkedHashMap<>();
    for (Course course : active) {
      byId.put(course.getId(), course);
    }
    if (ids.size() != byId.size() || !byId.keySet().containsAll(ids)) {
      throw new ApiException(400, "Course order must include every active course", "VALIDATION");
    }
    int order = 0;
    for (Long id : ids) {
      Course course = byId.get(id);
      course.setSortOrder(order++);
      course.setUpdatedAt(Time.now());
      course.setUpdatedBy(actor.id());
    }
    courses.saveAll(byId.values());
    audit.record(
        actor.id(),
        actor.email(),
        "REORDER",
        "course",
        null,
        null,
        Map.of("ids", ids),
        ip);
    evictPublicCache();
    return adminList(false);
  }

  @Transactional
  public Map<String, Object> duplicate(
      AuthUser actor, Long id, boolean includeModules, String ip) {
    Course source = requireActive(id);
    Course copy = new Course();
    copy.setTitle(source.getTitle() + " copy");
    copy.setSubtitle(source.getSubtitle());
    copy.setDescription(source.getDescription());
    copy.setCoverMediaId(source.getCoverMediaId());
    copy.setLevel(source.getLevel());
    copy.setEstimatedHours(source.getEstimatedHours());
    copy.setProductTag(source.getProductTag());
    copy.setVideoCompletePercent(source.getVideoCompletePercent());
    copy.setReadingMinRatio(source.getReadingMinRatio());
    copy.setReadingWpm(source.getReadingWpm());
    copy.setRequireLessonsForQuiz(source.isRequireLessonsForQuiz());
    copy.setSequentialModules(source.isSequentialModules());
    copy.setRequireAllQuizzesForFinal(source.isRequireAllQuizzesForFinal());
    copySeriesPage(source, copy);
    copy.setStatus("DRAFT");
    int nextOrder =
        courses.findByDeletedAtIsNullOrderBySortOrderAscIdAsc().stream()
            .mapToInt(Course::getSortOrder)
            .max()
            .orElse(-1)
            + 1;
    copy.setSortOrder(nextOrder);
    copy.setSlug(
        slugs.unique(
            source.getTitle() + " copy", slug -> courses.existsBySlug(slug)));
    LocalDateTime now = Time.now();
    copy.setCreatedAt(now);
    copy.setUpdatedAt(now);
    copy.setCreatedBy(actor.id());
    copy.setUpdatedBy(actor.id());
    courses.save(copy);
    int moduleCount = 0;
    if (includeModules) {
      moduleCount = content.copyAllModules(actor, source.getId(), copy.getId(), ip);
    }
    audit.record(
        actor.id(),
        actor.email(),
        "DUPLICATE",
        "course",
        String.valueOf(copy.getId()),
        Map.of("sourceId", id),
        Map.of("includeModules", includeModules, "modulesCopied", moduleCount),
        ip);
    evictPublicCache();
    return adminRow(copy);
  }

  @Transactional
  public Map<String, Object> softDelete(AuthUser actor, Long id, String ip) {
    Course course = requireActive(id);
    if ("PUBLISHED".equals(course.getStatus())) {
      throw new ApiException(400, "Unpublish the course before deleting it", "VALIDATION");
    }
    long moduleCount = nodes.countByCourseIdAndDeletedAtIsNull(id);
    course.setDeletedAt(Time.now());
    bump(course, actor.id());
    courses.save(course);
    audit.record(
        actor.id(),
        actor.email(),
        "DELETE",
        "course",
        String.valueOf(id),
        null,
        Map.of("permanent", false, "moduleCount", moduleCount),
        ip);
    evictPublicCache();
    return Map.of("id", id, "moduleCount", moduleCount);
  }

  @Transactional
  public Map<String, Object> restore(AuthUser actor, Long id, String ip) {
    Course course = requireAny(id);
    if (course.getDeletedAt() == null) {
      throw new ApiException(400, "That course is not deleted", "VALIDATION");
    }
    course.setDeletedAt(null);
    bump(course, actor.id());
    courses.save(course);
    audit.record(
        actor.id(),
        actor.email(),
        "RESTORE",
        "course",
        String.valueOf(id),
        null,
        snap(course),
        ip);
    evictPublicCache();
    return adminRow(course);
  }

  @Transactional
  public void permanentDelete(AuthUser actor, Long id, String ip) {
    if (!actor.hasRole("SUPER_ADMIN")) {
      throw new ApiException(403, "Only a super admin can permanently delete a course", null);
    }
    Course course = requireAny(id);
    if (course.getDeletedAt() == null) {
      throw new ApiException(400, "Only deleted courses can be purged", "VALIDATION");
    }
    content.purgeAllModules(id);
    redirects.findByOldSlug(course.getSlug()).ifPresent(redirects::delete);
    courses.delete(course);
    audit.record(
        actor.id(),
        actor.email(),
        "DELETE",
        "course",
        String.valueOf(id),
        snap(course),
        Map.of("permanent", true),
        ip);
    evictPublicCache();
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> publicList() {
    List<Course> published =
        new ArrayList<>(
            courses.findByStatusAndDeletedAtIsNullOrderBySortOrderAscIdAsc("PUBLISHED"));
    published.sort(
        Comparator.comparing(Course::getSeriesNumber, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparingInt(Course::getSortOrder)
            .thenComparing(Course::getId));
    List<Map<String, Object>> body = new ArrayList<>();
    for (Course course : published) {
      body.add(publicCard(course));
    }
    return body;
  }

  @Transactional(readOnly = true)
  public boolean slugTaken(String slug, Long excludeId) {
    if (excludeId == null) {
      return courses.existsBySlug(slug);
    }
    return courses.existsBySlugAndIdNot(slug, excludeId);
  }

  /** Old published slugs map to the course's current slug (for 301 redirects). */
  @Transactional(readOnly = true)
  public Optional<String> redirectSlug(String slug) {
    return redirects
        .findByOldSlug(slug)
        .flatMap(row -> courses.findById(row.getCourseId()))
        .filter(course -> course.getDeletedAt() == null)
        .filter(course -> "PUBLISHED".equals(course.getStatus()))
        .map(Course::getSlug)
        .filter(current -> !current.equals(slug));
  }

  private Map<String, Object> adminRow(Course course) {
    long modules = nodes.countByCourseIdAndDeletedAtIsNull(course.getId());
    long published = nodes.countByCourseIdAndStatusAndDeletedAtIsNull(course.getId(), "PUBLISHED");
    long drafts = nodes.countByCourseIdAndStatusAndDeletedAtIsNull(course.getId(), "DRAFT");
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", course.getId());
    row.put("slug", course.getSlug());
    row.put("title", course.getTitle());
    row.put("subtitle", course.getSubtitle());
    row.put("description", course.getDescription());
    row.put("coverMediaId", course.getCoverMediaId());
    if (course.getCoverMediaId() != null) {
      mediaAssets
          .findById(course.getCoverMediaId())
          .ifPresent(asset -> row.put("coverImageUrl", "/api/media/" + asset.getPublicKey()));
    }
    row.put("level", course.getLevel());
    row.put("estimatedHours", course.getEstimatedHours());
    row.put("productTag", course.getProductTag());
    row.put("status", course.getStatus());
    row.put("sortOrder", course.getSortOrder());
    row.put("freePreviewModuleId", course.getFreePreviewModuleId());
    row.put("introVideoType", course.getIntroVideoType());
    row.put("introVideoUrl", course.getIntroVideoUrl());
    row.put("introVideoMediaId", course.getIntroVideoMediaId());
    row.put("introVideoPosterMediaId", course.getIntroVideoPosterMediaId());
    row.put("introVideoTitle", course.getIntroVideoTitle());
    row.put("introVideoDurationSeconds", course.getIntroVideoDurationSeconds());
    if (course.getIntroVideoMediaId() != null) {
      mediaAssets
          .findById(course.getIntroVideoMediaId())
          .ifPresent(
              asset -> {
                row.put("introVideoMediaKey", asset.getPublicKey());
                row.put("introVideoMediaUrl", "/api/media/" + asset.getPublicKey() + "/stream");
              });
    }
    if (course.getIntroVideoPosterMediaId() != null) {
      mediaAssets
          .findById(course.getIntroVideoPosterMediaId())
          .ifPresent(
              asset -> {
                row.put("introVideoPosterKey", asset.getPublicKey());
                row.put("introVideoPosterUrl", "/api/media/" + asset.getPublicKey());
              });
    }
    row.put("deletedAt", course.getDeletedAt());
    row.put("updatedAt", course.getUpdatedAt());
    row.put("version", course.getVersion());
    row.put("videoCompletePercent", course.getVideoCompletePercent());
    row.put("readingMinRatio", course.getReadingMinRatio());
    row.put("readingWpm", course.getReadingWpm());
    row.put("requireLessonsForQuiz", course.isRequireLessonsForQuiz());
    row.put("sequentialModules", course.isSequentialModules());
    row.put("requireAllQuizzesForFinal", course.isRequireAllQuizzesForFinal());
    row.put("modules", modules);
    row.put("published", published);
    row.put("drafts", drafts);
    pageFields.putOnMap(row, course, courses);
    return row;
  }

  private Map<String, Object> publicCard(Course course) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", course.getId());
    row.put("slug", course.getSlug());
    row.put("title", course.getTitle());
    row.put("subtitle", course.getSubtitle());
    row.put("description", course.getDescription());
    row.put("level", course.getLevel());
    row.put("estimatedHours", course.getEstimatedHours());
    row.put("productTag", course.getProductTag());
    row.put(
        "moduleCount",
        nodes.countByCourseIdAndStatusAndDeletedAtIsNull(course.getId(), "PUBLISHED"));
    if (course.getCoverMediaId() != null) {
      mediaAssets
          .findById(course.getCoverMediaId())
          .ifPresent(asset -> row.put("coverImageUrl", "/api/media/" + asset.getPublicKey()));
    }
    pageFields.putOnMap(row, course, courses);
    return row;
  }

  private void applySeriesPage(Course course, Long id, SeriesPage series) {
    course.setSeriesNumber(series.seriesNumber());
    course.setTrack(pageFields.optionalTrack(series.track()));
    course.setTagline(pageFields.sanitizePlain(series.tagline()));
    course.setShortLine(pageFields.sanitizePlain(series.shortLine()));
    course.setAccentColor(pageFields.sanitizePlain(series.accentColor()));
    if (series.seriesStatus() != null) {
      course.setSeriesStatus(pageFields.requireSeriesStatus(series.seriesStatus()));
    }
    course.setDurationWeeks(series.durationWeeks());
    course.setAudience(pageFields.optionalAudience(series.audience()));
    String journeyType = pageFields.optionalJourneyType(series.journeyType());
    course.setJourneyType(journeyType);
    course.setKeyFacts(pageFields.parseKeyFacts(series.keyFacts()));
    course.setWorkflowSteps(pageFields.parseWorkflowSteps(series.workflowSteps()));
    course.setOutcomes(pageFields.parseOutcomes(series.outcomes()));
    course.setJourney(pageFields.parseJourney(journeyType, series.journey()));
    course.setTiers(pageFields.parseTiers(series.tiers()));
    course.setKitItems(pageFields.parseKitItems(series.kitItems()));
    course.setTools(pageFields.parseTools(series.tools()));
    course.setBenchType(pageFields.optionalBenchType(series.benchType()));
    if (series.benchModelMediaId() != null) {
      mediaAssets
          .findById(series.benchModelMediaId())
          .orElseThrow(() -> new ApiException(400, "Bench model media was not found", "VALIDATION"));
    }
    course.setBenchModelMediaId(series.benchModelMediaId());
    course.setBenchTour(pageFields.parseBenchTour(series.benchTour()));
    course.setBenchTourUrl(pageFields.validateBenchTourUrl(series.benchTourUrl()));
    if (series.diagramMediaId() != null) {
      mediaAssets
          .findById(series.diagramMediaId())
          .orElseThrow(() -> new ApiException(400, "Diagram media was not found", "VALIDATION"));
    }
    course.setDiagramMediaId(series.diagramMediaId());
    course.setDiagramLabels(pageFields.parseDiagramLabels(series.diagramLabels()));
    course.setFaq(pageFields.parseFaq(series.faq()));
    if (series.nextCourseId() != null) {
      if (series.nextCourseId().equals(id)) {
        throw new ApiException(400, "Next course cannot be the same course", "VALIDATION");
      }
      courses
          .findByIdAndDeletedAtIsNull(series.nextCourseId())
          .orElseThrow(() -> new ApiException(400, "Next course was not found", "VALIDATION"));
    }
    course.setNextCourseId(series.nextCourseId());
    requireMediaIfPresent(series.heroMediaId(), "Hero media was not found");
    course.setHeroMediaId(series.heroMediaId());
    requireMediaIfPresent(series.heroVideoMediaId(), "Hero video media was not found");
    course.setHeroVideoMediaId(series.heroVideoMediaId());
    course.setGallery(pageFields.parseGallery(series.gallery()));
    course.setIncludedItems(pageFields.parseIncludedItems(series.includedItems()));
    course.setExperiments(pageFields.parseExperiments(series.experiments()));
    course.setProductSpecs(pageFields.parseProductSpecs(series.productSpecs()));
    course.setProductDownloads(pageFields.parseProductDownloads(series.productDownloads()));
    course.setRelatedLabIds(pageFields.parseRelatedLabIds(series.relatedLabIds()));
    course.setOverviewText(pageFields.sanitizePlain(series.overviewText(), 20000));
    requireMediaIfPresent(series.overviewMediaId(), "Overview media was not found");
    course.setOverviewMediaId(series.overviewMediaId());
  }

  private void requireMediaIfPresent(Long mediaId, String missingMessage) {
    if (mediaId == null) {
      return;
    }
    mediaAssets
        .findById(mediaId)
        .orElseThrow(() -> new ApiException(400, missingMessage, "VALIDATION"));
  }

  private static void copySeriesPage(Course source, Course copy) {
    copy.setSeriesNumber(source.getSeriesNumber());
    copy.setTrack(source.getTrack());
    copy.setTagline(source.getTagline());
    copy.setShortLine(source.getShortLine());
    copy.setAccentColor(source.getAccentColor());
    copy.setSeriesStatus(source.getSeriesStatus());
    copy.setDurationWeeks(source.getDurationWeeks());
    copy.setAudience(source.getAudience());
    copy.setKeyFacts(source.getKeyFacts());
    copy.setWorkflowSteps(source.getWorkflowSteps());
    copy.setOutcomes(source.getOutcomes());
    copy.setJourneyType(source.getJourneyType());
    copy.setJourney(source.getJourney());
    copy.setTiers(source.getTiers());
    copy.setKitItems(source.getKitItems());
    copy.setTools(source.getTools());
    copy.setBenchType(source.getBenchType());
    copy.setBenchModelMediaId(source.getBenchModelMediaId());
    copy.setBenchTour(source.getBenchTour());
    copy.setBenchTourUrl(source.getBenchTourUrl());
    copy.setDiagramMediaId(source.getDiagramMediaId());
    copy.setDiagramLabels(source.getDiagramLabels());
    copy.setFaq(source.getFaq());
    copy.setNextCourseId(null);
    copy.setHeroMediaId(source.getHeroMediaId());
    copy.setHeroVideoMediaId(source.getHeroVideoMediaId());
    copy.setGallery(source.getGallery());
    copy.setIncludedItems(source.getIncludedItems());
    copy.setExperiments(source.getExperiments());
    copy.setProductSpecs(source.getProductSpecs());
    copy.setProductDownloads(source.getProductDownloads());
    copy.setRelatedLabIds(source.getRelatedLabIds());
    copy.setOverviewText(source.getOverviewText());
    copy.setOverviewMediaId(source.getOverviewMediaId());
  }

  private void recordRedirect(String oldSlug, Long courseId) {
    if (oldSlug == null || oldSlug.isBlank()) {
      return;
    }
    CourseSlugRedirect row =
        redirects.findByOldSlug(oldSlug).orElseGet(CourseSlugRedirect::new);
    row.setOldSlug(oldSlug);
    row.setCourseId(courseId);
    row.setCreatedAt(Time.now());
    redirects.save(row);
  }

  Course requireAny(Long id) {
    return courses.findById(id).orElseThrow(this::missing);
  }

  Course requireActive(Long id) {
    return courses
        .findByIdAndDeletedAtIsNull(id)
        .orElseThrow(this::missing);
  }

  @Transactional(readOnly = true)
  public Course requirePublishedBySlug(String slug) {
    return courses
        .findBySlugAndDeletedAtIsNull(slug)
        .filter(course -> "PUBLISHED".equals(course.getStatus()))
        .orElseThrow(this::missing);
  }

  /** Content ADMIN cannot change access/learning rules; only SUPER_ADMIN may. */
  private void assertMayChangeLearningRules(
      AuthUser actor,
      Course course,
      Long freePreviewModuleId,
      Integer videoCompletePercent,
      BigDecimal readingMinRatio,
      Integer readingWpm,
      Boolean requireLessonsForQuiz,
      Boolean sequentialModules,
      Boolean requireAllQuizzesForFinal) {
    if (actor.hasRole("SUPER_ADMIN")) {
      return;
    }
    boolean changing =
        (freePreviewModuleId == null
                ? course.getFreePreviewModuleId() != null
                : !freePreviewModuleId.equals(course.getFreePreviewModuleId()))
            || (videoCompletePercent != null
                && videoCompletePercent != course.getVideoCompletePercent())
            || (readingMinRatio != null
                && course.getReadingMinRatio() != null
                && readingMinRatio.compareTo(course.getReadingMinRatio()) != 0)
            || (readingMinRatio != null && course.getReadingMinRatio() == null)
            || (readingWpm != null && !readingWpm.equals(course.getReadingWpm()))
            || (requireLessonsForQuiz != null
                && requireLessonsForQuiz != course.isRequireLessonsForQuiz())
            || (sequentialModules != null && sequentialModules != course.isSequentialModules())
            || (requireAllQuizzesForFinal != null
                && requireAllQuizzesForFinal != course.isRequireAllQuizzesForFinal());
    if (changing) {
      throw new ApiException(403, "Only a super admin can change learning rules", null);
    }
  }

  private void checkVersion(Course course, Integer version) {
    if (version == null || version != course.getVersion()) {
      throw new ApiException(409, "This was changed by someone else, reload?", "CONFLICT");
    }
  }

  private void bump(Course course, Long actorId) {
    course.setUpdatedBy(actorId);
    course.setUpdatedAt(Time.now());
  }

  private Map<String, Object> snap(Course course) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("title", course.getTitle());
    row.put("slug", course.getSlug());
    row.put("status", course.getStatus());
    row.put("productTag", course.getProductTag());
    row.put("introVideoType", course.getIntroVideoType());
    row.put("introVideoUrl", course.getIntroVideoUrl());
    row.put("introVideoMediaId", course.getIntroVideoMediaId());
    return row;
  }

  private ApiException missing() {
    return new ApiException(404, "That course does not exist", null);
  }

  private void evictPublicCache() {
    Cache cache = cacheManager.getCache(ContentService.CACHE);
    if (cache != null) {
      cache.clear();
    }
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}