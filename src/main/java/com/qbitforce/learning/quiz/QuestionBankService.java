package com.qbitforce.learning.quiz;

import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.media.MediaAssetRepository;
import com.qbitforce.learning.security.AuthUser;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class QuestionBankService {

  private final QuestionRepository questions;
  private final QuestionOptionRepository options;
  private final QuizAttemptQuestionRepository attemptQuestions;
  private final QuizSettingsService settings;
  private final QuizService quizzes;
  private final MediaAssetRepository mediaAssets;
  private final AuditService audit;

  public QuestionBankService(
      QuestionRepository questions,
      QuestionOptionRepository options,
      QuizAttemptQuestionRepository attemptQuestions,
      QuizSettingsService settings,
      QuizService quizzes,
      MediaAssetRepository mediaAssets,
      AuditService audit) {
    this.questions = questions;
    this.options = options;
    this.attemptQuestions = attemptQuestions;
    this.settings = settings;
    this.quizzes = quizzes;
    this.mediaAssets = mediaAssets;
    this.audit = audit;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> bank(
      Long courseId, Long quizId, String difficulty, String status, String search) {
    Quiz quiz = quizzes.requireQuizInCourse(courseId, quizId);
    QuizSettings rules = settings.effectiveEntity(quiz.getId());
    Map<String, Long> counts = counts(quiz.getId());
    List<String> warnings = warnings(rules, counts);

    List<Question> rows =
        questions.findBank(
            quiz.getId(),
            blankToNull(difficulty),
            blankToNull(status),
            blankToNull(search));
    List<Long> ids = rows.stream().map(Question::getId).toList();
    Map<Long, long[]> stats = stats(ids);

    List<Map<String, Object>> list = new ArrayList<>();
    for (Question q : rows) {
      list.add(listRow(q, stats.get(q.getId())));
    }

    Map<String, Object> body = new LinkedHashMap<>();
    body.put(
        "summary",
        Map.of(
            "total", counts.get("total"),
            "active", counts.get("active"),
            "easy", counts.get("easy"),
            "medium", counts.get("medium"),
            "hard", counts.get("hard"),
            "warnings", warnings));
    body.put("settings", QuizSettingsService.toMap(rules, "EFFECTIVE", quiz.getId()));
    body.put("questions", list);
    return body;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> get(Long courseId, Long quizId, Long questionId) {
    Question q = requireQuestion(courseId, quizId, questionId);
    return adminRow(q, options.findByQuestionIdOrderBySortOrderAscIdAsc(q.getId()));
  }

  @Transactional
  public Map<String, Object> create(
      AuthUser actor, Long courseId, Long quizId, Map<String, Object> body, String ip) {
    Quiz quiz = quizzes.requireQuizInCourse(courseId, quizId);
    Question q = new Question();
    q.setCourseId(quiz.getCourseId());
    q.setQuizId(quiz.getId());
    applyQuestion(q, body, actor.id(), true);
    List<OptionDraft> drafts = parseOptions(body, q.getType(), true);
    validateOptions(q.getType(), drafts);
    LocalDateTime now = Time.now();
    q.setCreatedAt(now);
    q.setUpdatedAt(now);
    q.setVersion(0);
    questions.save(q);
    saveOptions(q.getId(), drafts);
    quizzes.autoPublishIfReady(quizId);
    audit.record(
        actor.id(),
        actor.email(),
        "CREATE",
        "question",
        String.valueOf(q.getId()),
        null,
        Map.of("quizId", quizId),
        ip);
    return adminRow(q, options.findByQuestionIdOrderBySortOrderAscIdAsc(q.getId()));
  }

  @Transactional
  public Map<String, Object> update(
      AuthUser actor,
      Long courseId,
      Long quizId,
      Long questionId,
      Map<String, Object> body,
      String ip) {
    Question q = requireQuestion(courseId, quizId, questionId);
    applyQuestion(q, body, actor.id(), false);
    List<OptionDraft> drafts = parseOptions(body, q.getType(), false);
    validateOptions(q.getType(), drafts);
    q.setVersion(q.getVersion() + 1);
    q.setUpdatedAt(Time.now());
    questions.save(q);
    options.deleteByQuestionId(q.getId());
    saveOptions(q.getId(), drafts);
    quizzes.autoPublishIfReady(quizId);
    audit.record(
        actor.id(),
        actor.email(),
        "UPDATE",
        "question",
        String.valueOf(q.getId()),
        null,
        Map.of("quizId", quizId),
        ip);
    return adminRow(q, options.findByQuestionIdOrderBySortOrderAscIdAsc(q.getId()));
  }

  @Transactional
  public void delete(AuthUser actor, Long courseId, Long quizId, Long questionId, String ip) {
    Question q = requireQuestion(courseId, quizId, questionId);
    q.setDeletedAt(Time.now());
    q.setUpdatedBy(actor.id());
    q.setUpdatedAt(Time.now());
    questions.save(q);
    audit.record(
        actor.id(),
        actor.email(),
        "DELETE",
        "question",
        String.valueOf(questionId),
        null,
        Map.of("quizId", quizId),
        ip);
  }

  @Transactional
  public Map<String, Object> duplicate(
      AuthUser actor, Long courseId, Long quizId, Long questionId, String ip) {
    Question source = requireQuestion(courseId, quizId, questionId);
    List<QuestionOption> sourceOpts =
        options.findByQuestionIdOrderBySortOrderAscIdAsc(source.getId());
    Question copy = new Question();
    copy.setCourseId(source.getCourseId());
    copy.setQuizId(quizId);
    copy.setType(source.getType());
    copy.setText(source.getText() + " (copy)");
    copy.setImageMediaId(source.getImageMediaId());
    copy.setExplanation(source.getExplanation());
    copy.setDifficulty(source.getDifficulty());
    copy.setTags(source.getTags());
    copy.setStatus("INACTIVE");
    copy.setVersion(0);
    copy.setCreatedBy(actor.id());
    copy.setUpdatedBy(actor.id());
    LocalDateTime now = Time.now();
    copy.setCreatedAt(now);
    copy.setUpdatedAt(now);
    questions.save(copy);
    int order = 0;
    for (QuestionOption opt : sourceOpts) {
      QuestionOption row = new QuestionOption();
      row.setQuestionId(copy.getId());
      row.setLabel(opt.getLabel());
      row.setCorrect(opt.isCorrect());
      row.setSortOrder(order++);
      options.save(row);
    }
    audit.record(
        actor.id(),
        actor.email(),
        "DUPLICATE",
        "question",
        String.valueOf(copy.getId()),
        Map.of("sourceId", questionId),
        null,
        ip);
    return adminRow(copy, options.findByQuestionIdOrderBySortOrderAscIdAsc(copy.getId()));
  }

  @Transactional
  public Map<String, Object> toggleStatus(
      AuthUser actor, Long courseId, Long quizId, Long questionId, String ip) {
    Question q = requireQuestion(courseId, quizId, questionId);
    q.setStatus("ACTIVE".equals(q.getStatus()) ? "INACTIVE" : "ACTIVE");
    q.setUpdatedBy(actor.id());
    q.setUpdatedAt(Time.now());
    questions.save(q);
    quizzes.autoPublishIfReady(quizId);
    audit.record(
        actor.id(),
        actor.email(),
        "STATUS",
        "question",
        String.valueOf(questionId),
        null,
        Map.of("status", q.getStatus()),
        ip);
    return adminRow(q, options.findByQuestionIdOrderBySortOrderAscIdAsc(q.getId()));
  }

  private Map<String, Long> counts(Long quizId) {
    Map<String, Long> map = new LinkedHashMap<>();
    map.put("total", questions.countByQuizIdAndDeletedAtIsNull(quizId));
    map.put("active", questions.countByQuizIdAndStatusAndDeletedAtIsNull(quizId, "ACTIVE"));
    map.put(
        "easy",
        questions.countByQuizIdAndStatusAndDeletedAtIsNullAndDifficulty(quizId, "ACTIVE", "EASY"));
    map.put(
        "medium",
        questions.countByQuizIdAndStatusAndDeletedAtIsNullAndDifficulty(
            quizId, "ACTIVE", "MEDIUM"));
    map.put(
        "hard",
        questions.countByQuizIdAndStatusAndDeletedAtIsNullAndDifficulty(quizId, "ACTIVE", "HARD"));
    return map;
  }

  private static List<String> warnings(QuizSettings rules, Map<String, Long> counts) {
    List<String> warnings = new ArrayList<>();
    long easyNeed = rules.getEasyCount() * 2L;
    long mediumNeed = rules.getMediumCount() * 2L;
    long hardNeed = rules.getHardCount() * 2L;
    if (counts.get("easy") < easyNeed) {
      warnings.add("Recommend at least " + easyNeed + " active easy questions");
    }
    if (counts.get("medium") < mediumNeed) {
      warnings.add("Recommend at least " + mediumNeed + " active medium questions");
    }
    if (counts.get("hard") < hardNeed) {
      warnings.add("Recommend at least " + hardNeed + " active hard questions");
    }
    if (counts.get("easy") < rules.getEasyCount()
        || counts.get("medium") < rules.getMediumCount()
        || counts.get("hard") < rules.getHardCount()) {
      warnings.add("Question bank is smaller than quiz settings require");
    }
    return warnings;
  }

  private Map<Long, long[]> stats(List<Long> questionIds) {
    if (questionIds.isEmpty()) {
      return Map.of();
    }
    Map<Long, long[]> map = new HashMap<>();
    for (Object[] row : attemptQuestions.statsForQuestions(questionIds)) {
      long id = ((Number) row[0]).longValue();
      long answered = ((Number) row[1]).longValue();
      long correct = row[2] == null ? 0 : ((Number) row[2]).longValue();
      map.put(id, new long[] {answered, correct});
    }
    return map;
  }

  private Map<String, Object> listRow(Question q, long[] stat) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", q.getId());
    row.put("type", q.getType());
    row.put("text", q.getText());
    row.put("difficulty", q.getDifficulty());
    row.put("status", q.getStatus());
    row.put("tags", q.getTags() == null ? List.of() : q.getTags());
    long answered = stat == null ? 0 : stat[0];
    long correct = stat == null ? 0 : stat[1];
    row.put("timesAnswered", answered);
    if (answered == 0) {
      row.put("percentCorrect", null);
    } else {
      row.put(
          "percentCorrect",
          BigDecimal.valueOf(correct * 100.0 / answered).setScale(1, RoundingMode.HALF_UP));
    }
    return row;
  }

  private Map<String, Object> adminRow(Question q, List<QuestionOption> opts) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", q.getId());
    row.put("courseId", q.getCourseId());
    row.put("quizId", q.getQuizId());
    row.put("type", q.getType());
    row.put("text", q.getText());
    row.put("imageMediaId", q.getImageMediaId());
    if (q.getImageMediaId() != null) {
      mediaAssets
          .findById(q.getImageMediaId())
          .ifPresent(asset -> row.put("imageUrl", "/api/media/" + asset.getPublicKey()));
    }
    row.put("explanation", q.getExplanation());
    row.put("difficulty", q.getDifficulty());
    row.put("tags", q.getTags() == null ? List.of() : q.getTags());
    row.put("status", q.getStatus());
    row.put("version", q.getVersion());
    row.put(
        "options",
        opts.stream()
            .map(
                opt ->
                    Map.of(
                        "id",
                        opt.getId(),
                        "label",
                        opt.getLabel(),
                        "correct",
                        opt.isCorrect(),
                        "sortOrder",
                        opt.getSortOrder()))
            .toList());
    return row;
  }

  private static void applyQuestion(
      Question q, Map<String, Object> body, Long actorId, boolean create) {
    if (body.containsKey("type")) {
      q.setType(String.valueOf(body.get("type")).toUpperCase(Locale.ROOT));
    } else if (create) {
      throw new ApiException(400, "Question type is required", "VALIDATION");
    }
    if (body.containsKey("text")) {
      q.setText(String.valueOf(body.get("text")).trim());
    }
    if (body.containsKey("explanation")) {
      Object value = body.get("explanation");
      q.setExplanation(value == null ? null : String.valueOf(value));
    }
    if (body.containsKey("difficulty")) {
      q.setDifficulty(String.valueOf(body.get("difficulty")).toUpperCase(Locale.ROOT));
    }
    if (body.containsKey("status")) {
      q.setStatus(String.valueOf(body.get("status")).toUpperCase(Locale.ROOT));
    } else if (create) {
      q.setStatus("ACTIVE");
    }
    if (body.containsKey("imageMediaId")) {
      Object value = body.get("imageMediaId");
      q.setImageMediaId(value == null ? null : ((Number) value).longValue());
    }
    if (body.containsKey("tags")) {
      Object value = body.get("tags");
      if (value == null) {
        q.setTags(null);
      } else if (value instanceof List<?> list) {
        q.setTags(list.stream().map(String::valueOf).collect(Collectors.toList()));
      }
    }
    q.setUpdatedBy(actorId);
    if (create) {
      q.setCreatedBy(actorId);
    }
  }

  private static List<OptionDraft> parseOptions(
      Map<String, Object> body, String type, boolean required) {
    if (!body.containsKey("options")) {
      if (required) {
        throw new ApiException(400, "At least two options are required", "VALIDATION");
      }
      return List.of();
    }
    Object raw = body.get("options");
    if (!(raw instanceof List<?> list) || list.isEmpty()) {
      throw new ApiException(400, "At least two options are required", "VALIDATION");
    }
    List<OptionDraft> drafts = new ArrayList<>();
    int order = 0;
    for (Object item : list) {
      if (!(item instanceof Map<?, ?> map)) {
        throw new ApiException(400, "Each option must be an object", "VALIDATION");
      }
      String label = String.valueOf(map.get("label")).trim();
      boolean correct = Boolean.TRUE.equals(map.get("correct"));
      drafts.add(new OptionDraft(label, correct, order++));
    }
    return drafts;
  }

  static void validateOptions(String type, List<OptionDraft> drafts) {
    if (drafts.size() < 2 || drafts.size() > 6) {
      throw new ApiException(400, "A question needs between 2 and 6 options", "VALIDATION");
    }
    long correctCount = drafts.stream().filter(OptionDraft::correct).count();
    if ("TRUE_FALSE".equals(type)) {
      if (drafts.size() != 2) {
        throw new ApiException(
            400, "True/false questions need exactly two options", "VALIDATION");
      }
      List<String> labels =
          drafts.stream().map(d -> d.label().toLowerCase(Locale.ROOT)).sorted().toList();
      if (!labels.equals(List.of("false", "true"))) {
        throw new ApiException(
            400, "True/false options must be labeled True and False", "VALIDATION");
      }
      if (correctCount != 1) {
        throw new ApiException(400, "Exactly one option must be correct", "VALIDATION");
      }
      return;
    }
    if ("SINGLE".equals(type) && correctCount != 1) {
      throw new ApiException(400, "Exactly one option must be correct", "VALIDATION");
    }
    if ("MULTIPLE".equals(type) && correctCount < 1) {
      throw new ApiException(400, "At least one option must be correct", "VALIDATION");
    }
  }

  private void saveOptions(Long questionId, List<OptionDraft> drafts) {
    for (OptionDraft draft : drafts) {
      QuestionOption row = new QuestionOption();
      row.setQuestionId(questionId);
      row.setLabel(draft.label());
      row.setCorrect(draft.correct());
      row.setSortOrder(draft.sortOrder());
      options.save(row);
    }
  }

  private Question requireQuestion(Long courseId, Long quizId, Long questionId) {
    quizzes.requireQuizInCourse(courseId, quizId);
    Question q =
        questions
            .findByIdAndDeletedAtIsNull(questionId)
            .orElseThrow(() -> new ApiException(404, "That question does not exist", null));
    if (!q.getQuizId().equals(quizId)) {
      throw new ApiException(404, "That question does not exist", null);
    }
    return q;
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  record OptionDraft(String label, boolean correct, int sortOrder) {}
}