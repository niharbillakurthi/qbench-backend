package com.qbitforce.learning.progress;

import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@RequestMapping("/api/admin/reports")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
public class AdminReportController {

  private final AdminReportService reports;
  private final ProgressService progress;

  public AdminReportController(AdminReportService reports, ProgressService progress) {
    this.reports = reports;
    this.progress = progress;
  }

  @GetMapping("/courses/{courseId}/overview")
  public Map<String, Object> overview(@PathVariable Long courseId) {
    return reports.courseOverview(courseId);
  }

  @GetMapping("/courses/{courseId}/lessons")
  public List<Map<String, Object>> lessons(@PathVariable Long courseId) {
    return reports.lessonReport(courseId);
  }

  @GetMapping("/courses/{courseId}/quizzes")
  public List<Map<String, Object>> quizzes(@PathVariable Long courseId) {
    return reports.quizReport(courseId);
  }

  @GetMapping("/students/{userId}/courses/{courseId}")
  @PreAuthorize("@adminAccess.canViewStudentProgress()")
  public Map<String, Object> studentProgress(
      @PathVariable Long userId, @PathVariable Long courseId) {
    return reports.studentProgress(userId, courseId);
  }

  @PostMapping("/students/{userId}/modules/{moduleId}/unlock")
  @PreAuthorize("hasRole('SUPER_ADMIN')")
  public Map<String, Object> unlockModule(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long userId,
      @PathVariable Long moduleId,
      @RequestBody UnlockRequest request,
      HttpServletRequest http) {
    return progress.adminUnlock(actor, userId, moduleId, request.reason(), ClientIp.from(http));
  }

  public record UnlockRequest(@NotBlank @Size(max = 500) String reason) {}
}