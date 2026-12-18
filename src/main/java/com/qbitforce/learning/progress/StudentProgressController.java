package com.qbitforce.learning.progress;

import com.qbitforce.learning.security.AuthUser;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@RequestMapping("/api/student/progress")
public class StudentProgressController {

  private final ProgressService progress;

  public StudentProgressController(ProgressService progress) {
    this.progress = progress;
  }

  @PostMapping("/{moduleId}/events")
  public ResponseEntity<Map<String, Object>> events(
      @AuthenticationPrincipal AuthUser user,
      @PathVariable Long moduleId,
      @RequestBody(required = false) Map<String, Object> body) {
    return privateOk(progress.applyEvents(user, moduleId, body));
  }

  @GetMapping("/courses/{courseId}")
  public ResponseEntity<Map<String, Object>> courseProgress(
      @AuthenticationPrincipal AuthUser user, @PathVariable Long courseId) {
    return privateOk(progress.courseProgress(user, courseId));
  }

  private static <T> ResponseEntity<T> privateOk(T body) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore().cachePrivate())
        .header(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION)
        .body(body);
  }
}