package com.qbitforce.learning.college;

import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class CollegesAdminController {

  private final CollegeLicenceService licences;

  public CollegesAdminController(CollegeLicenceService licences) {
    this.licences = licences;
  }

  @PostMapping("/enquiries/{id}/create-college-licence")
  public Map<String, Object> createCollegeLicence(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @Valid @RequestBody CreateCollegeLicenceRequest request,
      HttpServletRequest http) {
    return licences.createFromEnquiry(
        actor,
        id,
        request.collegeName(),
        request.city(),
        request.state(),
        request.allowedEmailDomains(),
        request.courseId(),
        request.seatsTotal(),
        toStart(request.startsAt()),
        toEnd(request.expiresAt()),
        request.adminName(),
        request.adminEmail(),
        ClientIp.from(http));
  }

  @GetMapping("/colleges")
  public List<Map<String, Object>> list() {
    return licences.listColleges();
  }

  @GetMapping("/colleges/deleted")
  public List<Map<String, Object>> listDeleted() {
    return licences.listDeletedColleges();
  }

  @GetMapping("/colleges/{collegeId}")
  public Map<String, Object> detail(@PathVariable Long collegeId) {
    return licences.collegeDetail(collegeId);
  }

  @PutMapping("/colleges/{collegeId}/status")
  public Map<String, Object> collegeStatus(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long collegeId,
      @Valid @RequestBody StatusRequest request,
      HttpServletRequest http) {
    return licences.setCollegeStatus(actor, collegeId, request.status(), ClientIp.from(http));
  }

  @PutMapping("/licences/{id}/seats")
  public Map<String, Object> changeSeats(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @Valid @RequestBody ChangeSeatsRequest request,
      HttpServletRequest http) {
    return licences.changeSeats(
        actor, id, request.seatsTotal(), request.reason(), ClientIp.from(http));
  }

  @PutMapping("/licences/{id}/expiry")
  public Map<String, Object> extendExpiry(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @Valid @RequestBody ExpiryRequest request,
      HttpServletRequest http) {
    return licences.extendExpiry(actor, id, toEnd(request.expiresAt()), ClientIp.from(http));
  }

  @PutMapping("/licences/{id}/status")
  public Map<String, Object> status(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @Valid @RequestBody StatusRequest request,
      HttpServletRequest http) {
    return licences.setLicenceStatus(actor, id, request.status(), ClientIp.from(http));
  }

  @PostMapping("/colleges/{collegeId}/admins")
  public Map<String, Object> addAdmin(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long collegeId,
      @Valid @RequestBody AddAdminRequest request,
      HttpServletRequest http) {
    return licences.addCollegeAdmin(
        actor, collegeId, request.email(), request.name(), ClientIp.from(http));
  }

  @PostMapping("/colleges/{collegeId}/admins/{adminId}/reset-temporary-password")
  public Map<String, Object> resetAdminPassword(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long collegeId,
      @PathVariable Long adminId,
      HttpServletRequest http) {
    return licences.resetCollegeAdminPassword(
        actor, collegeId, adminId, null, ClientIp.from(http));
  }

  @PostMapping("/colleges/{collegeId}/admins/{adminId}/reset-2fa")
  public void resetAdminTwoFactor(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long collegeId,
      @PathVariable Long adminId,
      HttpServletRequest http) {
    licences.resetCollegeAdminTwoFactor(actor, collegeId, adminId, ClientIp.from(http));
  }

  @DeleteMapping("/colleges/{collegeId}/admins/{adminId}")
  public ResponseEntity<Void> deleteAdmin(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long collegeId,
      @PathVariable Long adminId,
      HttpServletRequest http) {
    licences.deleteCollegeAdmin(actor, collegeId, adminId, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @DeleteMapping("/colleges/{collegeId}")
  public ResponseEntity<Void> deleteCollege(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long collegeId,
      @Valid @RequestBody ConfirmNameRequest request,
      HttpServletRequest http) {
    licences.deleteCollege(actor, collegeId, request.confirmName(), ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/colleges/{collegeId}/restore")
  public Map<String, Object> restoreCollege(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long collegeId,
      HttpServletRequest http) {
    return licences.restoreCollege(actor, collegeId, ClientIp.from(http));
  }

  @DeleteMapping("/colleges/{collegeId}/permanent")
  public ResponseEntity<Void> permanentlyDeleteCollege(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long collegeId,
      @Valid @RequestBody ConfirmNameRequest request,
      HttpServletRequest http) {
    licences.permanentlyDeleteCollege(actor, collegeId, request.confirmName(), ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/seat-requests/{id}/approve")
  public Map<String, Object> approve(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    return licences.approveSeatRequest(actor, id, ClientIp.from(http));
  }

  @PostMapping("/seat-requests/{id}/reject")
  public Map<String, Object> reject(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    return licences.rejectSeatRequest(actor, id, ClientIp.from(http));
  }

  private static LocalDateTime toStart(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    return LocalDate.parse(value.trim()).atStartOfDay();
  }

  private static LocalDateTime toEnd(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    return LocalDate.parse(value.trim()).atTime(LocalTime.of(23, 59, 59));
  }

  public record CreateCollegeLicenceRequest(
      @NotBlank @Size(max = 200) String collegeName,
      @NotBlank @Size(max = 120) String city,
      @NotBlank @Size(max = 120) String state,
      List<@Size(max = 120) String> allowedEmailDomains,
      Long courseId,
      @Min(1) @Max(10000) Integer seatsTotal,
      String startsAt,
      @NotBlank String expiresAt,
      @NotBlank @Size(max = 120) String adminName,
      @NotBlank @Email @Size(max = 255) String adminEmail) {}

  public record ChangeSeatsRequest(
      @Min(1) @Max(10000) int seatsTotal, @NotBlank @Size(max = 500) String reason) {}

  public record ExpiryRequest(@NotBlank String expiresAt) {}

  public record StatusRequest(@NotBlank @Size(max = 20) String status) {}

  public record AddAdminRequest(
      @NotBlank @Size(max = 120) String name, @NotBlank @Email @Size(max = 255) String email) {}

  public record ConfirmNameRequest(@NotBlank @Size(max = 200) String confirmName) {}
}
