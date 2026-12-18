package com.qbitforce.learning.feedback;

import com.qbitforce.learning.feedback.FeedbackReportService.Range;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@RequestMapping("/api/admin/reports/feedback")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
public class FeedbackReportController {

  private static final int ATTENTION_LIMIT = 3;

  private final FeedbackReportService reports;

  public FeedbackReportController(FeedbackReportService reports) {
    this.reports = reports;
  }

  @GetMapping("/courses/{courseId}")
  public Map<String, Object> course(
      @PathVariable Long courseId,
      @RequestParam(required = false) String from,
      @RequestParam(required = false) String to) {
    return reports.courseReport(courseId, Range.parse(from, to));
  }

  @GetMapping("/courses/{courseId}/lessons/{moduleId}")
  public Map<String, Object> lesson(
      @PathVariable Long courseId,
      @PathVariable Long moduleId,
      @RequestParam(required = false) String from,
      @RequestParam(required = false) String to) {
    return reports.lessonDetail(courseId, moduleId, Range.parse(from, to));
  }

  @GetMapping("/courses/{courseId}/export")
  public ResponseEntity<byte[]> export(
      @PathVariable Long courseId,
      @RequestParam(required = false) String from,
      @RequestParam(required = false) String to) {
    byte[] body = reports.csv(courseId, Range.parse(from, to)).getBytes(StandardCharsets.UTF_8);
    return ResponseEntity.ok()
        .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename("course-" + courseId + "-feedback.csv").build().toString())
        .body(body);
  }

  @GetMapping("/attention")
  public List<Map<String, Object>> attention() {
    return reports.attention(ATTENTION_LIMIT);
  }
}
