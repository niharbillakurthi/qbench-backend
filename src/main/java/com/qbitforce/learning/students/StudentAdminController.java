package com.qbitforce.learning.students;

import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import com.qbitforce.learning.users.Emails;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/students")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class StudentAdminController {

  private final StudentAdminService students;
  private final CourseAccessService access;

  public StudentAdminController(StudentAdminService students, CourseAccessService access) {
    this.students = students;
    this.access = access;
  }

  @GetMapping
  public List<Map<String, Object>> list(
      @RequestParam(required = false) String q, @RequestParam(required = false) Boolean disabled) {
    return students.list(q, disabled);
  }

  @PostMapping
  public Map<String, Object> create(
      @AuthenticationPrincipal AuthUser actor,
      @Valid @RequestBody CreateStudentRequest request,
      HttpServletRequest http) {
    return students.create(
        actor,
        request.email(),
        request.name(),
        request.temporaryPassword(),
        request.keepProgress(),
        ClientIp.from(http));
  }

  @GetMapping("/{id}")
  public Map<String, Object> detail(@PathVariable Long id) {
    return students.detail(id);
  }

  @PostMapping("/{id}/grants")
  public Map<String, Object> addGrant(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @Valid @RequestBody GrantRequest request,
      HttpServletRequest http) {
    return students.grantAccess(
        actor,
        id,
        request.courseId(),
        request.days(),
        request.note(),
        request.temporaryPassword(),
        ClientIp.from(http));
  }

  @PutMapping("/grants/{grantId}/extend")
  public Map<String, Object> extendGrant(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long grantId,
      @Valid @RequestBody ExtendRequest request,
      HttpServletRequest http) {
    return access.extend(actor, grantId, request.days(), ClientIp.from(http));
  }

  @PutMapping("/grants/{grantId}/revoke")
  public Map<String, Object> revokeGrant(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long grantId,
      HttpServletRequest http) {
    return access.revoke(actor, grantId, ClientIp.from(http));
  }

  @PostMapping("/{id}/resend-invite")
  public Map<String, Object> resendInvite(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    students.resendInvite(actor, id, ClientIp.from(http));
    return students.detail(id);
  }

  @PostMapping("/{id}/reset-temporary-password")
  public Map<String, Object> resetTemporaryPassword(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @RequestBody(required = false) TempPasswordRequest request,
      HttpServletRequest http) {
    String password = request == null ? null : request.temporaryPassword();
    return students.resetTemporaryPassword(actor, id, password, ClientIp.from(http));
  }

  @PutMapping("/{id}/disabled")
  public Map<String, Object> disabled(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @RequestBody DisabledRequest request,
      HttpServletRequest http) {
    return students.setDisabled(actor, id, request.disabled(), ClientIp.from(http));
  }

  @PostMapping("/{id}/revoke-sessions")
  public ResponseEntity<Void> revokeSessions(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    students.revokeSessions(actor, id, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/{id}/reset-2fa")
  public ResponseEntity<Void> resetTwoFactor(@PathVariable Long id) {
    students.resetTwoFactor(id);
    return ResponseEntity.noContent().build();
  }

  @DeleteMapping("/{id}")
  public ResponseEntity<Void> delete(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    students.delete(actor, id, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/{id}/permanent-delete")
  public Map<String, Object> permanentlyDelete(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @Valid @RequestBody PermanentDeleteRequest request,
      HttpServletRequest http) {
    return students.permanentlyDelete(actor, id, request.confirmEmail(), ClientIp.from(http));
  }

  @PostMapping("/{id}/move-college")
  public Map<String, Object> moveCollege(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @Valid @RequestBody MoveCollegeRequest request,
      HttpServletRequest http) {
    return students.moveToCollege(actor, id, request.licenceId(), ClientIp.from(http));
  }

  public record CreateStudentRequest(
      @NotBlank @Size(max = 255) String email,
      @NotBlank @Size(max = 120) String name,
      @Size(max = 200) String temporaryPassword,
      Boolean keepProgress) {
    public CreateStudentRequest {
      email = Emails.normalize(email);
    }
  }

  public record PermanentDeleteRequest(@NotBlank @Size(max = 255) String confirmEmail) {
    public PermanentDeleteRequest {
      confirmEmail = Emails.normalize(confirmEmail);
    }
  }

  public record MoveCollegeRequest(@NotNull Long licenceId) {}

  public record GrantRequest(
      Long courseId,
      @Min(1) Integer days,
      @Size(max = 500) String note,
      @Size(max = 200) String temporaryPassword) {}

  public record ExtendRequest(@Min(1) int days) {}

  public record DisabledRequest(boolean disabled) {}

  public record TempPasswordRequest(@Size(max = 200) String temporaryPassword) {}
}
