package com.qbitforce.learning.quiz;

import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.security.AuthUser;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class QuizSettingsService {

  public static final String SCOPE_GLOBAL = "GLOBAL";
  public static final String SCOPE_COURSE = "COURSE";
  public static final String SCOPE_QUIZ = "QUIZ";

  private final QuizSettingsRepository settings;
  private final CourseRepository courses;
  private final QuizRepository quizzes;
  private final AuditService audit;

  public QuizSettingsService(
      QuizSettingsRepository settings,
      CourseRepository courses,
      QuizRepository quizzes,
      AuditService audit) {
    this.settings = settings;
    this.courses = courses;
    this.quizzes = quizzes;
    this.audit = audit;
  }

  @Transactional(readOnly = true)
  public QuizSettings requireGlobalRow() {
    return settings
        .findByScopeAndScopeIdIsNull(SCOPE_GLOBAL)
        .orElseThrow(() -> new ApiException(500, "Global quiz settings are missing", null));
  }

  @Transactional(readOnly = true)
  public Map<String, Object> getGlobal() {
    return toMap(requireGlobalRow(), SCOPE_GLOBAL, null);
  }

  @Transactional
  public Map<String, Object> updateGlobal(AuthUser actor, Map<String, Object> patch, String ip) {
    if (!actor.hasRole("SUPER_ADMIN")) {
      throw new ApiException(403, "Only a super admin can change global quiz settings", null);
    }
    QuizSettings row = requireGlobalRow();
    Map<String, Object> before = toMap(row, SCOPE_GLOBAL, null);
    applyPatch(row, patch);
    row.setUpdatedBy(actor.id());
    row.setUpdatedAt(Time.now());
    settings.save(row);
    audit.record(
        actor.id(),
        actor.email(),
        "UPDATE",
        "quiz_settings",
        "GLOBAL",
        before,
        toMap(row, SCOPE_GLOBAL, null),
        ip);
    return toMap(row, SCOPE_GLOBAL, null);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> getCourse(Long courseId) {
    requireCourse(courseId);
    QuizSettings global = requireGlobalRow();
    QuizSettings course =
        settings.findByScopeAndScopeId(SCOPE_COURSE, courseId).orElse(null);
    return toMap(merge(global, course, null), SCOPE_COURSE, courseId);
  }

  @Transactional
  public Map<String, Object> updateCourse(
      AuthUser actor, Long courseId, Map<String, Object> patch, String ip) {
    requireCourse(courseId);
    QuizSettings row =
        settings
            .findByScopeAndScopeId(SCOPE_COURSE, courseId)
            .orElseGet(
                () -> {
                  QuizSettings copy = copyFrom(requireGlobalRow());
                  copy.setScope(SCOPE_COURSE);
                  copy.setScopeId(courseId);
                  return copy;
                });
    Map<String, Object> before = getCourse(courseId);
    applyPatch(row, patch);
    row.setUpdatedBy(actor.id());
    row.setUpdatedAt(Time.now());
    settings.save(row);
    audit.record(
        actor.id(),
        actor.email(),
        "UPDATE",
        "quiz_settings",
        "COURSE:" + courseId,
        before,
        getCourse(courseId),
        ip);
    return getCourse(courseId);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> getQuiz(Long courseId, Long quizId) {
    Quiz quiz = requireQuizInCourse(courseId, quizId);
    return effectiveMap(quiz);
  }

  @Transactional
  public Map<String, Object> updateQuiz(
      AuthUser actor, Long courseId, Long quizId, Map<String, Object> patch, String ip) {
    requireQuizInCourse(courseId, quizId);
    QuizSettings global = requireGlobalRow();
    QuizSettings row =
        settings
            .findByScopeAndScopeId(SCOPE_QUIZ, quizId)
            .orElseGet(
                () -> {
                  QuizSettings course =
                      settings.findByScopeAndScopeId(SCOPE_COURSE, courseId).orElse(null);
                  QuizSettings copy = copyFrom(merge(global, course, null));
                  copy.setScope(SCOPE_QUIZ);
                  copy.setScopeId(quizId);
                  return copy;
                });
    Map<String, Object> before = getQuiz(courseId, quizId);
    applyPatch(row, patch);
    row.setUpdatedBy(actor.id());
    row.setUpdatedAt(Time.now());
    settings.save(row);
    audit.record(
        actor.id(),
        actor.email(),
        "UPDATE",
        "quiz_settings",
        "QUIZ:" + quizId,
        before,
        getQuiz(courseId, quizId),
        ip);
    return getQuiz(courseId, quizId);
  }

  @Transactional(readOnly = true)
  public QuizSettings effectiveEntity(Long quizId) {
    Quiz quiz =
        quizzes
            .findById(quizId)
            .orElseThrow(() -> new ApiException(404, "That quiz does not exist", null));
    return mergeLayers(quiz);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> effectiveMap(Long quizId) {
    Quiz quiz =
        quizzes
            .findById(quizId)
            .orElseThrow(() -> new ApiException(404, "That quiz does not exist", null));
    return effectiveMap(quiz);
  }

  private Map<String, Object> effectiveMap(Quiz quiz) {
    QuizSettings merged = mergeLayers(quiz);
    return toMap(merged, "EFFECTIVE", quiz.getId());
  }

  private QuizSettings mergeLayers(Quiz quiz) {
    QuizSettings global = requireGlobalRow();
    QuizSettings course =
        settings.findByScopeAndScopeId(SCOPE_COURSE, quiz.getCourseId()).orElse(null);
    QuizSettings quizRow =
        settings.findByScopeAndScopeId(SCOPE_QUIZ, quiz.getId()).orElse(null);
    QuizSettings merged = merge(global, course, quizRow);
  if (QuizService.KIND_FINAL.equals(quiz.getKind()) && quizRow == null) {
      applyFinalDefaults(merged);
    }
    return merged;
  }

  private static void applyFinalDefaults(QuizSettings merged) {
    merged.setQuestionCount(20);
    merged.setEasyCount(8);
    merged.setMediumCount(8);
    merged.setHardCount(4);
    merged.setPassPercent(70);
    merged.setSource("BOTH");
  }

  /** Pure merge: quiz overrides course overrides global. */
  public static QuizSettings merge(QuizSettings global, QuizSettings course, QuizSettings quiz) {
    QuizSettings out = copyFrom(global);
    if (course != null) {
      overlay(out, course);
    }
    if (quiz != null) {
      overlay(out, quiz);
    }
    return out;
  }

  private static void overlay(QuizSettings target, QuizSettings source) {
    target.setQuestionCount(source.getQuestionCount());
    target.setEasyCount(source.getEasyCount());
    target.setMediumCount(source.getMediumCount());
    target.setHardCount(source.getHardCount());
    target.setPassPercent(source.getPassPercent());
    target.setTimeLimitMinutes(source.getTimeLimitMinutes());
    target.setMaxAttempts(source.getMaxAttempts());
    target.setCooldownMinutes(source.getCooldownMinutes());
    target.setShuffleOptions(source.isShuffleOptions());
    target.setShowAnswersAfterSubmit(source.getShowAnswersAfterSubmit());
    target.setRequireModuleCompletion(source.isRequireModuleCompletion());
    if (source.getSource() != null) {
      target.setSource(source.getSource());
    }
    target.setRequireAllModuleQuizzesPassed(source.isRequireAllModuleQuizzesPassed());
    target.setAdvanceToNextOnPass(source.isAdvanceToNextOnPass());
  }

  private static QuizSettings copyFrom(QuizSettings source) {
    QuizSettings copy = new QuizSettings();
    copy.setScope(source.getScope());
    copy.setScopeId(source.getScopeId());
    overlay(copy, source);
    return copy;
  }

  private static void applyPatch(QuizSettings row, Map<String, Object> patch) {
    if (patch == null) {
      return;
    }
    if (patch.containsKey("questionCount")) {
      row.setQuestionCount(intVal(patch.get("questionCount"), row.getQuestionCount()));
    }
    if (patch.containsKey("easyCount")) {
      row.setEasyCount(intVal(patch.get("easyCount"), row.getEasyCount()));
    }
    if (patch.containsKey("mediumCount")) {
      row.setMediumCount(intVal(patch.get("mediumCount"), row.getMediumCount()));
    }
    if (patch.containsKey("hardCount")) {
      row.setHardCount(intVal(patch.get("hardCount"), row.getHardCount()));
    }
    if (patch.containsKey("passPercent")) {
      row.setPassPercent(intVal(patch.get("passPercent"), row.getPassPercent()));
    }
    if (patch.containsKey("timeLimitMinutes")) {
      row.setTimeLimitMinutes(nullableInt(patch.get("timeLimitMinutes")));
    }
    if (patch.containsKey("maxAttempts")) {
      row.setMaxAttempts(nullableInt(patch.get("maxAttempts")));
    }
    if (patch.containsKey("cooldownMinutes")) {
      row.setCooldownMinutes(intVal(patch.get("cooldownMinutes"), row.getCooldownMinutes()));
    }
    if (patch.containsKey("shuffleOptions")) {
      row.setShuffleOptions(Boolean.TRUE.equals(patch.get("shuffleOptions")));
    }
    if (patch.containsKey("showAnswersAfterSubmit")) {
      row.setShowAnswersAfterSubmit(String.valueOf(patch.get("showAnswersAfterSubmit")));
    }
    if (patch.containsKey("requireModuleCompletion")) {
      row.setRequireModuleCompletion(Boolean.TRUE.equals(patch.get("requireModuleCompletion")));
    }
    if (patch.containsKey("source")) {
      Object value = patch.get("source");
      row.setSource(value == null ? null : String.valueOf(value).toUpperCase());
    }
    if (patch.containsKey("requireAllModuleQuizzesPassed")) {
      row.setRequireAllModuleQuizzesPassed(
          Boolean.TRUE.equals(patch.get("requireAllModuleQuizzesPassed")));
    }
    if (patch.containsKey("advanceToNextOnPass")) {
      row.setAdvanceToNextOnPass(Boolean.TRUE.equals(patch.get("advanceToNextOnPass")));
    }
    validateCounts(row);
  }

  private static void validateCounts(QuizSettings row) {
    if (row.getEasyCount() + row.getMediumCount() + row.getHardCount() != row.getQuestionCount()) {
      throw new ApiException(
          400,
          "Easy, medium, and hard counts must add up to the question count",
          "VALIDATION");
    }
    if (row.getPassPercent() < 0 || row.getPassPercent() > 100) {
      throw new ApiException(400, "Pass percent must be between 0 and 100", "VALIDATION");
    }
    if (row.getSource() != null
        && !row.getSource().equals("OWN_QUESTIONS")
        && !row.getSource().equals("ALL_MODULE_QUESTIONS")
        && !row.getSource().equals("BOTH")) {
      throw new ApiException(400, "Invalid question source", "VALIDATION");
    }
  }

  private static int intVal(Object value, int fallback) {
    if (value == null) {
      return fallback;
    }
    if (value instanceof Number number) {
      return number.intValue();
    }
    return Integer.parseInt(String.valueOf(value));
  }

  private static Integer nullableInt(Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof String text && text.isBlank()) {
      return null;
    }
    if (value instanceof Number number) {
      return number.intValue();
    }
    return Integer.parseInt(String.valueOf(value));
  }

  static Map<String, Object> toMap(QuizSettings row, String scope, Long scopeId) {
    Map<String, Object> map = new LinkedHashMap<>();
    if (row.getId() != null) {
      map.put("id", row.getId());
    }
    map.put("scope", scope);
    if (scopeId != null) {
      map.put("scopeId", scopeId);
    }
    map.put("questionCount", row.getQuestionCount());
    map.put("easyCount", row.getEasyCount());
    map.put("mediumCount", row.getMediumCount());
    map.put("hardCount", row.getHardCount());
    map.put("passPercent", row.getPassPercent());
    map.put("timeLimitMinutes", row.getTimeLimitMinutes());
    map.put("maxAttempts", row.getMaxAttempts());
    map.put("cooldownMinutes", row.getCooldownMinutes());
    map.put("shuffleOptions", row.isShuffleOptions());
    map.put("showAnswersAfterSubmit", row.getShowAnswersAfterSubmit());
    map.put("requireModuleCompletion", row.isRequireModuleCompletion());
    map.put("source", row.getSource());
    map.put("requireAllModuleQuizzesPassed", row.isRequireAllModuleQuizzesPassed());
    map.put("advanceToNextOnPass", row.isAdvanceToNextOnPass());
    return map;
  }

  private void requireCourse(Long courseId) {
    courses
        .findById(courseId)
        .filter(course -> course.getDeletedAt() == null)
        .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
  }

  private Quiz requireQuizInCourse(Long courseId, Long quizId) {
    Quiz quiz =
        quizzes
            .findById(quizId)
            .orElseThrow(() -> new ApiException(404, "That quiz does not exist", null));
    if (!quiz.getCourseId().equals(courseId)) {
      throw new ApiException(404, "That quiz does not exist", null);
    }
    return quiz;
  }
}