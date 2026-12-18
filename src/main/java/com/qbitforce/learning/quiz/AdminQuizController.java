package com.qbitforce.learning.quiz;

import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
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
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
public class AdminQuizController {

  private final QuizSettingsService settings;
  private final QuizService quizzes;
  private final QuestionBankService bank;
  private final QuizExcelService excel;
  private final QuizReportService reports;

  public AdminQuizController(
      QuizSettingsService settings,
      QuizService quizzes,
      QuestionBankService bank,
      QuizExcelService excel,
      QuizReportService reports) {
    this.settings = settings;
    this.quizzes = quizzes;
    this.bank = bank;
    this.excel = excel;
    this.reports = reports;
  }

  @GetMapping("/quiz/settings")
  @PreAuthorize("hasRole('SUPER_ADMIN')")
  public Map<String, Object> globalSettings() {
    return settings.getGlobal();
  }

  @PutMapping("/quiz/settings")
  @PreAuthorize("hasRole('SUPER_ADMIN')")
  public Map<String, Object> updateGlobalSettings(
      @AuthenticationPrincipal AuthUser actor,
      @RequestBody Map<String, Object> body,
      HttpServletRequest http) {
    return settings.updateGlobal(actor, body, ClientIp.from(http));
  }

  @GetMapping("/courses/{courseId}/quiz/settings")
  public Map<String, Object> courseSettings(@PathVariable Long courseId) {
    return settings.getCourse(courseId);
  }

  @PutMapping("/courses/{courseId}/quiz/settings")
  public Map<String, Object> updateCourseSettings(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @RequestBody Map<String, Object> body,
      HttpServletRequest http) {
    return settings.updateCourse(actor, courseId, body, ClientIp.from(http));
  }

  @GetMapping("/quizzes")
  public List<Map<String, Object>> listQuizzes(@RequestParam Long courseId) {
    quizzes.ensureCourseQuizzes(courseId);
    return quizzes.listForCourse(courseId);
  }

  @GetMapping("/quizzes/{quizId}")
  public Map<String, Object> getQuiz(@PathVariable Long quizId) {
    return quizzes.get(quizId);
  }

  @PutMapping("/quizzes/{quizId}")
  public Map<String, Object> updateQuiz(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long quizId,
      @RequestBody Map<String, Object> body,
      HttpServletRequest http) {
    return quizzes.update(actor, quizId, body, ClientIp.from(http));
  }

  @PostMapping("/quizzes/{quizId}/publish")
  public Map<String, Object> publishQuiz(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long quizId,
      HttpServletRequest http) {
    return quizzes.publish(actor, quizId, ClientIp.from(http));
  }

  @PostMapping("/quizzes/{quizId}/unpublish")
  public Map<String, Object> unpublishQuiz(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long quizId,
      HttpServletRequest http) {
    return quizzes.unpublish(actor, quizId, ClientIp.from(http));
  }

  @GetMapping("/quizzes/{quizId}/settings")
  public Map<String, Object> quizSettingsByQuiz(@PathVariable Long quizId) {
    Quiz quiz = quizzes.requireQuiz(quizId);
    return settings.getQuiz(quiz.getCourseId(), quizId);
  }

  @PutMapping("/quizzes/{quizId}/settings")
  public Map<String, Object> updateQuizSettingsByQuiz(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long quizId,
      @RequestBody Map<String, Object> body,
      HttpServletRequest http) {
    Quiz quiz = quizzes.requireQuiz(quizId);
    return settings.updateQuiz(actor, quiz.getCourseId(), quizId, body, ClientIp.from(http));
  }

  @GetMapping("/courses/{courseId}/modules/{moduleId}/quiz-link")
  public Map<String, Object> moduleQuizLink(
      @PathVariable Long courseId, @PathVariable Long moduleId) {
    return quizzes.moduleQuizLink(courseId, moduleId);
  }

  @GetMapping("/courses/{courseId}/quizzes/{quizId}/bank")
  public Map<String, Object> bank(
      @PathVariable Long courseId,
      @PathVariable Long quizId,
      @RequestParam(required = false) String difficulty,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String search) {
    return bank.bank(courseId, quizId, difficulty, status, search);
  }

