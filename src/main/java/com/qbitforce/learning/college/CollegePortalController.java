package com.qbitforce.learning.college;

import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import com.qbitforce.learning.users.Emails;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@RequestMapping("/api/college")
@PreAuthorize("hasRole('COLLEGE_ADMIN')")
public class CollegePortalController {

  private final CollegePortalService portal;

  public CollegePortalController(CollegePortalService portal) {
    this.portal = portal;
  }

  @GetMapping("/dashboard")
  public Map<String, Object> dashboard(@AuthenticationPrincipal AuthUser actor) {
    return portal.dashboard(actor);
  }

  @PostMapping("/seat-requests")
  public Map<String, Object> seatRequest(
      @AuthenticationPrincipal AuthUser actor, @Valid @RequestBody SeatRequestBody request) {
    return portal.createSeatRequest(
        actor, request.licenceId(), request.extraSeats(), request.message());
  }

  @GetMapping("/students")
  public List<Map<String, Object>> students(
      @AuthenticationPrincipal AuthUser actor,
      @RequestParam(required = false) String q,
      @RequestParam(required = false) String status) {
    return portal.listStudents(actor, q, status);
  }

  @PostMapping("/students")
  public Map<String, Object> addStudent(
      @AuthenticationPrincipal AuthUser actor,
      @Valid @RequestBody AddStudentRequest request,
      HttpServletRequest http) {
    return portal.addStudent(
        actor,
        request.licenceId(),
        request.name(),
        request.email(),
        request.rollNumber(),
        request.keepProgress(),
        ClientIp.from(http));
  }

  @PostMapping("/students/import/preview")
  public Map<String, Object> importPreview(
      @AuthenticationPrincipal AuthUser actor, @Valid @RequestBody ImportRequest request) {
    return portal.importPreview(actor, request.licenceId(), toRows(request.rows()));
  }

  @PostMapping("/students/import/confirm")
  public Map<String, Object> importConfirm(
      @AuthenticationPrincipal AuthUser actor,
      @Valid @RequestBody ImportRequest request,
      HttpServletRequest http) {
    return portal.importConfirm(actor, request.licenceId(), toRows(request.rows()), ClientIp.from(http));
  }

  @PostMapping("/students/{id}/remove")
  public ResponseEntity<Void> remove(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    portal.removeStudent(actor, id, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/students/{id}/reset-temporary-password")
  public Map<String, Object> resetPassword(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @RequestBody(required = false) TempPasswordBody body,
      HttpServletRequest http) {
    return portal.resetStudentPassword(
        actor, id, body == null ? null : body.temporaryPassword(), ClientIp.from(http));
  }

  @GetMapping("/reports/overview")
  public Map<String, Object> reportOverview(@AuthenticationPrincipal AuthUser actor) {
    return portal.reportOverview(actor);
  }

  @GetMapping("/reports/students/{id}")
  public Map<String, Object> reportStudent(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id) {
    return portal.reportStudent(actor, id);
  }

  @GetMapping(value = "/reports/export.csv", produces = "text/csv")
  public ResponseEntity<String> exportCsv(@AuthenticationPrincipal AuthUser actor) {
    List<Map<String, Object>> rows = portal.exportStudentsCsv(actor);
    StringBuilder csv = new StringBuilder("name,email,roll_number,progress,status\n");
    for (Map<String, Object> row : rows) {
      csv.append(csvCell(row.get("name")))
          .append(',')
          .append(csvCell(row.get("email")))
          .append(',')
          .append(csvCell(row.get("rollNumber")))
          .append(',')
          .append(csvCell(row.get("percent")))
          .append(',')
          .append(csvCell(row.get("status")))
          .append('\n');
    }
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"college-report.csv\"")
        .contentType(MediaType.parseMediaType("text/csv"))
        .body(csv.toString());
  }

  private static List<CollegePortalService.ImportRow> toRows(List<ImportRowBody> rows) {
    return rows.stream()
        .map(row -> new CollegePortalService.ImportRow(row.name(), row.email(), row.rollNumber()))
        .toList();
  }

  private static String csvCell(Object value) {
    String text = value == null ? "" : String.valueOf(value);
    if (text.contains(",") || text.contains("\"") || text.contains("\n")) {
      return "\"" + text.replace("\"", "\"\"") + "\"";
    }
    return text;
  }

  public record SeatRequestBody(
      @NotNull Long licenceId,
      @Min(1) @Max(10000) int extraSeats,
      @Size(max = 1000) String message) {}

  public record AddStudentRequest(
      @NotNull Long licenceId,
      @NotBlank @Size(max = 120) String name,
      @NotBlank @Size(max = 255) String email,
      @Size(max = 80) String rollNumber,
      Boolean keepProgress) {
    public AddStudentRequest {
      email = Emails.normalize(email);
    }
  }

  public record ImportRequest(
      @NotNull Long licenceId, @NotNull List<@Valid ImportRowBody> rows) {}

  public record ImportRowBody(
      @NotBlank @Size(max = 120) String name,
      @NotBlank @Size(max = 255) String email,
      @Size(max = 80) String rollNumber) {}

  public record TempPasswordBody(@Size(max = 200) String temporaryPassword) {}
}
