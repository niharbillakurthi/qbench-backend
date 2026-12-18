package com.qbitforce.learning.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
public class AdminContentController {

  private final ContentService content;

  public AdminContentController(ContentService content) {
    this.content = content;
  }

  @GetMapping("/api/admin/dashboard")
  public Map<String, Object> dashboard() {
    return content.dashboard();
  }

  @GetMapping("/api/admin/courses/{courseId}/import/modules/preview")
  public Map<String, Object> importPreview(@PathVariable Long courseId) {
    return content.importPreview(courseId);
  }

  @PostMapping("/api/admin/courses/{courseId}/import/modules")
  public Map<String, Object> importModules(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      HttpServletRequest http) {
    return content.importModules(actor, courseId, ClientIp.from(http));
  }

  @GetMapping("/api/admin/courses/{courseId}/modules/tree")
  public Map<String, Object> tree(@PathVariable Long courseId) {
    return content.tree(courseId);
  }

  @PostMapping("/api/admin/courses/{courseId}/modules")
  public Map<String, Object> create(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @Valid @RequestBody CreateModuleRequest request,
      HttpServletRequest http) {
    return content.create(
        actor, courseId, request.parentId(), request.title(), ClientIp.from(http));
  }

  @GetMapping("/api/admin/courses/{courseId}/modules/{id}")
  public Map<String, Object> module(@PathVariable Long courseId, @PathVariable Long id) {
    return content.module(courseId, id);
  }

  @PutMapping("/api/admin/courses/{courseId}/modules/{id}")
  public Map<String, Object> update(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long id,
      @Valid @RequestBody UpdateModuleRequest request,
      HttpServletRequest http) {
    return content.update(
        actor,
        courseId,
        id,
        request.title(),
        request.slug(),
        request.summary(),
        request.numberMode(),
        request.customNumber(),
        request.estimatedMinutes(),
        request.coverImageUrl(),
        request.coverAlt(),
        request.status(),
        request.rowVersion(),
        ClientIp.from(http));
  }

  @DeleteMapping("/api/admin/courses/{courseId}/modules/{id}")
  public ResponseEntity<Void> delete(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long id,
      @RequestParam(defaultValue = "false") boolean permanent,
      HttpServletRequest http) {
    content.delete(actor, courseId, id, permanent, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/api/admin/courses/{courseId}/modules/{id}/restore")
  public Map<String, Object> restore(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long id,
      HttpServletRequest http) {
    return content.restore(actor, courseId, id, ClientIp.from(http));
  }

  @PatchMapping("/api/admin/courses/{courseId}/modules/{id}/move")
  public Map<String, Object> move(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long id,
      @Valid @RequestBody MoveModuleRequest request,
      HttpServletRequest http) {
    return content.move(
        actor,
        courseId,
        id,
        request.newParentId(),
        request.newIndex(),
        request.rowVersion(),
        ClientIp.from(http));
  }

  @PostMapping("/api/admin/courses/{courseId}/modules/{id}/duplicate")
  public Map<String, Object> duplicate(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long id,
      @Valid @RequestBody DuplicateModuleRequest request,
      HttpServletRequest http) {
    return content.duplicate(
        actor, courseId, id, request.includeChildren(), ClientIp.from(http));
  }

  @PostMapping("/api/admin/courses/{courseId}/modules/{id}/publish")
  public Map<String, Object> publish(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long id,
      @RequestBody(required = false) PublishModuleRequest request,
      HttpServletRequest http) {
    boolean include = request != null && request.includeChildren();
    return content.publish(actor, courseId, id, include, ClientIp.from(http));
  }

  @PostMapping("/api/admin/courses/{courseId}/modules/{id}/unpublish")
  public Map<String, Object> unpublish(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long id,
      HttpServletRequest http) {
    return content.unpublish(actor, courseId, id, ClientIp.from(http));
  }

  @GetMapping("/api/admin/courses/{courseId}/modules/{id}/content")
  public Map<String, Object> getContent(@PathVariable Long courseId, @PathVariable Long id) {
    return content.getContent(courseId, id);
  }

  @PutMapping("/api/admin/courses/{courseId}/modules/{id}/content/draft")
  public Map<String, Object> saveContentDraft(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long id,
      @Valid @RequestBody ContentRequest request,
      HttpServletRequest http) {
    return content.saveDraft(
        actor, courseId, id, request.blocks(), request.rowVersion(), ClientIp.from(http));
  }

  @PostMapping("/api/admin/courses/{courseId}/modules/{id}/content/publish")
  public Map<String, Object> publishContent(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long id,
      HttpServletRequest http) {
    return content.publishContent(actor, courseId, id, ClientIp.from(http));
  }

  @GetMapping("/api/admin/courses/{courseId}/modules/{id}/content/versions")
  public List<Map<String, Object>> versions(@PathVariable Long courseId, @PathVariable Long id) {
    return content.versions(courseId, id);
  }

  @PostMapping("/api/admin/courses/{courseId}/modules/{id}/content/versions/{version}/restore")
  public Map<String, Object> restoreVersion(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long id,
      @PathVariable int version,
      HttpServletRequest http) {
    return content.restoreVersion(actor, courseId, id, version, ClientIp.from(http));
  }

  @GetMapping("/api/admin/courses/{courseId}/modules/{id}/preview")
  public Map<String, Object> preview(@PathVariable Long courseId, @PathVariable Long id) {
    return content.preview(courseId, id);
  }

  public record CreateModuleRequest(Long parentId, @NotBlank @Size(max = 200) String title) {}

  public record UpdateModuleRequest(
      @NotBlank @Size(max = 200) String title,
      @Size(max = 160) String slug,
      @Size(max = 2000) String summary,
      @NotBlank @Pattern(regexp = "AUTO|CUSTOM") String numberMode,
      @Size(max = 20) String customNumber,
      @Min(1) @Max(600) Integer estimatedMinutes,
      @Size(max = 2000) String coverImageUrl,
      @Size(max = 300) String coverAlt,
      @Pattern(regexp = "DRAFT|PUBLISHED") String status,
      @NotNull Integer rowVersion) {}

  public record MoveModuleRequest(
      Long newParentId, @NotNull Integer newIndex, @NotNull Integer rowVersion) {}

  public record DuplicateModuleRequest(boolean includeChildren) {}

  public record PublishModuleRequest(boolean includeChildren) {}

  public record ContentRequest(@NotNull List<JsonNode> blocks, @NotNull Integer rowVersion) {}
}