  @GetMapping("/quizzes/{quizId}/bank")
  public Map<String, Object> bankByQuiz(
      @PathVariable Long quizId,
      @RequestParam(required = false) String difficulty,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String search) {
    Quiz quiz = quizzes.requireQuiz(quizId);
    return bank.bank(quiz.getCourseId(), quizId, difficulty, status, search);
  }

  @PostMapping("/courses/{courseId}/quizzes/{quizId}/questions")
  public Map<String, Object> createQuestion(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long quizId,
      @RequestBody Map<String, Object> body,
      HttpServletRequest http) {
    return bank.create(actor, courseId, quizId, body, ClientIp.from(http));
  }

  @PostMapping("/quizzes/{quizId}/questions")
  public Map<String, Object> createQuestionByQuiz(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long quizId,
      @RequestBody Map<String, Object> body,
      HttpServletRequest http) {
    Quiz quiz = quizzes.requireQuiz(quizId);
    return bank.create(actor, quiz.getCourseId(), quizId, body, ClientIp.from(http));
  }

  @GetMapping("/courses/{courseId}/quizzes/{quizId}/questions/{questionId}")
  public Map<String, Object> getQuestion(
      @PathVariable Long courseId,
      @PathVariable Long quizId,
      @PathVariable Long questionId) {
    return bank.get(courseId, quizId, questionId);
  }

  @GetMapping("/quizzes/{quizId}/questions/{questionId}")
  public Map<String, Object> getQuestionByQuiz(
      @PathVariable Long quizId, @PathVariable Long questionId) {
    Quiz quiz = quizzes.requireQuiz(quizId);
    return bank.get(quiz.getCourseId(), quizId, questionId);
  }

  @PutMapping("/courses/{courseId}/quizzes/{quizId}/questions/{questionId}")
  public Map<String, Object> updateQuestion(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long quizId,
      @PathVariable Long questionId,
      @RequestBody Map<String, Object> body,
      HttpServletRequest http) {
    return bank.update(actor, courseId, quizId, questionId, body, ClientIp.from(http));
  }

  @PutMapping("/quizzes/{quizId}/questions/{questionId}")
  public Map<String, Object> updateQuestionByQuiz(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long quizId,
      @PathVariable Long questionId,
      @RequestBody Map<String, Object> body,
      HttpServletRequest http) {
    Quiz quiz = quizzes.requireQuiz(quizId);
    return bank.update(actor, quiz.getCourseId(), quizId, questionId, body, ClientIp.from(http));
  }

