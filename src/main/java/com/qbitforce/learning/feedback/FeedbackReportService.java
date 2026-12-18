package com.qbitforce.learning.feedback;

import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.Course;
import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.content.ContentService;
import com.qbitforce.learning.progress.LessonProgressRepository;
import com.qbitforce.learning.quiz.QuizAttemptRepository;
import com.qbitforce.learning.security.AdminAccess;
import com.qbitforce.learning.settings.SettingsService;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Admin side: understood rates per lesson, module ratings, comments and exports. */
@Service
public class FeedbackReportService {

  /** Fewer votes than this and a percentage would mislead, so the report says so instead. */
  public static final int MIN_VOTES = 5;

  private static final int DEFAULT_RED = 70;
  private static final int DEFAULT_AMBER = 85;
  private static final int LATEST_MODULE_COMMENTS = 3;
  private static final int MAX_LESSON_COMMENTS = 200;

  private final CourseRepository courses;
  private final CourseNodeRepository nodes;
  private final LessonFeedbackRepository lessonFeedback;
  private final ModuleRatingRepository ratings;
  private final LessonProgressRepository lessonProgress;
  private final QuizAttemptRepository attempts;
  private final UserRepository users;
  private final SettingsService settings;
  private final ContentService content;
  private final AdminAccess adminAccess;

  public FeedbackReportService(
      CourseRepository courses,
      CourseNodeRepository nodes,
      LessonFeedbackRepository lessonFeedback,
      ModuleRatingRepository ratings,
      LessonProgressRepository lessonProgress,
      QuizAttemptRepository attempts,
      UserRepository users,
      SettingsService settings,
      ContentService content,
      AdminAccess adminAccess) {
    this.courses = courses;
    this.nodes = nodes;
    this.lessonFeedback = lessonFeedback;
    this.ratings = ratings;
    this.lessonProgress = lessonProgress;
    this.attempts = attempts;
    this.users = users;
    this.settings = settings;
    this.content = content;
    this.adminAccess = adminAccess;
  }

  /** Inclusive day range; defaults to the last 30 days. */
  public record Range(LocalDate from, LocalDate to) {

    public static Range parse(String from, String to) {
      LocalDate end = blank(to) ? Time.now().toLocalDate() : date(to);
      LocalDate start = blank(from) ? end.minusDays(29) : date(from);
      if (start.isAfter(end)) {
        throw new ApiException(400, "The start date is after the end date", "VALIDATION");
      }
      return new Range(start, end);
    }

    LocalDateTime start() {
      return from.atStartOfDay();
    }

    LocalDateTime endExclusive() {
      return to.plusDays(1).atStartOfDay();
    }

    private static boolean blank(String value) {
      return value == null || value.isBlank();
    }

    private static LocalDate date(String value) {
      try {
        return LocalDate.parse(value.trim());
      } catch (DateTimeParseException exception) {
        throw new ApiException(400, "Dates must look like 2026-03-31", "VALIDATION");
      }
    }
  }

  record Counts(int up, int total) {

    static Counts of(Collection<LessonFeedback> votes) {
      return new Counts((int) votes.stream().filter(LessonFeedback::isUnderstood).count(), votes.size());
    }

    boolean enough() {
      return total >= MIN_VOTES;
    }

    double fraction() {
      return total == 0 ? 0 : up / (double) total;
    }

    BigDecimal percent() {
      return total == 0 ? null : oneDecimal(up * 100.0 / total);
    }
  }

  /** Red below {@code red}, green above {@code amber}, amber in between. */
  record Thresholds(int red, int amber) {

    String status(Counts counts) {
      if (!counts.enough()) {
        return null;
      }
      if (counts.up() * 100 < red * counts.total()) {
        return "RED";
      }
      return counts.up() * 100 > amber * counts.total() ? "GREEN" : "AMBER";
    }
  }

  private record LessonRow(CourseNode node, String number, Counts counts, String status) {

    boolean needsAttention() {
      return status != null && !"GREEN".equals(status);
    }
  }

