package com.qbitforce.learning.enquiry;

import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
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
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@RequestMapping("/api/admin/enquiries")
@PreAuthorize("@adminAccess.canViewEnquiries()")
public class EnquiryAdminController {

  private final EnquiryService enquiries;
  private final EnquiryEvents events;

  public EnquiryAdminController(EnquiryService enquiries, EnquiryEvents events) {
    this.enquiries = enquiries;
    this.events = events;
  }

  @GetMapping
  public List<Map<String, Object>> list(
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String type,
      @RequestParam(required = false) String email) {
    return enquiries.list(status, type, email);
  }

  @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter stream() {
    return events.subscribe();
  }

  @GetMapping("/{id}")
  public Map<String, Object> detail(@PathVariable Long id) {
    return enquiries.detail(id);
  }

  @PostMapping("/{id}/notes")
  @PreAuthorize("hasRole('SUPER_ADMIN')")
  public Map<String, Object> note(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @Valid @RequestBody NoteRequest request,
      HttpServletRequest http) {
    return enquiries.addNote(actor, id, request.body(), ClientIp.from(http));
  }

  @PutMapping("/{id}/assign")
  @PreAuthorize("hasRole('SUPER_ADMIN')")
  public Map<String, Object> assign(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @RequestBody AssignRequest request,
      HttpServletRequest http) {
    return enquiries.assign(actor, id, request.assigneeId(), ClientIp.from(http));
  }

  @PutMapping("/{id}/status")
  @PreAuthorize("hasRole('SUPER_ADMIN')")
  public Map<String, Object> status(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @Valid @RequestBody StatusRequest request,
      HttpServletRequest http) {
    return enquiries.updateStatus(actor, id, request.status(), ClientIp.from(http));
  }

  @PostMapping("/{id}/grant-access")
  @PreAuthorize("hasRole('SUPER_ADMIN')")
  public Map<String, Object> grantAccess(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @RequestBody(required = false) GrantRequest request,
      HttpServletRequest http) {
    GrantRequest body = request == null ? new GrantRequest(null, null, null) : request;
    return enquiries.grantAccess(
        actor, id, body.courseId(), body.days(), body.note(), ClientIp.from(http));
  }

  @PostMapping("/{id}/decline-access")
  @PreAuthorize("hasRole('SUPER_ADMIN')")
  public Map<String, Object> declineAccess(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @RequestBody(required = false) DeclineRequest request,
      HttpServletRequest http) {
    DeclineRequest body = request == null ? new DeclineRequest(null) : request;
    return enquiries.declineAccess(actor, id, body.note(), ClientIp.from(http));
  }

  @DeleteMapping("/{id}")
  @PreAuthorize("hasRole('SUPER_ADMIN')")
  public ResponseEntity<Void> delete(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    enquiries.delete(actor, id, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/{id}/restore")
  @PreAuthorize("hasRole('SUPER_ADMIN')")
  public Map<String, Object> restore(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    return enquiries.restore(actor, id, ClientIp.from(http));
  }

  @DeleteMapping("/{id}/permanent")
  @PreAuthorize("hasRole('SUPER_ADMIN')")
  public ResponseEntity<Void> permanentlyDelete(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    enquiries.permanentlyDelete(actor, id, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  public record NoteRequest(@NotBlank @Size(max = 2000) String body) {}

  public record AssignRequest(Long assigneeId) {}

  public record StatusRequest(@NotBlank @Size(max = 30) String status) {}

  public record GrantRequest(Long courseId, Integer days, @Size(max = 500) String note) {}

  public record DeclineRequest(@Size(max = 500) String note) {}
}