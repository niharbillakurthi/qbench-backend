package com.qbitforce.learning.quiz;

import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.security.AuthUser;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class QuizService {

  public static final String KIND_MODULE = "MODULE";
  public static final String KIND_FINAL = "FINAL";

  private final QuizRepository quizzes;
  private final QuestionRepository questions;
  private final CourseRepository courses;
  private final CourseNodeRepository nodes;
  private final QuizSettingsService settings;

  public QuizService(
      QuizRepository quizzes,
      QuestionRepository questions,
      CourseRepository courses,
      CourseNodeRepository nodes,
      QuizSettingsService settings) {
    this.quizzes = quizzes;
    this.questions = questions;
    this.courses = courses;
    this.nodes = nodes;
    this.settings = settings;
  }

  @Transactional
  public void ensureCourseQuizzes(Long courseId) {
    requireCourse(courseId);
    nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId).stream()
        .filter(n -> n.getParent() == null)
        .forEach(module -> ensureModuleQuiz(courseId, module.getId()));
    quizzes
        .findByCourseIdAndKind(courseId, KIND_FINAL)
        .orElseGet(
            () -> {
              Quiz quiz = newQuiz(courseId, null, KIND_FINAL, "Final quiz", null);
              return quizzes.save(quiz);
            });
  }

  @Transactional
  public Quiz ensureModuleQuiz(Long courseId, Long topLevelModuleId) {
    requireCourse(courseId);
    CourseNode module = requireTopLevelModule(courseId, topLevelModuleId);
    String title = moduleQuizTitle(module);
    return quizzes
        .findByModuleId(module.getId())
        .map(
            existing -> {
              if (!title.equals(existing.getTitle())) {
                existing.setTitle(title);
                existing.setUpdatedAt(Time.now());
                return quizzes.save(existing);
              }
              return existing;
            })
        .orElseGet(
            () -> quizzes.save(newQuiz(courseId, module.getId(), KIND_MODULE, title, null)));
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> listForCourse(Long courseId) {
    requireCourse(courseId);
    List<CourseNode> roots =
        nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId).stream()
            .filter(n -> n.getParent() == null)
            .sorted(Comparator.comparingInt(CourseNode::getSortOrder))
            .toList();
    Map<Long, Quiz> byModule = new LinkedHashMap<>();
    Quiz finalQuiz = null;
    for (Quiz quiz : quizzes.findByCourseIdOrderByIdAsc(courseId)) {
      if (KIND_FINAL.equals(quiz.getKind())) {
        finalQuiz = quiz;
      } else if (quiz.getModuleId() != null) {
        byModule.put(quiz.getModuleId(), quiz);
      }
    }
    List<Map<String, Object>> body = new ArrayList<>();
    for (CourseNode module : roots) {
      Quiz quiz = byModule.get(module.getId());
      if (quiz != null) {
        body.add(toAdminListMap(quiz, module.getTitle()));
      }
    }
    if (finalQuiz != null) {
      body.add(toAdminListMap(finalQuiz, null));
    }
    return body;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> get(Long quizId) {
    Quiz quiz = requireQuiz(quizId);
    Map<String, Object> body = toAdminMap(quiz);
    body.put("readyStatus", readyStatus(quiz));
    return body;
  }

  @Transactional
  public Map<String, Object> update(
      AuthUser actor, Long quizId, Map<String, Object> patch, String ip) {
    Quiz quiz = requireQuiz(quizId);
    if (patch.containsKey("title")) {
      quiz.setTitle(String.valueOf(patch.get("title")).trim());
    }
    if (patch.containsKey("status")) {
      quiz.setStatus(String.valueOf(patch.get("status")).toUpperCase());
    }
    quiz.setUpdatedBy(actor.id());
    quiz.setUpdatedAt(Time.now());
    quizzes.save(quiz);
    return get(quizId);
  }

  @Transactional
  public Map<String, Object> publish(AuthUser actor, Long quizId, String ip) {
    return update(actor, quizId, Map.of("status", "PUBLISHED"), ip);
  }

  @Transactional
  public Map<String, Object> unpublish(AuthUser actor, Long quizId, String ip) {
    return update(actor, quizId, Map.of("status", "DRAFT"), ip);
  }

  @Transactional
  public Map<String, Object> moduleQuizLink(Long courseId, Long moduleId) {
    CourseNode module = requireTopLevelModule(courseId, moduleId);
    Quiz quiz =
        quizzes
            .findByModuleId(module.getId())
            .orElseGet(() -> ensureModuleQuiz(courseId, moduleId));
    QuizSettings rules = settings.effectiveEntity(quiz.getId());
    long active = questions.countByQuizIdAndStatusAndDeletedAtIsNull(quiz.getId(), "ACTIVE");
    boolean ready = isReady(quiz);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("quizId", quiz.getId());
    body.put("questionCount", rules.getQuestionCount());
    body.put("statusLine", readyStatus(quiz));
    body.put("activeQuestions", active);
    body.put("status", quiz.getStatus());
    body.put("ready", ready);
    body.put("hideReason", hideReason(quiz, ready));
    return body;
  }

  @Transactional(readOnly = true)
  public boolean isReady(Quiz quiz) {
    return readyStatus(quiz).startsWith("Ready:");
  }

  @Transactional
  public void autoPublishIfReady(Long quizId) {
    Quiz quiz = requireQuiz(quizId);
    if ("PUBLISHED".equals(quiz.getStatus())) {
      return;
    }
    if (isReady(quiz)) {
      quiz.setStatus("PUBLISHED");
      quiz.setUpdatedAt(Time.now());
      quizzes.save(quiz);
    }
  }

  @Transactional(readOnly = true)
  public String hideReason(Quiz quiz) {
    return hideReason(quiz, isReady(quiz));
  }

  private String hideReason(Quiz quiz, boolean ready) {
    if (!"PUBLISHED".equals(quiz.getStatus())) {
      return "Quiz is a draft";
    }
    if (!ready) {
      return readyStatus(quiz);
    }
    return null;
  }

  @Transactional(readOnly = true)
  public String readyStatus(Quiz quiz) {
    QuizSettings rules = settings.effectiveEntity(quiz.getId());
    long active = questions.countByQuizIdAndStatusAndDeletedAtIsNull(quiz.getId(), "ACTIVE");
    long easy =
        questions.countByQuizIdAndStatusAndDeletedAtIsNullAndDifficulty(
            quiz.getId(), "ACTIVE", "EASY");
    long medium =
        questions.countByQuizIdAndStatusAndDeletedAtIsNullAndDifficulty(
            quiz.getId(), "ACTIVE", "MEDIUM");
    long hard =
        questions.countByQuizIdAndStatusAndDeletedAtIsNullAndDifficulty(
            quiz.getId(), "ACTIVE", "HARD");
    if (active == 0) {
      return "No questions";
    }
    long needEasy = Math.max(0, rules.getEasyCount() - easy);
    long needMedium = Math.max(0, rules.getMediumCount() - medium);
    long needHard = Math.max(0, rules.getHardCount() - hard);
    long needTotal = Math.max(0, rules.getQuestionCount() - active);
    if (needEasy == 0 && needMedium == 0 && needHard == 0 && needTotal == 0) {
      return "Ready: students can take this quiz";
    }
    if (needHard > 0) {
      return "Add " + needHard + " more Hard question" + (needHard == 1 ? "" : "s") + " to make this quiz ready";
    }
    if (needMedium > 0) {
      return "Add "
          + needMedium
          + " more Medium question"
          + (needMedium == 1 ? "" : "s")
          + " to make this quiz ready";
    }
    if (needEasy > 0) {
      return "Add " + needEasy + " more Easy question" + (needEasy == 1 ? "" : "s") + " to make this quiz ready";
    }
    return "Add " + needTotal + " more question" + (needTotal == 1 ? "" : "s") + " to make this quiz ready";
  }

  @Transactional(readOnly = true)
  public Quiz requireQuiz(Long quizId) {
    return quizzes
        .findById(quizId)
        .orElseThrow(() -> new ApiException(404, "That quiz does not exist", null));
  }

  @Transactional(readOnly = true)
  public Quiz requireQuizInCourse(Long courseId, Long quizId) {
    Quiz quiz = requireQuiz(quizId);
    if (!quiz.getCourseId().equals(courseId)) {
      throw new ApiException(404, "That quiz does not exist", null);
    }
    return quiz;
  }

  static String moduleQuizTitle(CourseNode module) {
    String label =
        module.getCustomNumber() != null && !module.getCustomNumber().isBlank()
            ? module.getCustomNumber().trim()
            : String.valueOf(module.getSortOrder());
    return "Module " + label + " quiz";
  }

  private Map<String, Object> toAdminListMap(Quiz quiz, String moduleTitle) {
    Map<String, Object> map = toAdminMap(quiz);
    if (moduleTitle != null) {
      map.put("moduleTitle", moduleTitle);
    }
    QuizSettings rules = settings.effectiveEntity(quiz.getId());
    long active = questions.countByQuizIdAndStatusAndDeletedAtIsNull(quiz.getId(), "ACTIVE");
    map.put("questionCount", rules.getQuestionCount());
    map.put("activeQuestions", active);
    map.put("statusLine", readyStatus(quiz));
    return map;
  }

  private static Map<String, Object> toAdminMap(Quiz quiz) {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("id", quiz.getId());
    map.put("courseId", quiz.getCourseId());
    map.put("moduleId", quiz.getModuleId());
    map.put("kind", quiz.getKind());
    map.put("title", quiz.getTitle());
    map.put("status", quiz.getStatus());
    map.put("version", quiz.getVersion());
    return map;
  }

  private Quiz newQuiz(
      Long courseId, Long moduleId, String kind, String title, Long actorId) {
    Quiz quiz = new Quiz();
    quiz.setCourseId(courseId);
    quiz.setModuleId(moduleId);
    quiz.setKind(kind);
    quiz.setTitle(title);
    quiz.setStatus("DRAFT");
    quiz.setVersion(0);
    quiz.setCreatedBy(actorId);
    quiz.setUpdatedBy(actorId);
    var now = Time.now();
    quiz.setCreatedAt(now);
    quiz.setUpdatedAt(now);
    return quiz;
  }

  private void requireCourse(Long courseId) {
    courses
        .findById(courseId)
        .filter(course -> course.getDeletedAt() == null)
        .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
  }

  private CourseNode requireTopLevelModule(Long courseId, Long moduleId) {
    CourseNode module =
        nodes
            .findByIdAndDeletedAtIsNull(moduleId)
            .orElseThrow(() -> new ApiException(404, "That module does not exist", null));
    if (!module.getCourse().getId().equals(courseId) || module.getParent() != null) {
      throw new ApiException(404, "That module does not exist", null);
    }
    return module;
  }
}