  @Transactional(readOnly = true)
  public Map<String, Object> courseReport(Long courseId, Range range) {
    Course course = requireCourse(courseId);
    Thresholds thresholds = thresholds();
    List<LessonFeedback> votes = votesIn(courseId, range);
    List<ModuleRating> stars =
        ratings.findByCourseIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
            courseId, range.start(), range.endExclusive());
    List<LessonRow> rows = lessonRows(course, votes, thresholds);

    Map<String, Object> summary = new LinkedHashMap<>();
    Counts all = Counts.of(votes);
    summary.put("overallUnderstoodPercent", all.percent());
    summary.put("totalResponses", votes.size() + stars.size());
    summary.put("lessonVotes", votes.size());
    summary.put("moduleRatings", stars.size());
    summary.put(
        "averageModuleRating",
        stars.isEmpty() ? null : average(stars.stream().mapToInt(ModuleRating::getStars)));
    summary.put("lessonsNeedingAttention", rows.stream().filter(LessonRow::needsAttention).count());

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("from", range.from());
    body.put("to", range.to());
    body.put("minVotes", MIN_VOTES);
    body.put("thresholds", Map.of("red", thresholds.red(), "amber", thresholds.amber()));
    body.put("summary", summary);
    body.put("lessons", lessonMaps(courseId, rows));
    body.put("modules", moduleMaps(rows, stars));
    return body;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> lessonDetail(Long courseId, Long moduleId, Range range) {
    Course course = requireCourse(courseId);
    CourseNode node =
        nodes
            .findByIdAndDeletedAtIsNull(moduleId)
            .filter(found -> found.getCourse().getId().equals(courseId))
            .orElseThrow(() -> new ApiException(404, "That lesson does not exist", null));
    List<LessonFeedback> votes =
        votesIn(courseId, range).stream().filter(v -> v.getModuleId().equals(moduleId)).toList();
    Thresholds thresholds = thresholds();
    Counts counts = Counts.of(votes);

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("moduleId", moduleId);
    body.put("courseId", courseId);
    body.put("number", numbers(course).get(moduleId));
    body.put("title", node.getTitle());
    body.put("votes", counts.total());
    body.put("understood", counts.up());
    body.put("enoughVotes", counts.enough());
    body.put("percent", counts.enough() ? counts.percent() : null);
    body.put("status", thresholds.status(counts));

    TreeMap<LocalDate, List<LessonFeedback>> weeks = new TreeMap<>();
    for (LessonFeedback vote : votes) {
      LocalDate week =
          vote.getCreatedAt().toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
      weeks.computeIfAbsent(week, key -> new ArrayList<>()).add(vote);
    }
    List<Map<String, Object>> weekly = new ArrayList<>();
    weeks.forEach(
        (week, rows) -> {
          Counts weekCounts = Counts.of(rows);
          Map<String, Object> point = new LinkedHashMap<>();
          point.put("weekStart", week);
          point.put("votes", weekCounts.total());
          point.put("understood", weekCounts.up());
          point.put("percent", weekCounts.percent());
          weekly.add(point);
        });
    body.put("weekly", weekly);

    List<LessonFeedback> notUnderstood = votes.stream().filter(v -> !v.isUnderstood()).toList();
    List<Map<String, Object>> reasons = new ArrayList<>();
    for (String reason : FeedbackService.REASONS) {
      long count = notUnderstood.stream().filter(v -> v.getReasons().contains(reason)).count();
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("reason", reason);
      row.put("count", count);
      row.put(
          "percent",
          notUnderstood.isEmpty() ? null : oneDecimal(count * 100.0 / notUnderstood.size()));
      reasons.add(row);
    }
    body.put("notUnderstood", notUnderstood.size());
    body.put("reasons", reasons);

    List<LessonFeedback> commented =
        votes.stream()
            .filter(v -> v.getComment() != null)
            .sorted(Comparator.comparing(LessonFeedback::getUpdatedAt).reversed())
            .limit(MAX_LESSON_COMMENTS)
            .toList();
    boolean showNames = adminAccess.canSeeStudentNames();
    Map<Long, String> names =
        showNames ? names(commented.stream().map(LessonFeedback::getUserId).toList()) : Map.of();
    body.put(
        "comments",
        commented.stream()
            .map(
                vote -> {
                  Map<String, Object> row = new LinkedHashMap<>();
                  if (showNames) {
                    row.put("studentId", vote.getUserId());
                    row.put("studentName", names.get(vote.getUserId()));
                  }
                  row.put("understood", vote.isUnderstood());
                  row.put("reasons", vote.getReasons());
                  row.put("comment", vote.getComment());
                  row.put("updatedAt", vote.getUpdatedAt());
                  return row;
                })
            .toList());
    return body;
  }

