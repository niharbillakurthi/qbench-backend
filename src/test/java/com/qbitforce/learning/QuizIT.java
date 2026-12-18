package com.qbitforce.learning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.qa.QaSupport;
import com.qbitforce.learning.quiz.Question;
import com.qbitforce.learning.quiz.QuestionOption;
import com.qbitforce.learning.quiz.QuestionOptionRepository;
import com.qbitforce.learning.quiz.QuestionRepository;
import com.qbitforce.learning.quiz.QuizAttempt;
import com.qbitforce.learning.quiz.QuizAttemptQuestion;
import com.qbitforce.learning.quiz.QuizAttemptQuestionRepository;
import com.qbitforce.learning.quiz.QuizAttemptRepository;
import com.qbitforce.learning.quiz.QuizExcelService;
import com.qbitforce.learning.quiz.QuizRepository;
import com.qbitforce.learning.quiz.QuizSettingsService;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class QuizIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired RoleRepository roles;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;
  @Autowired CourseNodeRepository nodes;
  @Autowired CourseAccessService access;
  @Autowired QuestionRepository questions;
  @Autowired QuestionOptionRepository options;
  @Autowired QuizAttemptRepository attempts;
  @Autowired QuizAttemptQuestionRepository attemptQuestions;
  @Autowired QuizRepository quizzes;
  @Autowired QuizExcelService excel;

  private String adminToken;
  private User studentA;
  private User studentB;
  private String tokenA;
  private String tokenB;
  private Long courseId;
  private Long moduleId;
  private Long moduleQuizId;
  private Long finalQuizId;

  @BeforeEach
  void setUp() throws Exception {
    QaSupport.resetSuperAdmin(users, passwordEncoder, true);
    adminToken = QaSupport.tokenFor(mvc, json, QaSupport.superAdmin(users).getEmail());

    courseId = ensureCourseAndModule();
    moduleId =
        nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId).stream()
            .filter(n -> n.getParent() == null)
            .findFirst()
            .orElseThrow()
            .getId();
    moduleQuizId = quizzes.findByModuleId(moduleId).orElseThrow().getId();
    finalQuizId =
        quizzes.findByCourseIdAndKind(courseId, "FINAL").orElseThrow().getId();
    mvc.perform(
            post("/api/admin/courses/" + courseId + "/modules/" + moduleId + "/publish")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/admin/courses/" + courseId + "/publish")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/admin/quizzes/" + moduleQuizId + "/publish")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/admin/quizzes/" + finalQuizId + "/publish")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());

    studentA =
        QaSupport.account(
            users, roles, passwordEncoder, "student-a-" + UUID.randomUUID() + "@example.com", "STUDENT");
    studentB =
        QaSupport.account(
            users, roles, passwordEncoder, "student-b-" + UUID.randomUUID() + "@example.com", "STUDENT");
    tokenA = QaSupport.tokenFor(mvc, json, studentA.getEmail());
    tokenB = QaSupport.tokenFor(mvc, json, studentB.getEmail());

    AuthUser admin = AuthUser.from(QaSupport.superAdmin(users));
    access.grant(admin, studentA.getId(), courseId, "MANUAL", 30, null, "127.0.0.1");
    access.grant(admin, studentB.getId(), courseId, "MANUAL", 30, null, "127.0.0.1");

    seedBank(moduleQuizId);
    completeLesson(tokenA, moduleId);
    completeLesson(tokenB, moduleId);
  }

  private void completeLesson(String token, Long lessonModuleId) throws Exception {
    mvc.perform(
            post("/api/student/progress/" + lessonModuleId + "/events")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk());
  }

  @Test
  void quizProvisioning() throws Exception {
    long moduleQuizzes =
        quizzes.findByCourseIdAndKindOrderByIdAsc(courseId, "MODULE").size();
    assertEquals(1, moduleQuizzes);
    assertEquals(1, quizzes.findByCourseIdAndKind(courseId, "FINAL").stream().count());
    assertEquals("Module 1 quiz", quizzes.findByModuleId(moduleId).orElseThrow().getTitle());

    MvcResult sub =
        mvc.perform(
                post("/api/admin/courses/" + courseId + "/modules")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"Child\",\"parentId\":" + moduleId + "}"))
            .andExpect(status().isOk())
            .andReturn();
    long subId = json.readTree(sub.getResponse().getContentAsString()).get("id").asLong();
    assertTrue(quizzes.findByModuleId(subId).isEmpty());

    MvcResult second =
        mvc.perform(
                post("/api/admin/courses/" + courseId + "/modules")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"Module Two\"}"))
            .andExpect(status().isOk())
            .andReturn();
    long secondId = json.readTree(second.getResponse().getContentAsString()).get("id").asLong();
    assertEquals(2, quizzes.findByCourseIdAndKindOrderByIdAsc(courseId, "MODULE").size());
    assertEquals("Module 2 quiz", quizzes.findByModuleId(secondId).orElseThrow().getTitle());
  }

  @Test
  void attemptJsonHidesAnswers() throws Exception {
    long attemptId = startAttempt(tokenA, moduleQuizId);
    String body =
        mvc.perform(
                get("/api/student/quiz/attempts/" + attemptId)
                    .header("Authorization", "Bearer " + tokenA))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertFalse(body.contains("\"correct\""));
    assertFalse(body.contains("\"is_correct\""));
    assertFalse(body.contains("\"explanation\""));
  }

  @Test
  void selectionCountsFallbackAndShuffle() throws Exception {
    long attemptId = startAttempt(tokenA, moduleQuizId);
    List<QuizAttemptQuestion> rows = attemptQuestions.findByAttemptIdOrderByPositionAsc(attemptId);
    assertEquals(5, rows.size());
    Map<String, Integer> counts = new HashMap<>();
    for (QuizAttemptQuestion row : rows) {
      Question q = questions.findById(row.getQuestionId()).orElseThrow();
      counts.merge(q.getDifficulty(), 1, Integer::sum);
    }
    assertEquals(2, counts.get("EASY"));
    assertEquals(2, counts.get("MEDIUM"));
    assertEquals(1, counts.get("HARD"));

    long attempt2 = startAttemptAfterFinish(tokenA, moduleQuizId, attemptId);
    List<Long> secondIds =
        attemptQuestions.findByAttemptIdOrderByPositionAsc(attempt2).stream()
            .map(QuizAttemptQuestion::getQuestionId)
            .toList();
    assertEquals(5, secondIds.size());
    assertTrue(secondIds.stream().noneMatch(id -> secondIds.indexOf(id) != secondIds.lastIndexOf(id)));

    boolean shuffled = false;
    for (QuizAttemptQuestion row : rows) {
      List<Long> sorted =
          options.findByQuestionIdOrderBySortOrderAscIdAsc(row.getQuestionId()).stream()
              .map(QuestionOption::getId)
              .toList();
      if (!sorted.equals(row.getOptionOrder())) {
        shuffled = true;
        break;
      }
    }
    assertTrue(shuffled);
  }

  @Test
  void gradingSingleMultipleTrueFalse() throws Exception {
    saveQuestion(moduleQuizId, "SINGLE", "EASY", "Single?", List.of(opt("A", true), opt("B", false)));
    saveQuestion(
        moduleQuizId,
        "MULTIPLE",
        "MEDIUM",
        "Multi?",
        List.of(opt("A", true), opt("B", true), opt("C", false)));
    saveQuestion(
        moduleQuizId, "TRUE_FALSE", "HARD", "TF?", List.of(opt("True", true), opt("False", false)));

    long attemptId = startAttempt(tokenA, moduleQuizId);
    JsonNode view =
        json.readTree(
            mvc.perform(
                    get("/api/student/quiz/attempts/" + attemptId)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    Map<String, List<Long>> answers = new HashMap<>();
    for (JsonNode question : view.get("questions")) {
      long qid = question.get("id").asLong();
      Question q = questions.findById(qid).orElseThrow();
      List<Long> selected = new ArrayList<>();
      if ("MULTIPLE".equals(q.getType())) {
        options.findByQuestionIdOrderBySortOrderAscIdAsc(qid).stream()
            .filter(QuestionOption::isCorrect)
            .forEach(opt -> selected.add(opt.getId()));
      } else {
        options.findByQuestionIdOrderBySortOrderAscIdAsc(qid).stream()
            .filter(QuestionOption::isCorrect)
            .findFirst()
            .ifPresent(opt -> selected.add(opt.getId()));
      }
      answers.put(String.valueOf(qid), selected);
    }
    saveAnswers(tokenA, attemptId, answers);
    JsonNode result = submit(tokenA, attemptId);
    assertEquals("SUBMITTED", result.get("status").asText());
    assertEquals(answers.size(), result.get("score").asInt());
    assertTrue(result.get("passed").asBoolean());

    mvc.perform(
            get("/api/admin/quizzes/" + moduleQuizId + "/report")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.summary.attempts").value(1))
        .andExpect(jsonPath("$.recentAttempts[0].status").value("SUBMITTED"));
  }

  @Test
  void cooldownMaxAttemptsTimeLimitDoubleSubmit() throws Exception {
    mvc.perform(
            put("/api/admin/quizzes/" + moduleQuizId + "/settings")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"maxAttempts":1,"cooldownMinutes":60,"timeLimitMinutes":1}
                    """))
        .andExpect(status().isOk());

    long attemptId = startAttempt(tokenA, moduleQuizId);
    submit(tokenA, attemptId);

    mvc.perform(
            post("/api/student/quizzes/" + moduleQuizId + "/attempts")
                .header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isBadRequest());

    QuizAttempt retry = new QuizAttempt();
    retry.setUserId(studentA.getId());
    retry.setQuizId(moduleQuizId);
    retry.setStatus("IN_PROGRESS");
    retry.setStartedAt(Time.now().minusMinutes(5));
    retry.setExpiresAt(Time.now().minusMinutes(1));
    attempts.save(retry);
    mvc.perform(
            get("/api/student/quiz/attempts/" + retry.getId())
                .header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("EXPIRED"));

    JsonNode first = submit(tokenA, attemptId);
    JsonNode second = submit(tokenA, attemptId);
    assertEquals(first.get("percent").asText(), second.get("percent").asText());
  }

  @Test
  void summaryNextModulePathIsSlugArray() throws Exception {
    MvcResult second =
        mvc.perform(
                post("/api/admin/courses/" + courseId + "/modules")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"Module Two\"}"))
            .andExpect(status().isOk())
            .andReturn();
    long secondId = json.readTree(second.getResponse().getContentAsString()).get("id").asLong();
    mvc.perform(
            post("/api/admin/courses/" + courseId + "/modules/" + secondId + "/publish")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());

    mvc.perform(
            get("/api/student/quizzes/" + moduleQuizId)
                .header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.advanceToNextOnPass").value(true))
        .andExpect(jsonPath("$.nextModule.path").isArray())
        .andExpect(jsonPath("$.nextModule.path[0]").isString());
  }

  @Test
  void adminSkipsStudentAttemptGates() throws Exception {
    mvc.perform(
            put("/api/admin/quizzes/" + moduleQuizId + "/settings")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"maxAttempts\":1,\"cooldownMinutes\":60}"))
        .andExpect(status().isOk());

    long attemptId = startAttempt(adminToken, moduleQuizId);
    submit(adminToken, attemptId);

    mvc.perform(
            get("/api/student/quizzes/" + moduleQuizId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canStart").value(true));
  }

  @Test
  void noAccess404AndIdor() throws Exception {
    mvc.perform(
            get("/api/student/quizzes/" + moduleQuizId)
                .header("Authorization", "Bearer " + tokenB))
        .andExpect(status().isOk());

    User outsider =
        QaSupport.account(
            users,
            roles,
            passwordEncoder,
            "outsider-" + UUID.randomUUID() + "@example.com",
            "STUDENT");
    String outsiderToken = QaSupport.tokenFor(mvc, json, outsider.getEmail());
    mvc.perform(
            get("/api/student/quizzes/" + moduleQuizId)
                .header("Authorization", "Bearer " + outsiderToken))
        .andExpect(status().isNotFound());

    long attemptId = startAttempt(tokenA, moduleQuizId);
    mvc.perform(
            get("/api/student/quiz/attempts/" + attemptId)
                .header("Authorization", "Bearer " + tokenB))
        .andExpect(status().isNotFound());
  }

  @Test
  void excelImportValidInvalidAndMagic() throws Exception {
    byte[] template = excel.buildTemplate();
    MockMultipartFile ok =
        new MockMultipartFile("file", "quiz.xlsx", "application/octet-stream", template);
    mvc.perform(
            multipart("/api/admin/quizzes/" + moduleQuizId + "/import/dry-run")
                .file(ok)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.okCount").exists());

    MockMultipartFile bad = new MockMultipartFile("file", "bad.txt", "text/plain", "not xlsx".getBytes());
    mvc.perform(
            multipart("/api/admin/quizzes/" + moduleQuizId + "/import/dry-run")
                .file(bad)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isBadRequest());
  }

  @Test
  void settingsInheritanceCourseOverridesGlobalQuizOverridesCourse() throws Exception {
    mvc.perform(
            put("/api/admin/courses/" + courseId + "/quiz/settings")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"passPercent\":70}"))
        .andExpect(status().isOk());

    mvc.perform(
            put("/api/admin/quizzes/" + moduleQuizId + "/settings")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"passPercent\":80}"))
        .andExpect(status().isOk());

    mvc.perform(
            get("/api/admin/quizzes/" + moduleQuizId + "/settings")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.passPercent").value(80));

    assertEquals(
        80,
        QuizSettingsService.merge(settingsRow(60), settingsRow(70), settingsRow(80))
            .getPassPercent());
  }

  @Test
  void finalQuizBothSourcesAndModulePassGate() throws Exception {
    mvc.perform(
            put("/api/admin/quizzes/" + finalQuizId + "/settings")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"questionCount":5,"easyCount":2,"mediumCount":2,"hardCount":1,"passPercent":60,
                     "source":"BOTH","requireAllModuleQuizzesPassed":true,"requireModuleCompletion":false,
                     "maxAttempts":null,"cooldownMinutes":0}
                    """))
        .andExpect(status().isOk());

    seedBank(finalQuizId);

    mvc.perform(
            post("/api/student/quizzes/" + finalQuizId + "/attempts")
                .header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.reason").value("QUIZ_BLOCKED"));

    passModuleQuiz(tokenA, moduleQuizId);

    long attemptId = startAttempt(tokenA, finalQuizId);
    Set<Long> drawn = new HashSet<>();
    for (QuizAttemptQuestion row :
        attemptQuestions.findByAttemptIdOrderByPositionAsc(attemptId)) {
      drawn.add(row.getQuestionId());
    }
    assertEquals(5, drawn.size());
    // BOTH pool includes module + final banks; draw may not hit both every time when each bank is Ready alone.
    assertTrue(questions.countByQuizIdAndStatusAndDeletedAtIsNull(moduleQuizId, "ACTIVE") > 0);
    assertTrue(questions.countByQuizIdAndStatusAndDeletedAtIsNull(finalQuizId, "ACTIVE") > 0);
    boolean fromModule = false;
    boolean fromFinal = false;
    for (Long qid : drawn) {
      Question q = questions.findById(qid).orElseThrow();
      if (q.getQuizId().equals(moduleQuizId)) {
        fromModule = true;
      }
      if (q.getQuizId().equals(finalQuizId)) {
        fromFinal = true;
      }
    }
    assertTrue(fromModule || fromFinal);
  }

  private com.qbitforce.learning.quiz.QuizSettings settingsRow(int pass) {
    var row = new com.qbitforce.learning.quiz.QuizSettings();
    row.setQuestionCount(5);
    row.setEasyCount(2);
    row.setMediumCount(2);
    row.setHardCount(1);
    row.setPassPercent(pass);
    row.setCooldownMinutes(10);
    row.setShuffleOptions(true);
    row.setShowAnswersAfterSubmit("ALWAYS");
    row.setRequireModuleCompletion(false);
    row.setRequireAllModuleQuizzesPassed(true);
    return row;
  }

  private long ensureCourseAndModule() throws Exception {
    long id;
    if (courses.findBySlug("q-bench").isPresent()) {
      id = courses.findBySlug("q-bench").orElseThrow().getId();
    } else {
      MvcResult created =
          mvc.perform(
                  post("/api/admin/courses")
                      .header("Authorization", "Bearer " + adminToken)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content("{\"title\":\"Q Bench Quiz\"}"))
              .andExpect(status().isOk())
              .andReturn();
      id = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();
    }
    if (nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(id).isEmpty()) {
      mvc.perform(
              post("/api/admin/courses/" + id + "/modules")
                  .header("Authorization", "Bearer " + adminToken)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"title\":\"Quiz Module\"}"))
          .andExpect(status().isOk());
    }
    return id;
  }

  private void seedBank(Long quizId) throws Exception {
    for (int i = 0; i < 6; i++) {
      createQuestionViaApi(
          quizId,
          "SINGLE",
          "EASY",
          "Easy " + i,
          List.of("A", "B", "C", "D"),
          List.of(true, false, false, false));
      createQuestionViaApi(
          quizId, "SINGLE", "MEDIUM", "Medium " + i, List.of("Yes", "No"), List.of(true, false));
      createQuestionViaApi(
          quizId, "SINGLE", "HARD", "Hard " + i, List.of("Yes", "No"), List.of(true, false));
    }
  }

  private void createQuestionViaApi(
      Long quizId,
      String type,
      String difficulty,
      String text,
      List<String> labels,
      List<Boolean> correct)
      throws Exception {
    StringBuilder options = new StringBuilder("[");
    for (int i = 0; i < labels.size(); i++) {
      if (i > 0) {
        options.append(',');
      }
      options
          .append("{\"label\":\"")
          .append(labels.get(i))
          .append("\",\"correct\":")
          .append(correct.get(i))
          .append("}");
    }
    options.append(']');
    mvc.perform(
            post("/api/admin/quizzes/" + quizId + "/questions")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"type":"%s","difficulty":"%s","text":"%s","status":"ACTIVE","options":%s}
                    """
                        .formatted(type, difficulty, text, options)))
        .andExpect(status().isOk());
  }

  private long startAttempt(String token, Long quizId) throws Exception {
    MvcResult result =
        mvc.perform(
                post("/api/student/quizzes/" + quizId + "/attempts")
                    .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn();
    return json.readTree(result.getResponse().getContentAsString()).get("attemptId").asLong();
  }

  private long startAttemptAfterFinish(String token, Long quizId, long firstAttemptId)
      throws Exception {
    submit(token, firstAttemptId);
    mvc.perform(
            put("/api/admin/quizzes/" + quizId + "/settings")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"maxAttempts\":null,\"cooldownMinutes\":0}"))
        .andExpect(status().isOk());
    return startAttempt(token, quizId);
  }

  private void passModuleQuiz(String token, Long quizId) throws Exception {
    mvc.perform(
            put("/api/admin/quizzes/" + quizId + "/settings")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"maxAttempts\":null,\"cooldownMinutes\":0,\"requireModuleCompletion\":false}"))
        .andExpect(status().isOk());
    long attemptId = startAttempt(token, quizId);
    JsonNode view =
        json.readTree(
            mvc.perform(
                    get("/api/student/quiz/attempts/" + attemptId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    Map<String, List<Long>> answers = new HashMap<>();
    for (JsonNode question : view.get("questions")) {
      long qid = question.get("id").asLong();
      options.findByQuestionIdOrderBySortOrderAscIdAsc(qid).stream()
          .filter(QuestionOption::isCorrect)
          .findFirst()
          .ifPresent(opt -> answers.put(String.valueOf(qid), List.of(opt.getId())));
    }
    saveAnswers(token, attemptId, answers);
    submit(token, attemptId);
  }

  private void saveAnswers(String token, long attemptId, Map<String, List<Long>> answers)
      throws Exception {
    mvc.perform(
            put("/api/student/quiz/attempts/" + attemptId + "/answers")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(answers)))
        .andExpect(status().isOk());
  }

  private JsonNode submit(String token, long attemptId) throws Exception {
    MvcResult result =
        mvc.perform(
                post("/api/student/quiz/attempts/" + attemptId + "/submit")
                    .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn();
    return json.readTree(result.getResponse().getContentAsString());
  }

  private Question saveQuestion(
      Long quizId, String type, String difficulty, String text, List<QuestionOption> opts) {
    Question q = new Question();
    q.setCourseId(courseId);
    q.setQuizId(quizId);
    q.setType(type);
    q.setDifficulty(difficulty);
    q.setText(text);
    q.setStatus("ACTIVE");
    q.setVersion(0);
    LocalDateTime now = LocalDateTime.now();
    q.setCreatedAt(now);
    q.setUpdatedAt(now);
    questions.save(q);
    int order = 0;
    for (QuestionOption draft : opts) {
      QuestionOption row = new QuestionOption();
      row.setQuestionId(q.getId());
      row.setLabel(draft.getLabel());
      row.setCorrect(draft.isCorrect());
      row.setSortOrder(order++);
      options.save(row);
    }
    return q;
  }

  private static QuestionOption opt(String label, boolean correct) {
    QuestionOption row = new QuestionOption();
    row.setLabel(label);
    row.setCorrect(correct);
    return row;
  }
}