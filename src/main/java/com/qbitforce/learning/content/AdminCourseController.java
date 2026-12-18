package com.qbitforce.learning.content;

import com.qbitforce.learning.content.CourseUpdateRequest.Body;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@RequestMapping("/api/admin/courses")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
public class AdminCourseController {

  private final CourseService courses;

  public AdminCourseController(CourseService courses) {
    this.courses = courses;
  }

  @GetMapping
  public List<Map<String, Object>> list(
      @RequestParam(defaultValue = "false") boolean deletedOnly) {
    return courses.adminList(deletedOnly);
  }

  @PostMapping
  public Map<String, Object> create(
      @AuthenticationPrincipal AuthUser actor,
      @Valid @RequestBody CreateCourseRequest request,
      HttpServletRequest http) {
    return courses.create(actor, request.title(), ClientIp.from(http));
  }

  @PatchMapping("/reorder")
  public List<Map<String, Object>> reorder(
      @AuthenticationPrincipal AuthUser actor,
      @Valid @RequestBody ReorderCoursesRequest request,
      HttpServletRequest http) {
    return courses.reorder(actor, request.ids(), ClientIp.from(http));
  }

  @GetMapping("/{id}")
  public Map<String, Object> get(@PathVariable Long id) {
    return courses.adminGet(id);
  }

  @PutMapping("/{id}")
  public Map<String, Object> update(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @Valid @RequestBody Body request,
      HttpServletRequest http) {
    return courses.update(actor, id, request, ClientIp.from(http));
  }

  @PostMapping("/{id}/publish")
  public Map<String, Object> publish(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    return courses.publish(actor, id, ClientIp.from(http));
  }

  @PostMapping("/{id}/unpublish")
  public Map<String, Object> unpublish(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    return courses.unpublish(actor, id, ClientIp.from(http));
  }

  @PostMapping("/{id}/duplicate")
  public Map<String, Object> duplicate(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @Valid @RequestBody DuplicateCourseRequest request,
      HttpServletRequest http) {
    return courses.duplicate(actor, id, request.includeModules(), ClientIp.from(http));
  }

  @DeleteMapping("/{id}")
  public Map<String, Object> delete(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    return courses.softDelete(actor, id, ClientIp.from(http));
  }

  @PostMapping("/{id}/restore")
  public Map<String, Object> restore(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    return courses.restore(actor, id, ClientIp.from(http));
  }

  @DeleteMapping("/{id}/permanent")
  @PreAuthorize("hasRole('SUPER_ADMIN')")
  public ResponseEntity<Void> permanentDelete(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    courses.permanentDelete(actor, id, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/slug-available")
  public Map<String, Boolean> slugAvailable(
      @RequestParam String slug, @RequestParam(required = false) Long excludeId) {
    return Map.of("available", !courses.slugTaken(slug.trim(), excludeId));
  }

  public record CreateCourseRequest(@NotBlank @Size(max = 200) String title) {}

  public record ReorderCoursesRequest(@NotNull List<Long> ids) {}

  public record DuplicateCourseRequest(boolean includeModules) {}
}