  /** The lowest-scoring lessons across all courses over the last 30 days, for the dashboard. */
  @Transactional(readOnly = true)
  public List<Map<String, Object>> attention(int limit) {
    Range range = Range.parse(null, null);
    Thresholds thresholds = thresholds();
    record Hit(double fraction, Map<String, Object> row) {}
    List<Hit> hits = new ArrayList<>();
    for (Course course : courses.findByDeletedAtIsNullOrderBySortOrderAscIdAsc()) {
      for (LessonRow row : lessonRows(course, votesIn(course.getId(), range), thresholds)) {
        if (!row.needsAttention()) {
          continue;
        }
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("courseId", course.getId());
        item.put("courseTitle", course.getTitle());
        item.put("moduleId", row.node().getId());
        item.put("number", row.number());
        item.put("title", row.node().getTitle());
        item.put("percent", row.counts().percent());
        item.put("votes", row.counts().total());
        item.put("status", row.status());
        hits.add(new Hit(row.counts().fraction(), item));
      }
    }
    hits.sort(Comparator.comparingDouble(Hit::fraction));
    return hits.stream().limit(limit).map(Hit::row).toList();
  }

  /** One student's own answers in a course, for the admin student view. */
  @Transactional(readOnly = true)
  public Map<String, Object> studentFeedback(Long userId, Long courseId) {
    Course course = requireCourse(courseId);
    Map<Long, String> numbers = numbers(course);
    List<Map<String, Object>> lessons = new ArrayList<>();
    for (LessonFeedback row : lessonFeedback.findByUserIdAndCourseIdOrderByUpdatedAtDesc(userId, courseId)) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("moduleId", row.getModuleId());
      item.put("number", numbers.get(row.getModuleId()));
      item.put("title", titleOf(row.getModuleId()));
      item.put("understood", row.isUnderstood());
      item.put("reasons", row.getReasons());
      item.put("comment", row.getComment());
      item.put("updatedAt", row.getUpdatedAt());
      lessons.add(item);
    }
    List<Map<String, Object>> modules = new ArrayList<>();
    for (ModuleRating row : ratings.findByUserIdAndCourseIdOrderByUpdatedAtDesc(userId, courseId)) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("moduleId", row.getTopModuleId());
      item.put("number", numbers.get(row.getTopModuleId()));
      item.put("title", titleOf(row.getTopModuleId()));
      item.put("stars", row.getStars());
      item.put("comment", row.getComment());
      item.put("updatedAt", row.getUpdatedAt());
      modules.add(item);
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("lessons", lessons);
    body.put("modules", modules);
    return body;
  }

  @Transactional(readOnly = true)
  public String csv(Long courseId, Range range) {
    Course course = requireCourse(courseId);
    List<LessonRow> rows = lessonRows(course, votesIn(courseId, range), thresholds());
    StringBuilder out =
        new StringBuilder(
            "lesson_number,lesson,votes,understood,percent_understood,status,module_quiz_average,avg_reading_seconds,expected_reading_seconds\r\n");
    for (Map<String, Object> row : lessonMaps(courseId, rows)) {
      out.append(
          String.join(
              ",",
              cell(row.get("number")),
              cell(row.get("title")),
              cell(row.get("votes")),
              cell(row.get("understood")),
              cell(row.get("percent") == null ? "Not enough votes" : row.get("percent")),
              cell(row.get("status")),
              cell(row.get("quizAverage")),
              cell(row.get("averageReadingSeconds")),
              cell(row.get("expectedReadingSeconds"))));
      out.append("\r\n");
    }
    return out.toString();
  }

  /** Quotes the cell and defuses spreadsheet formulas, since titles are author-controlled. */
  public static String cell(Object value) {
    String text = value == null ? "" : String.valueOf(value);
    if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
      text = "'" + text;
    }
    return "\"" + text.replace("\"", "\"\"") + "\"";
  }

  private List<LessonRow> lessonRows(Course course, List<LessonFeedback> votes, Thresholds thresholds) {
    Map<Long, Counts> byLesson =
        votes.stream()
            .collect(
                Collectors.groupingBy(
                    LessonFeedback::getModuleId,
                    Collectors.collectingAndThen(Collectors.toList(), Counts::of)));
    Map<Long, String> numbers = numbers(course);
    return publishedNodes(course.getId()).stream()
        .map(
            node -> {
              Counts counts = byLesson.getOrDefault(node.getId(), new Counts(0, 0));
              return new LessonRow(node, numbers.get(node.getId()), counts, thresholds.status(counts));
            })
        .toList();
  }

  /** Lowest understood rate first; lessons without enough votes follow, busiest first. */
  private List<Map<String, Object>> lessonMaps(Long courseId, List<LessonRow> rows) {
    List<Long> ids = rows.stream().map(row -> row.node().getId()).toList();
    Map<Long, Object[]> reading = new HashMap<>();
    if (!ids.isEmpty()) {
      for (Object[] row : lessonProgress.readingAverages(ids)) {
        reading.put(((Number) row[0]).longValue(), row);
      }
    }
    Map<Long, BigDecimal> quizAverages = new HashMap<>();
    for (Object[] row : attempts.moduleQuizAverages(courseId)) {
      if (row[1] != null) {
        quizAverages.put(((Number) row[0]).longValue(), oneDecimal(((Number) row[1]).doubleValue()));
      }
    }
    return rows.stream()
        .sorted(
            Comparator.<LessonRow>comparingDouble(
                    row -> row.counts().enough() ? row.counts().fraction() : 2.0)
                .thenComparing(row -> -row.counts().total()))
        .map(
            row -> {
              Counts counts = row.counts();
              Object[] avg = reading.get(row.node().getId());
              Map<String, Object> map = new LinkedHashMap<>();
              map.put("moduleId", row.node().getId());
              map.put("number", row.number());
              map.put("title", row.node().getTitle());
              map.put("votes", counts.total());
              map.put("understood", counts.up());
              map.put("enoughVotes", counts.enough());
              map.put("percent", counts.enough() ? counts.percent() : null);
              map.put("status", row.status());
              map.put("quizAverage", quizAverages.get(rootOf(row.node()).getId()));
              map.put("averageReadingSeconds", avg == null ? null : Math.round(((Number) avg[1]).doubleValue()));
              map.put("expectedReadingSeconds", avg == null ? null : Math.round(((Number) avg[2]).doubleValue()));
              return map;
            })
        .toList();
  }

  private List<Map<String, Object>> moduleMaps(List<LessonRow> rows, List<ModuleRating> stars) {
    Map<Long, List<ModuleRating>> byModule =
        stars.stream().collect(Collectors.groupingBy(ModuleRating::getTopModuleId));
    List<ModuleRating> latest =
        byModule.values().stream()
            .flatMap(
                list ->
                    list.stream()
                        .filter(r -> r.getComment() != null)
                        .sorted(Comparator.comparing(ModuleRating::getUpdatedAt).reversed())
                        .limit(LATEST_MODULE_COMMENTS))
            .toList();
    boolean showNames = adminAccess.canSeeStudentNames();
    Map<Long, String> names =
        showNames ? names(latest.stream().map(ModuleRating::getUserId).toList()) : Map.of();
    List<Map<String, Object>> modules = new ArrayList<>();
    for (LessonRow row : rows) {
      if (row.node().getParent() != null) {
        continue;
      }
      List<ModuleRating> mine = byModule.getOrDefault(row.node().getId(), List.of());
      Map<String, Object> map = new LinkedHashMap<>();
      map.put("moduleId", row.node().getId());
      map.put("number", row.number());
      map.put("title", row.node().getTitle());
      map.put("ratings", mine.size());
      map.put(
          "averageStars", mine.isEmpty() ? null : average(mine.stream().mapToInt(ModuleRating::getStars)));
      map.put(
          "latestComments",
          latest.stream()
              .filter(r -> r.getTopModuleId().equals(row.node().getId()))
              .sorted(Comparator.comparing(ModuleRating::getUpdatedAt).reversed())
              .map(
                  r -> {
                    Map<String, Object> comment = new LinkedHashMap<>();
                    comment.put("stars", r.getStars());
                    comment.put("comment", r.getComment());
                    if (showNames) {
                      comment.put("studentName", names.get(r.getUserId()));
                    }
                    comment.put("updatedAt", r.getUpdatedAt());
                    return comment;
                  })
              .toList());
      modules.add(map);
    }
    return modules;
  }

  private List<LessonFeedback> votesIn(Long courseId, Range range) {
    return lessonFeedback.findByCourseIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
        courseId, range.start(), range.endExclusive());
  }

  private List<CourseNode> publishedNodes(Long courseId) {
    return nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId).stream()
        .filter(node -> "PUBLISHED".equals(node.getStatus()))
        .toList();
  }

  private static CourseNode rootOf(CourseNode node) {
    CourseNode cursor = node;
    while (cursor.getParent() != null) {
      cursor = cursor.getParent();
    }
    return cursor;
  }

  /** Numbers exactly as students see them; an unpublished course has none yet. */
  private Map<Long, String> numbers(Course course) {
    Map<Long, String> numbers = new HashMap<>();
    try {
      collectNumbers(content.publicTree(course.getSlug(), null).get("nodes"), numbers);
    } catch (ApiException unpublished) {
      // no public outline, so lessons are listed by title only
    }
    return numbers;
  }

  private static void collectNumbers(Object level, Map<Long, String> numbers) {
    if (!(level instanceof List<?> rows)) {
      return;
    }
    for (Object item : rows) {
      if (item instanceof Map<?, ?> row) {
        if (row.get("id") instanceof Number id && row.get("number") != null) {
          numbers.put(id.longValue(), String.valueOf(row.get("number")));
        }
        collectNumbers(row.get("children"), numbers);
      }
    }
  }

  private Map<Long, String> names(Collection<Long> ids) {
    Map<Long, String> names = new HashMap<>();
    for (User user : users.findAllById(Set.copyOf(ids))) {
      names.put(user.getId(), user.getName());
    }
    return names;
  }

  private String titleOf(Long moduleId) {
    return nodes.findById(moduleId).map(CourseNode::getTitle).orElse("(deleted lesson)");
  }

  private Thresholds thresholds() {
    Map<String, String> values = settings.adminSettings();
    int red = setting(values, "feedbackRedBelow", DEFAULT_RED);
    int amber = setting(values, "feedbackAmberBelow", DEFAULT_AMBER);
    return new Thresholds(red, amber);
  }

  private static int setting(Map<String, String> values, String key, int fallback) {
    try {
      return Integer.parseInt(values.getOrDefault(key, "").trim());
    } catch (NumberFormatException exception) {
      return fallback;
    }
  }

  private Course requireCourse(Long courseId) {
    return courses
        .findByIdAndDeletedAtIsNull(courseId)
        .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
  }

  private static BigDecimal average(IntStream values) {
    return oneDecimal(values.average().orElse(0));
  }

  private static BigDecimal oneDecimal(double value) {
    return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP);
  }
}
