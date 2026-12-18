package com.qbitforce.learning.students;

import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/student")
public class StudentController {

  private final CourseAccessService access;
  private final StudentProfileService profile;
  private final StudentAccessEvents events;

  public StudentController(
      CourseAccessService access, StudentProfileService profile, StudentAccessEvents events) {
    this.access = access;
    this.profile = profile;
    this.events = events;
  }

  @GetMapping("/me/courses")
  public List<Map<String, Object>> myCourses(@AuthenticationPrincipal AuthUser user) {
    if (!user.hasRole("STUDENT")) {
      return List.of();
    }
    return access.listActiveForStudent(user.id());
  }

  @GetMapping("/access/{courseSlug}")
  public Map<String, Object> accessCheck(
      @AuthenticationPrincipal AuthUser user, @PathVariable String courseSlug) {
    return access.accessSnapshot(user.id(), courseSlug);
  }

  @GetMapping(path = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter events(@AuthenticationPrincipal AuthUser user) {
    return events.subscribe(user.id());
  }

  @GetMapping("/profile")
  public Map<String, Object> profile(@AuthenticationPrincipal AuthUser user) {
    return profile.profile(user);
  }

  @PatchMapping("/profile")
  public Map<String, Object> updateProfile(
      @AuthenticationPrincipal AuthUser user, @Valid @RequestBody NameRequest request) {
    return profile.updateName(user, request.name());
  }

  @PostMapping("/profile/change-password")
  public Map<String, Object> changePassword(
      @AuthenticationPrincipal AuthUser user,
      @Valid @RequestBody ChangePasswordRequest request,
      HttpServletRequest http,
      HttpServletResponse response) {
    return profile.changePassword(
        user, request.currentPassword(), request.newPassword(), ClientIp.from(http), response);
  }

  @PostMapping("/profile/revoke-all-sessions")
  public ResponseEntity<Void> revokeSessions(@AuthenticationPrincipal AuthUser user) {
    profile.revokeAllSessions(user);
    return ResponseEntity.noContent().build();
  }

  public record NameRequest(@NotBlank @Size(max = 120) String name) {}

  public record ChangePasswordRequest(
      @NotBlank @Size(max = 200) String currentPassword,
      @NotBlank @Size(min = 10, max = 200) String newPassword) {}
}
