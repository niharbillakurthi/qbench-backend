package com.qbitforce.learning.progress;

import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.Course;
import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.content.ModuleNoteRepository;
import com.qbitforce.learning.content.ModuleNoteVersion;
import com.qbitforce.learning.quiz.Quiz;
import com.qbitforce.learning.quiz.QuizAttemptRepository;
import com.qbitforce.learning.quiz.QuizRepository;
import com.qbitforce.learning.quiz.QuizService;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.RateLimiterService;
import com.qbitforce.learning.students.StudentAccessEvents;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProgressService {

  public static final String LOCK_PREVIOUS_QUIZ = "MODULE_LOCKED_PREVIOUS_QUIZ";
  public static final String QUIZ_LOCKED_LESSONS = "QUIZ_LOCKED_LESSONS_INCOMPLETE";
  public static final String FINAL_LOCKED_QUIZZES = "FINAL_LOCKED_QUIZZES_INCOMPLETE";

  private final LessonProgressRepository lessons;
  private final CourseProgressRepository courses;
  private final ModuleUnlockRepository unlocks;
  private final CourseNodeRepository nodes;
  private final CourseRepository courseRepo;
  private final ModuleNoteRepository notes;
  private final CourseAccessService access;
  private final RateLimiterService rateLimiter;
  private final QuizRepository quizzes;
  private final QuizAttemptRepository attempts;
  private final StudentAccessEvents events;
  private final AuditService audit;

  public ProgressService(
      LessonProgressRepository lessons,
      CourseProgressRepository courses,
      ModuleUnlockRepository unlocks,
      CourseNodeRepository nodes,
      CourseRepository courseRepo,
      ModuleNoteRepository notes,
      CourseAccessService access,
      RateLimiterService rateLimiter,
      QuizRepository quizzes,
      QuizAttemptRepository attempts,
      StudentAccessEvents events,
      AuditService audit) {
    this.lessons = lessons;
    this.courses = courses;
    this.unlocks = unlocks;
    this.nodes = nodes;
    this.courseRepo = courseRepo;
    this.notes = notes;
    this.access = access;
    this.rateLimiter = rateLimiter;
    this.quizzes = quizzes;
    this.attempts = attempts;
    this.events = events;
    this.audit = audit;
  }

  @Transactional
  public Map<String, Object> applyEvents(AuthUser user, Long moduleId, Map<String, Object> body) {
    AuthUser viewer = requireStudent(user);
    CourseNode node = requireLesson(moduleId);
    Course course = node.getCourse();
    if (!access.canViewContent(viewer, course, node)) {
      throw new ApiException(403, "You do not have access to this lesson", null);
    }
    if (!isUnderUnlockedRoot(viewer, course, node)) {
      throw new ApiException(403, "Complete the previous module quiz to unlock this lesson", LOCK_PREVIOUS_QUIZ);
    }

    LocalDateTime now = Time.now();
    LessonProgress row =
        lessons
            .findByUserIdAndModuleId(viewer.id(), moduleId)
            .orElseGet(
                () -> {
                  LessonProgress created = new LessonProgress();
                  created.setUserId(viewer.id());
                  created.setModuleId(moduleId);
                  created.setFirstOpenedAt(now);
                  return created;
                });

    LessonContentProfile profile = contentProfile(course, moduleId);
    if (row.getExpectedReadingSeconds() == 0 && profile.expectedReadingSeconds() > 0) {
      row.setExpectedReadingSeconds(profile.expectedReadingSeconds());
    }

    boolean hadVideoDelta = false;
    boolean hadReadingDelta = false;

    if (body != null && body.get("video") instanceof Map<?, ?> videoMap) {
      @SuppressWarnings("unchecked")
      Map<String, Object> video = (Map<String, Object>) videoMap;
      hadVideoDelta = applyVideo(row, video, now);
    }
    if (body != null && body.get("reading") instanceof Map<?, ?> readingMap) {
      @SuppressWarnings("unchecked")
      Map<String, Object> reading = (Map<String, Object>) readingMap;
      rateLimiter.checkProgressHeartbeat(viewer.id());
      hadReadingDelta = applyReading(row, reading);
    }

    if (row.getFirstOpenedAt() == null) {
      row.setFirstOpenedAt(now);
    }
    row.setLastSeenAt(now);

    boolean completedBefore = row.isComplete();
    maybeComplete(row, course, profile, "AUTO");
    lessons.save(row);

    CourseProgress courseRow = recomputeCourseProgress(viewer.id(), course.getId(), moduleId, now);

    if (!completedBefore && row.isComplete()) {
      events.publishProgress(viewer.id(), course.getId(), lessonMap(row, profile));
    }
  if (hadVideoDelta || hadReadingDelta) {
      events.publishProgress(viewer.id(), course.getId(), courseProgressMap(courseRow));
    }

    Map<String, Object> response = new LinkedHashMap<>();
    response.put("lesson", lessonMap(row, profile));
    response.put("course", courseProgressMap(courseRow));
    return response;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> courseProgress(AuthUser user, Long courseId) {
    AuthUser viewer = requireStudent(user);
    requireCourseAccess(viewer, courseId);
    CourseProgress row = courses.findByUserIdAndCourseId(viewer.id(), courseId).orElse(null);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("course", courseProgressMap(row));
    body.put("lessons", lessonStatuses(viewer.id(), courseId));
    body.put("modules", moduleGateStatuses(viewer.id(), courseId));
    return body;
  }

  @Transactional
  public void onQuizPassed(AuthUser user, Quiz quiz) {
    if (user == null) {
      return;
    }
    Long userId = user.id();
    CourseProgress row = recomputeCourseProgress(userId, quiz.getCourseId(), quiz.getModuleId(), Time.now());
    events.publishProgress(userId, quiz.getCourseId(), courseProgressMap(row));
    if (quiz.getModuleId() != null) {
      Course course =
          courseRepo
              .findById(quiz.getCourseId())
              .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
      CourseNode next = nextRootAfter(quiz.getModuleId(), quiz.getCourseId());
      if (next != null
          && isRootUnlocked(userId, course, next)
          && !eventsAlreadyUnlocked(userId, next.getId())) {
        events.publishModuleUnlocked(userId, quiz.getCourseId(), next.getId());
      }
    }
  }

  @Transactional
  public Map<String, Object> adminUnlock(
      AuthUser actor, Long userId, Long rootModuleId, String reason, String ip) {
    CourseNode module = requireRootModule(rootModuleId);
    if (reason == null || reason.isBlank()) {
      throw new ApiException(400, "A reason is required", "VALIDATION");
    }
    if (unlocks.existsByUserIdAndModuleId(userId, rootModuleId)) {
      return Map.of("moduleId", rootModuleId, "unlocked", true);
    }
    ModuleUnlock row = new ModuleUnlock();
    row.setUserId(userId);
    row.setModuleId(rootModuleId);
    row.setUnlockedBy(actor.id());
    row.setReason(reason.trim());
    row.setCreatedAt(Time.now());
    unlocks.save(row);
    audit.record(
        actor.id(),
        actor.email(),
        "UNLOCK_MODULE",
        "module_unlock",
        String.valueOf(rootModuleId),
        null,
        Map.of("userId", userId, "reason", reason.trim()),
        ip);
    events.publishModuleUnlocked(userId, module.getCourse().getId(), rootModuleId);
    return Map.of("moduleId", rootModuleId, "unlocked", true);
  }

  @Transactional(readOnly = true)
  public boolean isUnderUnlockedRoot(AuthUser viewer, Course course, CourseNode node) {
    if (isStaff(viewer) || !course.isSequentialModules()) {
      return true;
    }
    Long rootId = rootId(node);
    return isRootUnlocked(viewer.id(), course, nodes.findById(rootId).orElse(node));
  }

  @Transactional(readOnly = true)
  public String contentLockReason(AuthUser viewer, Course course, CourseNode node) {
    if (viewer == null || isStaff(viewer)) {
      return null;
    }
    if (!course.isSequentialModules()) {
      return null;
    }
    if (isUnderUnlockedRoot(viewer, course, node)) {
      return null;
    }
    return LOCK_PREVIOUS_QUIZ;
  }

  @Transactional(readOnly = true)
  public boolean moduleLessonsComplete(Long userId, Long rootModuleId) {
    CourseNode root = requireRootModule(rootModuleId);
    List<Long> lessonIds = lessonIdsUnderRoot(root);
    if (lessonIds.isEmpty()) {
      return true;
    }
    long completed = lessons.countCompleted(userId, lessonIds);
    return completed >= lessonIds.size();
  }

  @Transactional(readOnly = true)
  public boolean allModuleQuizzesPassed(Long userId, Long courseId) {
    Course course =
        courseRepo
            .findById(courseId)
            .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
    if (!course.isRequireAllQuizzesForFinal()) {
      return true;
    }
    for (Quiz quiz : quizzes.findByCourseIdAndKindOrderByIdAsc(courseId, QuizService.KIND_MODULE)) {
      if (!attempts.existsByUserIdAndQuizIdAndStatusAndPassedTrue(
          userId, quiz.getId(), "SUBMITTED")) {
        return false;
      }
    }
    return true;
  }

  @Transactional(readOnly = true)
  public String quizStartBlockReason(Long userId, Quiz quiz, Course course) {
    if (quiz.getModuleId() != null && course.isRequireLessonsForQuiz()) {
      if (!moduleLessonsComplete(userId, quiz.getModuleId())) {
        return QUIZ_LOCKED_LESSONS;
      }
    }
    if (QuizService.KIND_FINAL.equals(quiz.getKind()) && course.isRequireAllQuizzesForFinal()) {
      if (!allModuleQuizzesPassed(userId, quiz.getCourseId())) {
        return FINAL_LOCKED_QUIZZES;
      }
    }
    return null;
  }

  @Transactional(readOnly = true)
  public String humanQuizBlockReason(String code) {
    if (code == null) {
      return null;
    }
    return switch (code) {
      case QUIZ_LOCKED_LESSONS -> "Complete all lessons in this module before taking the quiz";
      case FINAL_LOCKED_QUIZZES -> "Pass all module quizzes before taking the final quiz";
      default -> "This quiz is locked";
    };
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> studentLessonRows(Long userId, Long courseId) {
    return lessonStatuses(userId, courseId);
  }

  private boolean applyVideo(LessonProgress row, Map<String, Object> video, LocalDateTime now) {
    Integer duration = null;
    if (video.get("duration") instanceof Number number) {
      duration = Math.max(0, number.intValue());
    }
    if (duration != null && duration > 0) {
      row.setVideoDurationSeconds(duration);
    }
    int durationSeconds = row.getVideoDurationSeconds() == null ? 0 : row.getVideoDurationSeconds();
    List<List<Integer>> incoming = WatchedRanges.parseIncoming(video.get("ranges"), durationSeconds);
    if (incoming.isEmpty()) {
      return false;
    }
    List<List<Integer>> before = row.getWatchedRanges() == null ? List.of() : row.getWatchedRanges();
    int prevSeconds = WatchedRanges.uniqueWatchedSeconds(before, durationSeconds);
    List<List<Integer>> merged = WatchedRanges.merge(before, incoming);
    int nextSeconds = WatchedRanges.uniqueWatchedSeconds(merged, durationSeconds);
    // First report has no prior timestamp — allow up to one heartbeat (20s) of new watch.
    long elapsed =
        row.getLastSeenAt() == null
            ? 20
            : Math.max(0, Duration.between(row.getLastSeenAt(), now).getSeconds());
    if (nextSeconds - prevSeconds > elapsed + 1) {
      merged = before;
      nextSeconds = prevSeconds;
    }
    row.setWatchedRanges(merged);
    row.setVideoPercent(WatchedRanges.percent(merged, durationSeconds));
    return nextSeconds != prevSeconds;
  }

  private boolean applyReading(LessonProgress row, Map<String, Object> reading) {
    int delta = 0;
    if (reading.get("activeDelta") instanceof Number number) {
      delta = Math.max(0, Math.min(20, number.intValue()));
    }
    if (delta > 0) {
      row.setReadingActiveSeconds(row.getReadingActiveSeconds() + delta);
    }
    if (Boolean.TRUE.equals(reading.get("scrolledToEnd"))) {
      row.setScrolledToEnd(true);
    }
    return delta > 0 || Boolean.TRUE.equals(reading.get("scrolledToEnd"));
  }

  private void maybeComplete(
      LessonProgress row, Course course, LessonContentProfile profile, String source) {
    if (row.isComplete()) {
      return;
    }
    if (profile.emptyLesson()) {
      row.setCompletedAt(Time.now());
      row.setCompletionSource(source);
      return;
    }
    boolean videoOk = !profile.hasVideo() || videoRequirementMet(row, course);
    boolean readingOk = !profile.hasReading() || readingRequirementMet(row, course, profile);
    if (videoOk && readingOk) {
      row.setCompletedAt(Time.now());
      row.setCompletionSource(source);
    }
  }

  private boolean videoRequirementMet(LessonProgress row, Course course) {
    if (row.getVideoDurationSeconds() == null || row.getVideoDurationSeconds() <= 0) {
      return row.getVideoPercent().intValue() >= course.getVideoCompletePercent();
    }
    return row.getVideoPercent().compareTo(BigDecimal.valueOf(course.getVideoCompletePercent()))
        >= 0;
  }

  private boolean readingRequirementMet(
      LessonProgress row, Course course, LessonContentProfile profile) {
    if (!row.isScrolledToEnd()) {
      return false;
    }
    int expected = row.getExpectedReadingSeconds() > 0 ? row.getExpectedReadingSeconds() : profile.expectedReadingSeconds();
    if (expected <= 0) {
      return true;
    }
    int need =
        BigDecimal.valueOf(expected)
            .multiply(course.getReadingMinRatio())
            .setScale(0, RoundingMode.CEILING)
            .intValue();
    return row.getReadingActiveSeconds() >= need;
  }

  private CourseProgress recomputeCourseProgress(
      Long userId, Long courseId, Long lastModuleId, LocalDateTime now) {
    courseRepo
        .findById(courseId)
        .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
    List<Long> lessonIds = publishedLessonIds(courseId);
    long lessonsCompleted = lessons.countCompleted(userId, lessonIds);
    List<Quiz> moduleQuizzes =
        quizzes.findByCourseIdAndKindOrderByIdAsc(courseId, QuizService.KIND_MODULE);
    int quizzesPassed = 0;
    for (Quiz quiz : moduleQuizzes) {
      if (attempts.existsByUserIdAndQuizIdAndStatusAndPassedTrue(
          userId, quiz.getId(), "SUBMITTED")) {
        quizzesPassed++;
      }
    }
    boolean finalPassed =
        quizzes.findByCourseIdAndKind(courseId, QuizService.KIND_FINAL)
            .map(
                finalQuiz ->
                    attempts.existsByUserIdAndQuizIdAndStatusAndPassedTrue(
                        userId, finalQuiz.getId(), "SUBMITTED"))
            .orElse(false);

    int totalUnits = lessonIds.size() + moduleQuizzes.size() + 1;
    int doneUnits = (int) lessonsCompleted + quizzesPassed + (finalPassed ? 1 : 0);
    BigDecimal percent =
        totalUnits == 0
            ? BigDecimal.ZERO
            : BigDecimal.valueOf(doneUnits * 100.0 / totalUnits)
                .setScale(2, RoundingMode.HALF_UP);

    long activeSeconds = lessons.sumReadingSeconds(userId, lessonIds);

    CourseProgress row =
        courses
            .findByUserIdAndCourseId(userId, courseId)
            .orElseGet(
                () -> {
                  CourseProgress created = new CourseProgress();
                  created.setUserId(userId);
                  created.setCourseId(courseId);
                  return created;
                });
    row.setLessonsCompleted((int) lessonsCompleted);
    row.setLessonsTotal(lessonIds.size());
    row.setQuizzesPassed(quizzesPassed);
    row.setQuizzesTotal(moduleQuizzes.size());
    row.setFinalPassed(finalPassed);
    row.setPercent(percent);
    row.setActiveSecondsTotal((int) Math.min(Integer.MAX_VALUE, activeSeconds));
    row.setLastModuleId(lastModuleId);
    row.setLastActivityAt(now);
    if (quizzesPassed >= moduleQuizzes.size() && finalPassed && !moduleQuizzes.isEmpty()) {
      if (row.getCompletedAt() == null) {
        row.setCompletedAt(now);
      }
    } else {
      row.setCompletedAt(null);
    }
    return courses.save(row);
  }

  private List<Map<String, Object>> lessonStatuses(Long userId, Long courseId) {
    List<Long> ids = publishedLessonIds(courseId);
    Map<Long, LessonProgress> byModule =
        lessons.findByUserIdAndModuleIdIn(userId, ids).stream()
            .collect(Collectors.toMap(LessonProgress::getModuleId, row -> row));
    Course course = courseRepo.findById(courseId).orElseThrow();
    List<Map<String, Object>> rows = new ArrayList<>();
    for (Long moduleId : ids) {
      LessonProgress row = byModule.get(moduleId);
      LessonContentProfile profile = contentProfile(course, moduleId);
      rows.add(lessonMap(row, moduleId, profile));
    }
    return rows;
  }

  private List<Map<String, Object>> moduleGateStatuses(Long userId, Long courseId) {
    Course course = courseRepo.findById(courseId).orElseThrow();
    List<CourseNode> roots = rootModules(courseId);
    Set<Long> unlocked =
        unlocks.findByUserIdAndModuleIdIn(
                userId, roots.stream().map(CourseNode::getId).toList())
            .stream()
            .map(ModuleUnlock::getModuleId)
            .collect(Collectors.toSet());
    List<Map<String, Object>> rows = new ArrayList<>();
    for (int i = 0; i < roots.size(); i++) {
      CourseNode root = roots.get(i);
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("moduleId", root.getId());
      row.put("title", root.getTitle());
      boolean open =
          i == 0
              || !course.isSequentialModules()
              || unlocked.contains(root.getId())
              || isRootUnlocked(userId, course, root);
      row.put("unlocked", open);
      if (!open) {
        row.put("lockReason", LOCK_PREVIOUS_QUIZ);
      }
      rows.add(row);
    }
    return rows;
  }

  private boolean isRootUnlocked(Long userId, Course course, CourseNode root) {
    if (!course.isSequentialModules()) {
      return true;
    }
    List<CourseNode> roots = rootModules(course.getId());
    int index = -1;
    for (int i = 0; i < roots.size(); i++) {
      if (roots.get(i).getId().equals(root.getId())) {
        index = i;
        break;
      }
    }
    if (index <= 0) {
      return true;
    }
    if (unlocks.existsByUserIdAndModuleId(userId, root.getId())) {
      return true;
    }
    CourseNode previous = roots.get(index - 1);
    return quizzes
        .findByModuleId(previous.getId())
        .map(
            quiz ->
                attempts.existsByUserIdAndQuizIdAndStatusAndPassedTrue(
                    userId, quiz.getId(), "SUBMITTED"))
        .orElse(true);
  }

  private Map<String, Object> lessonMap(LessonProgress row, LessonContentProfile profile) {
    return lessonMap(row, row == null ? null : row.getModuleId(), profile);
  }

  private Map<String, Object> lessonMap(
      LessonProgress row, Long moduleId, LessonContentProfile profile) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("moduleId", moduleId);
    if (row == null) {
      body.put("complete", false);
      body.put("videoPercent", BigDecimal.ZERO);
      body.put("readingActiveSeconds", 0);
      body.put("expectedReadingSeconds", profile == null ? 0 : profile.expectedReadingSeconds());
      body.put("scrolledToEnd", false);
      return body;
    }
    body.put("complete", row.isComplete());
    body.put("completedAt", row.getCompletedAt());
    body.put("videoPercent", row.getVideoPercent());
    body.put("readingActiveSeconds", row.getReadingActiveSeconds());
    body.put(
        "expectedReadingSeconds",
        row.getExpectedReadingSeconds() > 0
            ? row.getExpectedReadingSeconds()
            : profile == null ? 0 : profile.expectedReadingSeconds());
    body.put("scrolledToEnd", row.isScrolledToEnd());
    body.put("lastSeenAt", row.getLastSeenAt());
    return body;
  }

  private Map<String, Object> courseProgressMap(CourseProgress row) {
    Map<String, Object> body = new LinkedHashMap<>();
    if (row == null) {
      body.put("percent", BigDecimal.ZERO);
      body.put("lessonsCompleted", 0);
      body.put("lessonsTotal", 0);
      body.put("quizzesPassed", 0);
      body.put("quizzesTotal", 0);
      body.put("finalPassed", false);
      body.put("activeSecondsTotal", 0);
      body.put("lastModuleId", null);
      body.put("completedAt", null);
      return body;
    }
    body.put("percent", row.getPercent());
    body.put("lessonsCompleted", row.getLessonsCompleted());
    body.put("lessonsTotal", row.getLessonsTotal());
    body.put("quizzesPassed", row.getQuizzesPassed());
    body.put("quizzesTotal", row.getQuizzesTotal());
    body.put("finalPassed", row.isFinalPassed());
    body.put("activeSecondsTotal", row.getActiveSecondsTotal());
    body.put("lastModuleId", row.getLastModuleId());
    body.put("lastActivityAt", row.getLastActivityAt());
    body.put("completedAt", row.getCompletedAt());
    return body;
  }

  private LessonContentProfile contentProfile(Course course, Long moduleId) {
    return LessonContentProfile.fromBlocks(publishedBlocks(moduleId), course.getReadingWpm());
  }

  private List<Map<String, Object>> publishedBlocks(Long moduleId) {
    ModuleNoteVersion live =
        notes.findByModuleIdOrderByVersionDesc(moduleId).stream()
            .filter(ModuleNoteVersion::isPublished)
            .findFirst()
            .orElse(null);
    if (live == null || live.getBlocks() == null) {
      return List.of();
    }
    return live.getBlocks();
  }

  private List<Long> lessonIdsUnderRoot(CourseNode root) {
    List<Long> ids = new ArrayList<>();
    // Top-level modules are lessons when they hold content (flat courses); include them.
    collectPublishedLessons(root.getCourse().getId(), root.getId(), ids, true);
    return ids;
  }

  private List<Long> publishedLessonIds(Long courseId) {
    List<Long> ids = new ArrayList<>();
    for (CourseNode root : rootModules(courseId)) {
      collectPublishedLessons(courseId, root.getId(), ids, true);
    }
    return ids;
  }

  private void collectPublishedLessons(
      Long courseId, Long nodeId, List<Long> ids, boolean includeRoot) {
    CourseNode node =
        nodes
            .findByIdAndDeletedAtIsNull(nodeId)
            .orElseThrow(() -> new ApiException(404, "That module does not exist", null));
    if (includeRoot && "PUBLISHED".equals(node.getStatus())) {
      ids.add(node.getId());
    }
    List<CourseNode> children =
        nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId).stream()
            .filter(
                child ->
                    child.getParent() != null
                        && Objects.equals(child.getParent().getId(), nodeId)
                        && child.getDeletedAt() == null
                        && "PUBLISHED".equals(child.getStatus()))
            .toList();
    for (CourseNode child : children) {
      ids.add(child.getId());
      collectPublishedLessons(courseId, child.getId(), ids, false);
    }
  }

  private List<CourseNode> rootModules(Long courseId) {
    return nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId).stream()
        .filter(node -> node.getParent() == null && "PUBLISHED".equals(node.getStatus()))
        .sorted(Comparator.comparingInt(CourseNode::getSortOrder))
        .toList();
  }

  private CourseNode nextRootAfter(Long moduleId, Long courseId) {
    List<CourseNode> roots = rootModules(courseId);
    int index = -1;
    for (int i = 0; i < roots.size(); i++) {
      if (roots.get(i).getId().equals(moduleId)) {
        index = i;
        break;
      }
    }
    if (index < 0 || index + 1 >= roots.size()) {
      return null;
    }
    return roots.get(index + 1);
  }

  private Long rootId(CourseNode node) {
    CourseNode cursor = node;
    while (cursor.getParent() != null) {
      cursor = cursor.getParent();
    }
    return cursor.getId();
  }

  private CourseNode requireLesson(Long moduleId) {
    CourseNode node =
        nodes
            .findByIdAndDeletedAtIsNull(moduleId)
            .orElseThrow(() -> new ApiException(404, "That module does not exist", null));
    if (!"PUBLISHED".equals(node.getStatus())) {
      throw new ApiException(404, "That module does not exist", null);
    }
    return node;
  }

  private CourseNode requireRootModule(Long moduleId) {
    CourseNode node = requireLesson(moduleId);
    if (node.getParent() != null) {
      throw new ApiException(400, "Unlock applies to a top-level module", "VALIDATION");
    }
    return node;
  }

  private void requireCourseAccess(AuthUser user, Long courseId) {
    if (isStaff(user)) {
      return;
    }
    if (!access.hasActiveAccess(user.id(), courseId)) {
      throw new ApiException(403, "You do not have access to this course", null);
    }
  }

  private AuthUser requireStudent(AuthUser user) {
    if (user == null) {
      throw new ApiException(401, "Sign in required", null);
    }
    return user;
  }

  private boolean eventsAlreadyUnlocked(Long userId, Long moduleId) {
    return unlocks.existsByUserIdAndModuleId(userId, moduleId);
  }

  private static boolean isStaff(AuthUser user) {
    return user != null && (user.hasRole("SUPER_ADMIN") || user.hasRole("ADMIN"));
  }
}