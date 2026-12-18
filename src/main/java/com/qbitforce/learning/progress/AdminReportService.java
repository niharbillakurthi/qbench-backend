package com.qbitforce.learning.progress;

import com.qbitforce.learning.access.CourseAccessRepository;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.Course;
import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.feedback.FeedbackReportService;
import com.qbitforce.learning.quiz.Quiz;
import com.qbitforce.learning.quiz.QuizReportService;
import com.qbitforce.learning.quiz.QuizRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminReportService {

  private final CourseRepository courses;
  private final CourseNodeRepository nodes;
  private final CourseProgressRepository courseProgress;
  private final LessonProgressRepository lessonProgress;
  private final CourseAccessRepository access;
  private final QuizRepository quizzes;
  private final QuizReportService quizReports;
  private final UserRepository users;
  private final ProgressService progress;
  private final FeedbackReportService feedback;

  public AdminReportService(
      CourseRepository courses,
      CourseNodeRepository nodes,
      CourseProgressRepository courseProgress,
      LessonProgressRepository lessonProgress,
      CourseAccessRepository access,
      QuizRepository quizzes,
      QuizReportService quizReports,
      UserRepository users,
      ProgressService progress,
      FeedbackReportService feedback) {
    this.feedback = feedback;
    this.courses = courses;
    this.nodes = nodes;
    this.courseProgress = courseProgress;
    this.lessonProgress = lessonProgress;
    this.access = access;
    this.quizzes = quizzes;
    this.quizReports = quizReports;
    this.users = users;
    this.progress = progress;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> courseOverview(Long courseId) {
    requireCourse(courseId);
    LocalDateTime now = Time.now();
    long studentsWithAccess = access.countActiveForCourse(courseId, now);
    Double avg = courseProgress.averagePercent(courseId);
    long completed = courseProgress.completedCount(courseId);
    long tracked = courseProgress.trackedCount(courseId);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("studentsWithAccess", studentsWithAccess);
    body.put(
        "averageProgress",
        avg == null
            ? null
            : BigDecimal.valueOf(avg).setScale(1, RoundingMode.HALF_UP));
    body.put(
        "completionRate",
        tracked == 0
            ? null
            : BigDecimal.valueOf(completed * 100.0 / tracked)
                .setScale(1, RoundingMode.HALF_UP));
    body.put("studentsTracked", tracked);
    body.put("studentsCompleted", completed);
    Double avgActive = courseProgress.averageActiveSeconds(courseId);
    body.put(
        "averageActiveSeconds",
        avgActive == null ? null : (int) Math.round(avgActive));
    body.put("progressDistribution", progressDistribution(courseId));
    return body;
  }

  private List<Map<String, Object>> progressDistribution(Long courseId) {
    int[] buckets = new int[5];
    for (CourseProgress row : courseProgress.findByCourseId(courseId)) {
      int pct = row.getPercent() == null ? 0 : row.getPercent().intValue();
      int idx = Math.min(4, Math.max(0, pct) / 20);
      if (pct >= 100) {
        idx = 4;
      }
      buckets[idx]++;
    }
    String[] labels = {"0–19%", "20–39%", "40–59%", "60–79%", "80–100%"};
    List<Map<String, Object>> rows = new ArrayList<>();
    for (int i = 0; i < buckets.length; i++) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("bucket", labels[i]);
      row.put("count", buckets[i]);
      rows.add(row);
    }
    return rows;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> lessonReport(Long courseId) {
    requireCourse(courseId);
    List<CourseNode> lessons =
        nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId).stream()
            .filter(node -> "PUBLISHED".equals(node.getStatus()))
            .toList();
    List<Map<String, Object>> rows = new ArrayList<>();
    for (CourseNode lesson : lessons) {
      List<LessonProgress> stats = lessonProgress.findByModuleId(lesson.getId());
      long opened = stats.size();
      long completed = stats.stream().filter(LessonProgress::isComplete).count();
      double avgReading =
          stats.stream().mapToInt(LessonProgress::getReadingActiveSeconds).average().orElse(0);
      double avgVideo =
          stats.stream()
              .map(LessonProgress::getVideoPercent)
              .mapToDouble(BigDecimal::doubleValue)
              .average()
              .orElse(0);
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("moduleId", lesson.getId());
      row.put("title", lesson.getTitle());
      row.put("opened", opened);
      row.put("completed", completed);
      row.put(
          "completionRate",
          opened == 0
              ? null
              : BigDecimal.valueOf(completed * 100.0 / opened).setScale(1, RoundingMode.HALF_UP));
      row.put("averageReadingSeconds", (int) Math.round(avgReading));
      double avgExpected =
          stats.stream().mapToInt(LessonProgress::getExpectedReadingSeconds).average().orElse(0);
      row.put("expectedReadingSeconds", (int) Math.round(avgExpected));
      row.put(
          "averageVideoPercent",
          opened == 0
              ? null
              : BigDecimal.valueOf(avgVideo).setScale(1, RoundingMode.HALF_UP));
      row.put("dropOff", opened - completed);
      rows.add(row);
    }
    return rows;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> quizReport(Long courseId) {
    requireCourse(courseId);
    List<Map<String, Object>> rows = new ArrayList<>();
    for (Quiz quiz : quizzes.findByCourseIdOrderByIdAsc(courseId)) {
      Map<String, Object> row = quizReports.quizReport(courseId, quiz.getId());
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("quizId", quiz.getId());
      item.put("title", quiz.getTitle());
      item.put("kind", quiz.getKind());
      item.put("summary", row.get("summary"));
      @SuppressWarnings("unchecked")
      List<Map<String, Object>> questions =
          row.get("questions") instanceof List<?> list
              ? (List<Map<String, Object>>) list
              : List.of();
      item.put(
          "hardestQuestions",
          questions.stream()
              .sorted(
                  (a, b) ->
                      Double.compare(
                          ((Number) a.getOrDefault("percentCorrect", 100)).doubleValue(),
                          ((Number) b.getOrDefault("percentCorrect", 100)).doubleValue()))
              .limit(5)
              .toList());
      rows.add(item);
    }
    return rows;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> studentProgress(Long userId, Long courseId) {
    requireCourse(courseId);
    User user =
        users
            .findById(userId)
            .orElseThrow(() -> new ApiException(404, "That student does not exist", null));
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("userId", userId);
    body.put("name", user.getName());
    body.put("email", user.getEmail());
    body.put(
        "course",
        courseProgress
            .findByUserIdAndCourseId(userId, courseId)
            .map(this::courseRow)
            .orElse(null));
    body.put("lessons", progress.studentLessonRows(userId, courseId));
    var courseQuizIds =
        quizzes.findByCourseIdOrderByIdAsc(courseId).stream().map(Quiz::getId).toList();
    body.put(
        "quizzes",
        quizReports.studentHistory(userId).stream()
            .filter(
                row -> {
                  Object quizId = row.get("quizId");
                  return quizId != null && courseQuizIds.contains(((Number) quizId).longValue());
                })
            .toList());
    body.put("feedback", feedback.studentFeedback(userId, courseId));
    return body;
  }

  private Map<String, Object> courseRow(CourseProgress row) {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("percent", row.getPercent());
    map.put("lessonsCompleted", row.getLessonsCompleted());
    map.put("lessonsTotal", row.getLessonsTotal());
    map.put("quizzesPassed", row.getQuizzesPassed());
    map.put("quizzesTotal", row.getQuizzesTotal());
    map.put("finalPassed", row.isFinalPassed());
    map.put("activeSecondsTotal", row.getActiveSecondsTotal());
    map.put("completedAt", row.getCompletedAt());
    return map;
  }

  private Course requireCourse(Long courseId) {
    return courses
        .findByIdAndDeletedAtIsNull(courseId)
        .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
  }
}