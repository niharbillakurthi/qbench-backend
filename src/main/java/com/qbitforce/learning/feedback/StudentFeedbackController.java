package com.qbitforce.learning.feedback;

import com.qbitforce.learning.security.AuthUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@RequestMapping("/api/student")
public class StudentFeedbackController {

  private final FeedbackService feedback;

  public StudentFeedbackController(FeedbackService feedback) {
    this.feedback = feedback;
  }

  @GetMapping("/lessons/{moduleId}/feedback")
  public ResponseEntity<Map<String, Object>> lesson(
      @AuthenticationPrincipal AuthUser user, @PathVariable Long moduleId) {
    return privateOk(feedback.getLessonFeedback(user, moduleId));
  }

  @PutMapping("/lessons/{moduleId}/feedback")
  public ResponseEntity<Map<String, Object>> putLesson(
      @AuthenticationPrincipal AuthUser user,
      @PathVariable Long moduleId,
      @Valid @RequestBody LessonFeedbackRequest request) {
    return privateOk(
        feedback.putLessonFeedback(
            user, moduleId, request.understood(), request.reasons(), request.comment()));
  }

  @GetMapping("/modules/{topModuleId}/rating")
  public ResponseEntity<Map<String, Object>> rating(
      @AuthenticationPrincipal AuthUser user, @PathVariable Long topModuleId) {
    return privateOk(feedback.getModuleRating(user, topModuleId));
  }

  @PutMapping("/modules/{topModuleId}/rating")
  public ResponseEntity<Map<String, Object>> putRating(
      @AuthenticationPrincipal AuthUser user,
      @PathVariable Long topModuleId,
      @Valid @RequestBody ModuleRatingRequest request) {
    return privateOk(
        feedback.putModuleRating(user, topModuleId, request.stars(), request.comment()));
  }

  public record LessonFeedbackRequest(
      @NotNull Boolean understood,
      @Size(max = 10) List<String> reasons,
      @Size(max = FeedbackService.MAX_COMMENT) String comment) {}

  public record ModuleRatingRequest(
      @NotNull @Min(1) @Max(5) Integer stars,
      @Size(max = FeedbackService.MAX_COMMENT) String comment) {}

  private static <T> ResponseEntity<T> privateOk(T body) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore().cachePrivate())
        .header(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION)
        .body(body);
  }
}
