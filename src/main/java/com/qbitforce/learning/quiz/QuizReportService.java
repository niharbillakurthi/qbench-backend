package com.qbitforce.learning.quiz;

import com.qbitforce.learning.users.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class QuizReportService {

  private final QuizAttemptRepository attempts;
  private final QuizAttemptQuestionRepository attemptQuestions;
  private final QuestionRepository questions;
  private final QuizRepository quizzes;
  private final QuizService quizService;
  private final UserRepository users;

  public QuizReportService(
      QuizAttemptRepository attempts,
      QuizAttemptQuestionRepository attemptQuestions,
      QuestionRepository questions,
      QuizRepository quizzes,
      QuizService quizService,
      UserRepository users) {
    this.attempts = attempts;
    this.attemptQuestions = attemptQuestions;
    this.questions = questions;
    this.quizzes = quizzes;
    this.quizService = quizService;
    this.users = users;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> quizReport(Long courseId, Long quizId) {
    Quiz quiz = quizService.requireQuizInCourse(courseId, quizId);
    Object[] stats = firstStatsRow(attempts.quizStats(quiz.getId()));
    long count = numberAt(stats, 0);
    long passes = numberAt(stats, 1);
    BigDecimal avg =
        stats.length > 2 && stats[2] != null
            ? BigDecimal.valueOf(((Number) stats[2]).doubleValue()).setScale(2, RoundingMode.HALF_UP)
            : null;

    Map<String, Object> summary = new LinkedHashMap<>();
    summary.put("attempts", count);
    summary.put(
        "passRate",
        count == 0
            ? null
            : BigDecimal.valueOf(passes * 100.0 / count).setScale(1, RoundingMode.HALF_UP));
    summary.put("averagePercent", avg);

    List<Map<String, Object>> questionRows = new ArrayList<>();
    for (Object[] row : attemptQuestions.statsForQuiz(quiz.getId())) {
      long questionId = ((Number) row[0]).longValue();
      long answered = ((Number) row[1]).longValue();
      long correct = row[2] == null ? 0 : ((Number) row[2]).longValue();
      if (answered == 0) {
        continue;
      }
      BigDecimal pct =
          BigDecimal.valueOf(correct * 100.0 / answered).setScale(1, RoundingMode.HALF_UP);
      Question q = questions.findById(questionId).orElse(null);
      if (q == null) {
        continue;
      }
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("questionId", questionId);
      item.put("text", q.getText());
      item.put("difficulty", q.getDifficulty());
      item.put("timesAnswered", answered);
      item.put("percentCorrect", pct);
      List<String> flags = new ArrayList<>();
      if (pct.doubleValue() < 30) {
        flags.add("VERY_HARD");
      }
      if (pct.doubleValue() > 95) {
        flags.add("VERY_EASY");
      }
      item.put("flags", flags);
      questionRows.add(item);
    }

    List<Map<String, Object>> recent = new ArrayList<>();
    for (QuizAttempt row : attempts.findByQuizIdOrderByStartedAtDesc(quiz.getId())) {
      if (!"SUBMITTED".equals(row.getStatus()) && !"EXPIRED".equals(row.getStatus())) {
        continue;
      }
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("attemptId", row.getId());
      item.put("userId", row.getUserId());
      users
          .findById(row.getUserId())
          .ifPresent(
              user -> {
                item.put("studentName", user.getName());
                item.put("studentEmail", user.getEmail());
              });
      item.put("status", row.getStatus());
      item.put("startedAt", row.getStartedAt());
      item.put("submittedAt", row.getSubmittedAt());
      item.put("score", row.getScore());
      item.put("total", row.getTotal());
      item.put("percent", row.getPercent());
      item.put("passed", row.getPassed());
      recent.add(item);
      if (recent.size() >= 50) {
        break;
      }
    }

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("summary", summary);
    body.put("questions", questionRows);
    body.put("recentAttempts", recent);
    return body;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> studentHistory(Long userId) {
    return attempts.findByUserIdOrderByStartedAtDesc(userId).stream()
        .map(
            row -> {
              Map<String, Object> item = new LinkedHashMap<>();
              item.put("attemptId", row.getId());
              item.put("quizId", row.getQuizId());
              quizzes
                  .findById(row.getQuizId())
                  .ifPresent(
                      quiz -> {
                        item.put("quizTitle", quiz.getTitle());
                        item.put("moduleId", quiz.getModuleId());
                      });
              item.put("status", row.getStatus());
              item.put("startedAt", row.getStartedAt());
              item.put("submittedAt", row.getSubmittedAt());
              item.put("score", row.getScore());
              item.put("total", row.getTotal());
              item.put("percent", row.getPercent());
              item.put("passed", row.getPassed());
              return item;
            })
        .toList();
  }

  private static Object[] firstStatsRow(List<Object[]> rows) {
    if (rows == null || rows.isEmpty() || rows.get(0) == null) {
      return new Object[] {0L, 0L, null};
    }
    Object[] row = rows.get(0);
    // Spring Data sometimes wraps the aggregate tuple as Object[]{ Object[]{...} }.
    if (row.length == 1 && row[0] instanceof Object[] nested) {
      return nested;
    }
    return row;
  }

  private static long numberAt(Object[] row, int index) {
    if (row == null || index >= row.length || row[index] == null) {
      return 0L;
    }
    return ((Number) row[index]).longValue();
  }
}