  @DeleteMapping("/courses/{courseId}/quizzes/{quizId}/questions/{questionId}")
  public ResponseEntity<Void> deleteQuestion(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long quizId,
      @PathVariable Long questionId,
      HttpServletRequest http) {
    bank.delete(actor, courseId, quizId, questionId, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @DeleteMapping("/quizzes/{quizId}/questions/{questionId}")
  public ResponseEntity<Void> deleteQuestionByQuiz(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long quizId,
      @PathVariable Long questionId,
      HttpServletRequest http) {
    Quiz quiz = quizzes.requireQuiz(quizId);
    bank.delete(actor, quiz.getCourseId(), quizId, questionId, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/courses/{courseId}/quizzes/{quizId}/questions/{questionId}/duplicate")
  public Map<String, Object> duplicateQuestion(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long quizId,
      @PathVariable Long questionId,
      HttpServletRequest http) {
    return bank.duplicate(actor, courseId, quizId, questionId, ClientIp.from(http));
  }

  @PostMapping("/quizzes/{quizId}/questions/{questionId}/duplicate")
  public Map<String, Object> duplicateQuestionByQuiz(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long quizId,
      @PathVariable Long questionId,
      HttpServletRequest http) {
    Quiz quiz = quizzes.requireQuiz(quizId);
    return bank.duplicate(actor, quiz.getCourseId(), quizId, questionId, ClientIp.from(http));
  }

  @PostMapping("/courses/{courseId}/quizzes/{quizId}/questions/{questionId}/status")
  public Map<String, Object> toggleQuestionStatus(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long quizId,
      @PathVariable Long questionId,
      HttpServletRequest http) {
    return bank.toggleStatus(actor, courseId, quizId, questionId, ClientIp.from(http));
  }

  @PostMapping("/quizzes/{quizId}/questions/{questionId}/status")
  public Map<String, Object> toggleQuestionStatusByQuiz(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long quizId,
      @PathVariable Long questionId,
      HttpServletRequest http) {
    Quiz quiz = quizzes.requireQuiz(quizId);
    return bank.toggleStatus(actor, quiz.getCourseId(), quizId, questionId, ClientIp.from(http));
  }

  @GetMapping("/quizzes/{quizId}/import/template")
  public ResponseEntity<byte[]> quizTemplate() {
    return templateResponse();
  }

  @GetMapping("/courses/{courseId}/quiz/import/template")
  public ResponseEntity<byte[]> courseTemplate() {
    return templateResponse();
  }

  @PostMapping(
      value = "/courses/{courseId}/quizzes/{quizId}/import/dry-run",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public Map<String, Object> quizDryRun(
      @PathVariable Long courseId,
      @PathVariable Long quizId,
      @RequestParam("file") MultipartFile file)
      throws Exception {
    return excel.dryRun(courseId, quizId, file.getBytes());
  }

  @PostMapping(
      value = "/quizzes/{quizId}/import/dry-run",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public Map<String, Object> quizDryRunShort(
      @PathVariable Long quizId, @RequestParam("file") MultipartFile file) throws Exception {
    Quiz quiz = quizzes.requireQuiz(quizId);
    return excel.dryRun(quiz.getCourseId(), quizId, file.getBytes());
  }

  @PostMapping(
      value = "/courses/{courseId}/quizzes/{quizId}/import",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public Map<String, Object> quizImport(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @PathVariable Long quizId,
      @RequestParam("file") MultipartFile file,
      HttpServletRequest http)
      throws Exception {
    return excel.commitImport(actor, courseId, quizId, file.getBytes(), ClientIp.from(http));
  }

  @PostMapping(
      value = "/quizzes/{quizId}/import",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public Map<String, Object> quizImportShort(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long quizId,
      @RequestParam("file") MultipartFile file,
      HttpServletRequest http)
      throws Exception {
    Quiz quiz = quizzes.requireQuiz(quizId);
    return excel.commitImport(actor, quiz.getCourseId(), quizId, file.getBytes(), ClientIp.from(http));
  }

  @PostMapping(
      value = "/courses/{courseId}/quiz/import/dry-run",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public Map<String, Object> courseDryRun(
      @PathVariable Long courseId, @RequestParam("file") MultipartFile file) throws Exception {
    return excel.dryRun(courseId, null, file.getBytes());
  }

  @PostMapping(
      value = "/courses/{courseId}/quiz/import",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public Map<String, Object> courseImport(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @RequestParam("file") MultipartFile file,
      HttpServletRequest http)
      throws Exception {
    return excel.commitImport(actor, courseId, null, file.getBytes(), ClientIp.from(http));
  }

  @GetMapping("/courses/{courseId}/quizzes/{quizId}/report")
  public Map<String, Object> report(@PathVariable Long courseId, @PathVariable Long quizId) {
    return reports.quizReport(courseId, quizId);
  }

  @GetMapping("/quizzes/{quizId}/report")
  public Map<String, Object> reportByQuiz(@PathVariable Long quizId) {
    Quiz quiz = quizzes.requireQuiz(quizId);
    return reports.quizReport(quiz.getCourseId(), quizId);
  }

  @GetMapping("/students/{userId}/quiz-history")
  public List<Map<String, Object>> studentQuizHistory(@PathVariable Long userId) {
    return reports.studentHistory(userId);
  }

  private ResponseEntity<byte[]> templateResponse() {
    byte[] bytes = excel.buildTemplate();
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename=\"quiz-questions-template.xlsx\"")
        .contentType(
            MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
        .body(bytes);
  }
}