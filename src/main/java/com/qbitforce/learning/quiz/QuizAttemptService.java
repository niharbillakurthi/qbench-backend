package com.qbitforce.learning.quiz;

import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.Course;
import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.media.MediaAssetRepository;
import com.qbitforce.learning.progress.ProgressService;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.RateLimiterService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class QuizAttemptService {

  private static final List<String> FALLBACK_HARD_FIRST = List.of("HARD", "MEDIUM", "EASY");
  private static final List<String> FALLBACK_EASY_FIRST = List.of("EASY", "MEDIUM", "HARD");

  private final QuizAttemptRepository attempts;
  private final QuizAttemptQuestionRepository attemptQuestions;
  private final QuestionRepository questions;
  private final QuestionOptionRepository options;
  private final QuizSettingsService settings;
  private final QuizRepository quizzes;
  private final CourseNodeRepository nodes;
  private final CourseRepository courses;
  private final CourseAccessService access;
  private final ModuleCompletionService completions;
  private final MediaAssetRepository mediaAssets;
  private final RateLimiterService rateLimiter;
  private final QuizService quizService;
  private final ProgressService progress;
  private final SecureRandom random = new SecureRandom();

  public QuizAttemptService(
      QuizAttemptRepository attempts,
      QuizAttemptQuestionRepository attemptQuestions,
      QuestionRepository questions,
      QuestionOptionRepository options,
      QuizSettingsService settings,
      QuizRepository quizzes,
      CourseNodeRepository nodes,
      CourseRepository courses,
      CourseAccessService access,
      ModuleCompletionService completions,
      MediaAssetRepository mediaAssets,
      RateLimiterService rateLimiter,
      QuizService quizService,
      ProgressService progress) {
    this.attempts = attempts;
    this.attemptQuestions = attemptQuestions;
    this.questions = questions;
    this.options = options;
    this.settings = settings;
    this.quizzes = quizzes;
    this.nodes = nodes;
    this.courses = courses;
    this.access = access;
    this.completions = completions;
    this.mediaAssets = mediaAssets;
    this.rateLimiter = rateLimiter;
    this.quizService = quizService;
    this.progress = progress;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> courseOutline(AuthUser user, Long courseId) {
    requireCourseAccess(user, courseId);
    quizService.ensureCourseQuizzes(courseId);
    List<Map<String, Object>> body = new ArrayList<>();
    for (Map<String, Object> row : quizService.listForCourse(courseId)) {
      if (!"PUBLISHED".equals(String.valueOf(row.get("status")))) {
        continue;
      }
      Long quizId = ((Number) row.get("id")).longValue();
      if (!quizService.isReady(quizService.requireQuiz(quizId))) {
        continue;
      }
      Map<String, Object> item = new LinkedHashMap<>(row);
      item.putAll(summary(user, quizId));
      body.add(item);
    }
    return body;
  }

  @Transactional
  public Map<String, Object> summary(AuthUser user, Long quizId) {
    Quiz quiz = requireQuizForStudent(user, quizId);
    QuizSettings rules = settings.effectiveEntity(quiz.getId());
    expireOverdueForUser(user.id(), quiz.getId());
    return buildSummary(user, user.id(), quiz, rules);
  }

  @Transactional
  public Map<String, Object> startAttempt(AuthUser user, Long quizId) {
    rateLimiter.checkQuizAttempt(user.id());
    Quiz quiz = requireQuizForStudent(user, quizId);
    QuizSettings rules = settings.effectiveEntity(quiz.getId());
    expireOverdueForUser(user.id(), quiz.getId());

    Map<String, Object> check = buildSummary(user, user.id(), quiz, rules);
    if (!Boolean.TRUE.equals(check.get("canStart"))) {
      throw new ApiException(
          400, String.valueOf(check.get("canStartReason")), "QUIZ_BLOCKED");
    }

    var inProgress = attempts.findByUserIdAndQuizIdAndStatus(user.id(), quiz.getId(), "IN_PROGRESS");
    if (inProgress.isPresent()) {
      QuizAttempt existing = inProgress.get();
      expireIfNeeded(existing);
      if ("IN_PROGRESS".equals(existing.getStatus())) {
        return studentAttempt(user, existing.getId());
      }
    }

    List<Question> picked = selectQuestions(user.id(), quiz, rules);
    if (picked.isEmpty()) {
      throw new ApiException(400, "No quiz questions are available yet", "QUIZ_EMPTY");
    }

    LocalDateTime now = Time.now();
    QuizAttempt attempt = new QuizAttempt();
    attempt.setUserId(user.id());
    attempt.setQuizId(quiz.getId());
    attempt.setStatus("IN_PROGRESS");
    attempt.setStartedAt(now);
    if (rules.getTimeLimitMinutes() != null && rules.getTimeLimitMinutes() > 0) {
      attempt.setExpiresAt(now.plusMinutes(rules.getTimeLimitMinutes()));
    }
    attempts.save(attempt);

    int position = 0;
    for (Question question : picked) {
      List<QuestionOption> opts =
          options.findByQuestionIdOrderBySortOrderAscIdAsc(question.getId());
      List<Long> order =
          opts.stream().map(QuestionOption::getId).collect(Collectors.toCollection(ArrayList::new));
      if (rules.isShuffleOptions()) {
        shuffle(order);
      }
      QuizAttemptQuestion row = new QuizAttemptQuestion();
      row.setAttemptId(attempt.getId());
      row.setQuestionId(question.getId());
      row.setPosition(position++);
      row.setOptionOrder(order);
      attemptQuestions.save(row);
    }

    return studentAttempt(user, attempt.getId());
  }

  @Transactional
  public Map<String, Object> getAttempt(AuthUser user, Long attemptId) {
    QuizAttempt attempt = requireOwnedAttempt(user, attemptId);
    expireIfNeeded(attempt);
    if ("SUBMITTED".equals(attempt.getStatus()) || "EXPIRED".equals(attempt.getStatus())) {
      return resultView(user, attempt, false);
    }
    return studentAttempt(user, attemptId);
  }

  @Transactional
  public Map<String, Object> saveAnswers(
      AuthUser user, Long attemptId, Map<String, List<Long>> answers) {
    QuizAttempt attempt = requireOwnedAttempt(user, attemptId);
    expireIfNeeded(attempt);
    if (!"IN_PROGRESS".equals(attempt.getStatus())) {
      throw new ApiException(400, "This attempt is no longer active", "QUIZ_CLOSED");
    }
    Map<Long, List<Long>> parsed = new LinkedHashMap<>();
    if (answers != null) {
      answers.forEach(
          (key, value) -> parsed.put(Long.parseLong(key), value == null ? List.of() : value));
    }
    List<QuizAttemptQuestion> rows = attemptQuestions.findByAttemptIdOrderByPositionAsc(attemptId);
    for (QuizAttemptQuestion row : rows) {
      if (parsed.containsKey(row.getQuestionId())) {
        row.setSelectedOptionIds(new ArrayList<>(parsed.get(row.getQuestionId())));
        attemptQuestions.save(row);
      }
    }
    return studentAttempt(user, attemptId);
  }

  @Transactional
  public Map<String, Object> submit(AuthUser user, Long attemptId) {
    QuizAttempt attempt = requireOwnedAttempt(user, attemptId);
    if ("SUBMITTED".equals(attempt.getStatus())) {
      return resultView(user, attempt, false);
    }
    expireIfNeeded(attempt);
    if ("EXPIRED".equals(attempt.getStatus())) {
      return resultView(user, attempt, false);
    }
    if (!"IN_PROGRESS".equals(attempt.getStatus())) {
      throw new ApiException(400, "This attempt is no longer active", "QUIZ_CLOSED");
    }
    grade(attempt);
    attempt.setStatus("SUBMITTED");
    attempt.setSubmittedAt(Time.now());
    attempts.save(attempt);
    Quiz quiz = quizService.requireQuiz(attempt.getQuizId());
    if (Boolean.TRUE.equals(attempt.getPassed()) && quiz.getModuleId() != null) {
      completions.markComplete(user.id(), quiz.getModuleId());
    }
    if (Boolean.TRUE.equals(attempt.getPassed())) {
      progress.onQuizPassed(user, quiz);
    }
    return resultView(user, attempt, true);
  }

  private void grade(QuizAttempt attempt) {
    List<QuizAttemptQuestion> rows =
        attemptQuestions.findByAttemptIdOrderByPositionAsc(attempt.getId());
    int score = 0;
    for (QuizAttemptQuestion row : rows) {
      Question question =
          questions
              .findById(row.getQuestionId())
              .orElseThrow(() -> new ApiException(500, "Question missing from attempt", null));
      List<QuestionOption> opts =
          options.findByQuestionIdOrderBySortOrderAscIdAsc(question.getId());
      Set<Long> correctIds =
          opts.stream().filter(QuestionOption::isCorrect).map(QuestionOption::getId).collect(Collectors.toSet());
      Set<Long> selected =
          row.getSelectedOptionIds() == null
              ? Set.of()
              : new LinkedHashSet<>(row.getSelectedOptionIds());
      boolean ok;
      if ("MULTIPLE".equals(question.getType())) {
        ok = selected.equals(correctIds);
      } else {
        ok = selected.size() == 1 && correctIds.contains(selected.iterator().next());
      }
      row.setCorrect(ok);
      attemptQuestions.save(row);
      if (ok) {
        score++;
      }
    }
    int total = rows.size();
    attempt.setScore(score);
    attempt.setTotal(total);
    BigDecimal percent =
        total == 0
            ? BigDecimal.ZERO
            : BigDecimal.valueOf(score * 100.0 / total).setScale(2, RoundingMode.HALF_UP);
    attempt.setPercent(percent);
    QuizSettings rules = settings.effectiveEntity(attempt.getQuizId());
    attempt.setPassed(percent.intValue() >= rules.getPassPercent());
  }

  private Map<String, Object> buildSummary(AuthUser user, Long userId, Quiz quiz, QuizSettings rules) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("quizId", quiz.getId());
    body.put("courseId", quiz.getCourseId());
    body.put("kind", quiz.getKind());
    body.put("title", quiz.getTitle());
    body.put("moduleId", quiz.getModuleId());
    body.put("status", quiz.getStatus());
    body.put("settings", QuizSettingsService.toMap(rules, "EFFECTIVE", quiz.getId()));
    putCourseSlug(body, quiz);
    putNextModule(body, quiz, rules);
    Course course =
        courses
            .findById(quiz.getCourseId())
            .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
    if (quiz.getModuleId() != null) {
      body.put("moduleComplete", progress.moduleLessonsComplete(userId, quiz.getModuleId()));
      body.put("lessonsComplete", progress.moduleLessonsComplete(userId, quiz.getModuleId()));
    }

    List<QuizAttempt> finished = attempts.findFinishedByUserAndQuiz(userId, quiz.getId());
    long used =
        attempts.countByUserIdAndQuizIdAndStatusIn(
            userId, quiz.getId(), List.of("SUBMITTED", "EXPIRED"));
    body.put("attemptsUsed", used);

    BigDecimal best = attempts.bestPercent(userId, quiz.getId());
    body.put("bestPercent", best);

    // Admins preview freely — student attempt gates do not apply.
    if (isStaff(user)) {
      body.put("canStart", true);
      body.put("canStartReason", null);
      body.put("cooldownRemainingSeconds", 0);
      attempts
          .findByUserIdAndQuizIdAndStatus(userId, quiz.getId(), "IN_PROGRESS")
          .ifPresent(
              inProgress -> {
                body.put("inProgressAttemptId", inProgress.getId());
                body.put("canStart", false);
                body.put("canStartReason", "An attempt is already in progress");
              });
      return body;
    }

    String reason = null;
    boolean canStart = true;
    String courseBlock = progress.quizStartBlockReason(userId, quiz, course);
    if (courseBlock != null) {
      canStart = false;
      reason = progress.humanQuizBlockReason(courseBlock);
      body.put("lockReason", courseBlock);
    }
    if (canStart && rules.getMaxAttempts() != null && used >= rules.getMaxAttempts()) {
      canStart = false;
      reason = "Maximum attempts reached";
    }
    LocalDateTime cooldownEnd = null;
    if (!finished.isEmpty()) {
      QuizAttempt last = finished.get(0);
      LocalDateTime anchor = last.getSubmittedAt() != null ? last.getSubmittedAt() : last.getStartedAt();
      cooldownEnd = anchor.plusMinutes(rules.getCooldownMinutes());
      if (canStart && cooldownEnd.isAfter(Time.now())) {
        canStart = false;
        reason = "Cooldown active";
      }
    }
    body.put("canStart", canStart);
    body.put("canStartReason", reason);
    if (cooldownEnd != null && cooldownEnd.isAfter(Time.now())) {
      body.put("cooldownRemainingSeconds", Duration.between(Time.now(), cooldownEnd).toSeconds());
    } else {
      body.put("cooldownRemainingSeconds", 0);
    }
    attempts
        .findByUserIdAndQuizIdAndStatus(userId, quiz.getId(), "IN_PROGRESS")
        .ifPresent(
            inProgress -> {
              body.put("inProgressAttemptId", inProgress.getId());
              body.put("canStart", false);
              body.put("canStartReason", "An attempt is already in progress");
            });
    return body;
  }

  private static boolean isStaff(AuthUser user) {
    return user != null && (user.hasRole("SUPER_ADMIN") || user.hasRole("ADMIN"));
  }

  private List<Question> selectQuestions(Long userId, Quiz quiz, QuizSettings rules) {
    Set<Long> previousIds = previousQuestionIds(userId, quiz.getId());
    Map<String, Integer> need =
        Map.of(
            "EASY", rules.getEasyCount(),
            "MEDIUM", rules.getMediumCount(),
            "HARD", rules.getHardCount());

    List<Long> poolQuizIds = poolQuizIds(quiz, rules);
    List<Question> selected = new ArrayList<>();
    Set<Long> pickedIds = new HashSet<>();

    for (var entry : need.entrySet()) {
      List<Question> pool = activePool(poolQuizIds, entry.getKey());
      List<Question> chosen =
          pickFromPool(pool, entry.getValue(), previousIds, pickedIds, FALLBACK_EASY_FIRST);
      for (Question q : chosen) {
        if (pickedIds.add(q.getId())) {
          selected.add(q);
        }
      }
    }

    int target = rules.getQuestionCount();
    if (selected.size() < target) {
      List<Question> all = new ArrayList<>();
      for (String diff : FALLBACK_HARD_FIRST) {
        all.addAll(activePool(poolQuizIds, diff));
      }
      List<Question> extra =
          pickFromPool(all, target - selected.size(), previousIds, pickedIds, FALLBACK_HARD_FIRST);
      for (Question q : extra) {
        if (pickedIds.add(q.getId())) {
          selected.add(q);
        }
      }
    }

    return selected;
  }

  private List<Question> activePool(List<Long> quizIds, String difficulty) {
    if (quizIds.size() == 1) {
      return questions.findActiveByQuizAndDifficulty(quizIds.get(0), difficulty);
    }
    return questions.findActiveByQuizIdsAndDifficulty(quizIds, difficulty);
  }

  private List<Long> poolQuizIds(Quiz quiz, QuizSettings rules) {
    if (QuizService.KIND_MODULE.equals(quiz.getKind())) {
      return List.of(quiz.getId());
    }
    String source =
        rules.getSource() != null ? rules.getSource() : "OWN_QUESTIONS";
    return switch (source) {
      case "ALL_MODULE_QUESTIONS" -> moduleQuizIds(quiz.getCourseId());
      case "BOTH" -> {
        List<Long> ids = new ArrayList<>();
        ids.add(quiz.getId());
        for (Long id : moduleQuizIds(quiz.getCourseId())) {
          if (!ids.contains(id)) {
            ids.add(id);
          }
        }
        yield ids;
      }
      default -> List.of(quiz.getId());
    };
  }

  private List<Long> moduleQuizIds(Long courseId) {
    return quizzes.findByCourseIdAndKindOrderByIdAsc(courseId, QuizService.KIND_MODULE).stream()
        .map(Quiz::getId)
        .toList();
  }

  private List<Question> pickFromPool(
      List<Question> pool,
      int count,
      Set<Long> previousIds,
      Set<Long> alreadyPicked,
      List<String> preferenceWhenTied) {
    if (count <= 0) {
      return List.of();
    }
    List<Question> work =
        pool.stream()
            .filter(q -> !alreadyPicked.contains(q.getId()))
            .sorted(
                (a, b) -> {
                  boolean aPrev = previousIds.contains(a.getId());
                  boolean bPrev = previousIds.contains(b.getId());
                  if (aPrev != bPrev) {
                    return aPrev ? 1 : -1;
                  }
                  int diff =
                      preferenceWhenTied.indexOf(a.getDifficulty())
                          - preferenceWhenTied.indexOf(b.getDifficulty());
                  if (diff != 0) {
                    return diff;
                  }
                  return Long.compare(a.getId(), b.getId());
                })
            .collect(Collectors.toCollection(ArrayList::new));
    int take = Math.min(count, work.size());
    partialFisherYates(work, take);
    return new ArrayList<>(work.subList(0, take));
  }

  private void partialFisherYates(List<Question> list, int count) {
    for (int i = 0; i < count; i++) {
      int j = i + random.nextInt(list.size() - i);
      Question tmp = list.get(i);
      list.set(i, list.get(j));
      list.set(j, tmp);
    }
  }

  private Set<Long> previousQuestionIds(Long userId, Long quizId) {
    List<QuizAttempt> finished = attempts.findFinishedByUserAndQuiz(userId, quizId);
    if (finished.isEmpty()) {
      return Set.of();
    }
    QuizAttempt last = finished.get(0);
    return attemptQuestions.findByAttemptIdOrderByPositionAsc(last.getId()).stream()
        .map(QuizAttemptQuestion::getQuestionId)
        .collect(Collectors.toSet());
  }

  private Map<String, Object> studentAttempt(AuthUser user, Long attemptId) {
    QuizAttempt attempt = requireOwnedAttempt(user, attemptId);
    if (!"IN_PROGRESS".equals(attempt.getStatus())) {
      return resultView(user, attempt, false);
    }
    QuizSettings rules = settings.effectiveEntity(attempt.getQuizId());
    List<QuizAttemptQuestion> rows = attemptQuestions.findByAttemptIdOrderByPositionAsc(attemptId);
    List<Long> questionIds = rows.stream().map(QuizAttemptQuestion::getQuestionId).toList();
    Map<Long, Question> byId =
        questions.findAllById(questionIds).stream()
            .collect(Collectors.toMap(Question::getId, q -> q));
    Map<Long, List<QuestionOption>> optByQuestion =
        options.findByQuestionIdIn(questionIds).stream()
            .collect(Collectors.groupingBy(QuestionOption::getQuestionId));

    List<Map<String, Object>> questionViews = new ArrayList<>();
    for (QuizAttemptQuestion row : rows) {
      Question q = byId.get(row.getQuestionId());
      if (q == null) {
        continue;
      }
      Map<Long, QuestionOption> optMap =
          optByQuestion.getOrDefault(q.getId(), List.of()).stream()
              .collect(Collectors.toMap(QuestionOption::getId, o -> o));
      List<Map<String, Object>> optionViews = new ArrayList<>();
      for (Long optId : row.getOptionOrder()) {
        QuestionOption opt = optMap.get(optId);
        if (opt != null) {
          optionViews.add(Map.of("id", opt.getId(), "label", opt.getLabel()));
        }
      }
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("id", q.getId());
      item.put("text", q.getText());
      item.put("type", q.getType());
      if (q.getImageMediaId() != null) {
        mediaAssets
            .findById(q.getImageMediaId())
            .ifPresent(asset -> item.put("imageUrl", "/api/media/" + asset.getPublicKey()));
      }
      item.put("options", optionViews);
      if (row.getSelectedOptionIds() != null) {
        item.put("selectedOptionIds", row.getSelectedOptionIds());
      }
      questionViews.add(item);
    }

    Quiz quiz = quizService.requireQuiz(attempt.getQuizId());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("attemptId", attempt.getId());
    body.put("quizId", attempt.getQuizId());
    body.put("moduleId", quiz.getModuleId());
    body.put("status", attempt.getStatus());
    body.put("startedAt", attempt.getStartedAt());
    body.put("expiresAt", attempt.getExpiresAt());
    body.put("timeLimitMinutes", rules.getTimeLimitMinutes());
    body.put("questions", questionViews);
    return body;
  }

  private Map<String, Object> resultView(AuthUser user, QuizAttempt attempt, boolean freshSubmit) {
    if (user != null) {
      requireOwnedAttempt(user, attempt.getId());
    }
    QuizSettings rules = settings.effectiveEntity(attempt.getQuizId());
    boolean showAnswers = shouldShowAnswers(rules, attempt);
    Quiz quiz = quizService.requireQuiz(attempt.getQuizId());

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("attemptId", attempt.getId());
    body.put("quizId", attempt.getQuizId());
    body.put("moduleId", quiz.getModuleId());
    body.put("status", attempt.getStatus());
    body.put("startedAt", attempt.getStartedAt());
    body.put("submittedAt", attempt.getSubmittedAt());
    body.put("score", attempt.getScore());
    body.put("total", attempt.getTotal());
    body.put("percent", attempt.getPercent());
    body.put("passed", attempt.getPassed());
    body.put("showAnswers", showAnswers);
    putCourseSlug(body, quiz);
    putNextModule(body, quiz, rules);

    if (showAnswers) {
      List<QuizAttemptQuestion> rows =
          attemptQuestions.findByAttemptIdOrderByPositionAsc(attempt.getId());
      List<Map<String, Object>> answers = new ArrayList<>();
      for (QuizAttemptQuestion row : rows) {
        Question q =
            questions
                .findById(row.getQuestionId())
                .orElseThrow(() -> new ApiException(500, "Question missing from attempt", null));
        List<QuestionOption> opts =
            options.findByQuestionIdOrderBySortOrderAscIdAsc(q.getId());
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("questionId", q.getId());
        item.put("text", q.getText());
        item.put("correct", row.getCorrect());
        item.put("selectedOptionIds", row.getSelectedOptionIds() == null ? List.of() : row.getSelectedOptionIds());
        item.put(
            "correctOptionIds",
            opts.stream().filter(QuestionOption::isCorrect).map(QuestionOption::getId).toList());
        item.put("explanation", q.getExplanation());
        answers.add(item);
      }
      body.put("answers", answers);
    }
    return body;
  }

  private static boolean shouldShowAnswers(QuizSettings rules, QuizAttempt attempt) {
    return switch (rules.getShowAnswersAfterSubmit()) {
      case "NEVER" -> false;
      case "AFTER_PASS" -> Boolean.TRUE.equals(attempt.getPassed());
      default -> true;
    };
  }

  private void expireOverdueForUser(Long userId, Long quizId) {
    attempts
        .findByUserIdAndQuizIdAndStatus(userId, quizId, "IN_PROGRESS")
        .ifPresent(this::expireIfNeeded);
  }

  private void expireIfNeeded(QuizAttempt attempt) {
    if (!"IN_PROGRESS".equals(attempt.getStatus())) {
      return;
    }
    if (attempt.getExpiresAt() != null && attempt.getExpiresAt().isBefore(Time.now())) {
      grade(attempt);
      attempt.setStatus("EXPIRED");
      attempt.setSubmittedAt(Time.now());
      attempts.save(attempt);
    }
  }

  private QuizAttempt requireOwnedAttempt(AuthUser user, Long attemptId) {
    QuizAttempt attempt =
        attempts
            .findById(attemptId)
            .orElseThrow(() -> new ApiException(404, "That attempt does not exist", null));
    if (!Objects.equals(attempt.getUserId(), user.id())) {
      throw new ApiException(404, "That attempt does not exist", null);
    }
    return attempt;
  }

  private Quiz requireQuizForStudent(AuthUser user, Long quizId) {
    Quiz quiz =
        quizzes
            .findById(quizId)
            .orElseThrow(() -> new ApiException(404, "That quiz does not exist", null));
    if (!"PUBLISHED".equals(quiz.getStatus()) || !quizService.isReady(quiz)) {
      throw new ApiException(404, "That quiz does not exist", null);
    }
    if (quiz.getModuleId() != null) {
      CourseNode module =
          nodes
              .findByIdAndDeletedAtIsNull(quiz.getModuleId())
              .orElseThrow(() -> new ApiException(404, "That quiz does not exist", null));
      Course course = module.getCourse();
      if (!"PUBLISHED".equals(course.getStatus())
          || !"PUBLISHED".equals(module.getStatus())
          || !access.canViewContent(user, course, module)) {
        throw new ApiException(404, "That quiz does not exist", null);
      }
    } else {
      Course course =
          courses
              .findById(quiz.getCourseId())
              .orElseThrow(() -> new ApiException(404, "That quiz does not exist", null));
      if (!"PUBLISHED".equals(course.getStatus())) {
        throw new ApiException(404, "That quiz does not exist", null);
      }
      requireCourseAccess(user, quiz.getCourseId());
    }
    return quiz;
  }

  private void putCourseSlug(Map<String, Object> body, Quiz quiz) {
    courses
        .findById(quiz.getCourseId())
        .filter(course -> course.getDeletedAt() == null)
        .ifPresent(course -> body.put("courseSlug", course.getSlug()));
  }

  private void putNextModule(Map<String, Object> body, Quiz quiz, QuizSettings rules) {
    body.put("advanceToNextOnPass", rules.isAdvanceToNextOnPass());
    Map<String, Object> next = nextModuleAfterQuiz(quiz);
    if (next != null) {
      body.put("nextModule", next);
    }
  }

  /** First published module of the next top-level section after this quiz's module. */
  private Map<String, Object> nextModuleAfterQuiz(Quiz quiz) {
    if (quiz.getModuleId() == null) {
      return null;
    }
    List<CourseNode> all =
        nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(quiz.getCourseId());
    Map<Long, Long> parentById = new LinkedHashMap<>();
    Map<Long, CourseNode> byId = new LinkedHashMap<>();
    for (CourseNode node : all) {
      byId.put(node.getId(), node);
      Long parentId = node.getParent() == null ? null : node.getParent().getId();
      parentById.put(node.getId(), parentId);
    }
    if (!byId.containsKey(quiz.getModuleId())) {
      return null;
    }
    Long quizRootId = rootId(quiz.getModuleId(), parentById);
    List<CourseNode> roots =
        all.stream()
            .filter(node -> parentById.get(node.getId()) == null)
            .sorted(java.util.Comparator.comparingInt(CourseNode::getSortOrder))
            .toList();
    int index = -1;
    for (int i = 0; i < roots.size(); i++) {
      if (roots.get(i).getId().equals(quizRootId)) {
        index = i;
        break;
      }
    }
    if (index < 0) {
      return null;
    }
    CourseNode foundNext = null;
    for (int i = index + 1; i < roots.size(); i++) {
      if ("PUBLISHED".equals(roots.get(i).getStatus())) {
        foundNext = roots.get(i);
        break;
      }
    }
    if (foundNext == null) {
      return null;
    }
    CourseNode nextRoot = foundNext;
    Long nextRootId = nextRoot.getId();
    CourseNode target =
        all.stream()
            .filter(node -> Objects.equals(parentById.get(node.getId()), nextRootId))
            .filter(node -> "PUBLISHED".equals(node.getStatus()))
            .sorted(java.util.Comparator.comparingInt(CourseNode::getSortOrder))
            .findFirst()
            .orElse(nextRoot);
    Map<String, Object> next = new LinkedHashMap<>();
    next.put("id", target.getId());
    next.put("title", target.getTitle());
    next.put("path", pathSlugs(target.getId(), parentById, byId));
    return next;
  }

  private static Long rootId(Long moduleId, Map<Long, Long> parentById) {
    Long current = moduleId;
    while (current != null && parentById.containsKey(current) && parentById.get(current) != null) {
      current = parentById.get(current);
    }
    return current;
  }

  /** Same shape as ContentService module paths: slug array for the frontend router. */
  private static List<String> pathSlugs(
      Long nodeId, Map<Long, Long> parentById, Map<Long, CourseNode> byId) {
    java.util.ArrayDeque<String> parts = new java.util.ArrayDeque<>();
    Long current = nodeId;
    while (current != null) {
      CourseNode node = byId.get(current);
      if (node == null) {
        break;
      }
      parts.addFirst(node.getSlug());
      current = parentById.get(current);
    }
    return List.copyOf(parts);
  }

  private void requireCourseAccess(AuthUser user, Long courseId) {
    Course course =
        courses
            .findById(courseId)
            .filter(c -> c.getDeletedAt() == null)
            .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
  CourseNode sample =
        nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId).stream()
            .filter(n -> n.getParent() == null)
            .findFirst()
            .orElse(null);
    if (sample == null || !access.canViewContent(user, course, sample)) {
      throw new ApiException(404, "That course does not exist", null);
    }
  }

  private void shuffle(List<Long> ids) {
    for (int i = ids.size() - 1; i > 0; i--) {
      int j = random.nextInt(i + 1);
      Long tmp = ids.get(i);
      ids.set(i, ids.get(j));
      ids.set(j, tmp);
    }
  }
}