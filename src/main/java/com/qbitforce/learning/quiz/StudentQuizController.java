package com.qbitforce.learning.quiz;

import com.qbitforce.learning.security.AuthUser;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/student")
public class StudentQuizController {

  // Student UI: GET /courses/{courseId}/quizzes lists MODULE + FINAL quizzes with per-quiz status.

  private final QuizAttemptService attempts;
  private final ModuleCompletionService completions;

  public StudentQuizController(
      QuizAttemptService attempts, ModuleCompletionService completions) {
    this.attempts = attempts;
    this.completions = completions;
  }

  @GetMapping("/courses/{courseId}/quizzes")
  public ResponseEntity<List<Map<String, Object>>> courseQuizzes(
      @AuthenticationPrincipal AuthUser user, @PathVariable Long courseId) {
    return privateOk(attempts.courseOutline(user, courseId));
  }

  @GetMapping("/quizzes/{quizId}")
  public ResponseEntity<Map<String, Object>> summary(
      @AuthenticationPrincipal AuthUser user, @PathVariable Long quizId) {
    return privateOk(attempts.summary(user, quizId));
  }

  @PostMapping("/quizzes/{quizId}/attempts")
  public ResponseEntity<Map<String, Object>> start(
      @AuthenticationPrincipal AuthUser user, @PathVariable Long quizId) {
    return privateOk(attempts.startAttempt(user, quizId));
  }

  @GetMapping("/quiz/attempts/{attemptId}")
  public ResponseEntity<Map<String, Object>> attempt(
      @AuthenticationPrincipal AuthUser user, @PathVariable Long attemptId) {
    return privateOk(attempts.getAttempt(user, attemptId));
  }

  @PutMapping("/quiz/attempts/{attemptId}/answers")
  public ResponseEntity<Map<String, Object>> saveAnswers(
      @AuthenticationPrincipal AuthUser user,
      @PathVariable Long attemptId,
      @RequestBody Map<String, Object> body) {
    Map<String, List<Long>> answers = new LinkedHashMap<>();
    if (body != null) {
      body.forEach(
          (key, value) -> {
            if (value instanceof List<?> list) {
              answers.put(
                  key,
                  list.stream().map(item -> ((Number) item).longValue()).toList());
            }
          });
    }
    return privateOk(attempts.saveAnswers(user, attemptId, answers));
  }

  @PostMapping("/quiz/attempts/{attemptId}/submit")
  public ResponseEntity<Map<String, Object>> submit(
      @AuthenticationPrincipal AuthUser user, @PathVariable Long attemptId) {
    return privateOk(attempts.submit(user, attemptId));
  }

  @PostMapping("/modules/{moduleId}/complete")
  public ResponseEntity<Map<String, Object>> complete(
      @AuthenticationPrincipal AuthUser user, @PathVariable Long moduleId) {
    completions.markComplete(user.id(), moduleId);
    return privateOk(Map.of("moduleId", moduleId, "complete", true));
  }

  private static <T> ResponseEntity<T> privateOk(T body) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore().cachePrivate())
        .header(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION)
        .body(body);
  }
}