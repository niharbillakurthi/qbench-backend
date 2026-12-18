package com.qbitforce.learning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.feedback.FeedbackReportService;
import com.qbitforce.learning.feedback.FeedbackService;
import com.qbitforce.learning.feedback.LessonFeedback;
import com.qbitforce.learning.feedback.LessonFeedbackRepository;
import com.qbitforce.learning.feedback.ModuleRating;
import com.qbitforce.learning.feedback.ModuleRatingRepository;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.qa.QaSupport;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class FeedbackIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired RoleRepository roles;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;
  @Autowired CourseNodeRepository nodes;
  @Autowired CourseAccessService access;
  @Autowired LessonFeedbackRepository lessonFeedback;
  @Autowired ModuleRatingRepository ratings;

  private String adminToken;
  private User student;
  private String studentToken;
  private Long courseId;
  private Long lessonId;

  @BeforeEach
  void setUp() throws Exception {
    QaSupport.resetSuperAdmin(users, passwordEncoder, true);
    adminToken = QaSupport.tokenFor(mvc, json, QaSupport.superAdmin(users).getEmail());
    student = newStudent("student");
    studentToken = QaSupport.tokenFor(mvc, json, student.getEmail());
    courseId =
        createAndRead("/api/admin/courses", "{\"title\":\"Feedback IT " + UUID.randomUUID() + "\"}");
    lessonId = createLesson("Lesson A");
    mvc.perform(
            post("/api/admin/courses/" + courseId + "/publish")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());
    grant(student);
  }

  @Test
  void oneAnswerPerLessonAndUpdatingReplacesIt() throws Exception {
    putLesson(studentToken, lessonId, false, List.of("VIDEO_UNCLEAR", "TOO_FAST"), "Hard to follow")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.understood").value(false))
        .andExpect(jsonPath("$.reasons[0]").value("TOO_FAST"))
        .andExpect(jsonPath("$.reasons[1]").value("VIDEO_UNCLEAR"));
    putLesson(studentToken, lessonId, true, List.of(), null).andExpect(status().isOk());

    mvc.perform(
            get("/api/student/lessons/" + lessonId + "/feedback")
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.submitted").value(true))
        .andExpect(jsonPath("$.understood").value(true))
        .andExpect(jsonPath("$.reasons").isEmpty())
        .andExpect(jsonPath("$.comment").doesNotExist());
    assertEquals(1, lessonFeedback.findByUserIdAndCourseIdOrderByUpdatedAtDesc(student.getId(), courseId).size());
  }

  @Test
  void studentWithoutAccessGets404() throws Exception {
    String outsider = QaSupport.tokenFor(mvc, json, newStudent("outsider").getEmail());
    putLesson(outsider, lessonId, true, List.of(), null).andExpect(status().isNotFound());
    mvc.perform(
            get("/api/student/lessons/" + lessonId + "/feedback")
                .header("Authorization", "Bearer " + outsider))
        .andExpect(status().isNotFound());
    putRating(outsider, lessonId, 5, null).andExpect(status().isNotFound());
    assertEquals(0, lessonFeedback.count() + ratings.count());
  }

  @Test
  void studentCannotReadOrChangeAnotherStudentsFeedback() throws Exception {
    User other = newStudent("other");
    grant(other);
    String otherToken = QaSupport.tokenFor(mvc, json, other.getEmail());
    putLesson(studentToken, lessonId, false, List.of("TOO_DIFFICULT"), "mine").andExpect(status().isOk());

    mvc.perform(
            get("/api/student/lessons/" + lessonId + "/feedback")
                .header("Authorization", "Bearer " + otherToken))
        .andExpect(jsonPath("$.submitted").value(false));
    putLesson(otherToken, lessonId, true, List.of(), null).andExpect(status().isOk());

    LessonFeedback mine = lessonFeedback.findByUserIdAndModuleId(student.getId(), lessonId).orElseThrow();
    assertEquals(false, mine.isUnderstood());
    assertEquals("mine", mine.getComment());
    assertEquals(
        true, lessonFeedback.findByUserIdAndModuleId(other.getId(), lessonId).orElseThrow().isUnderstood());
  }

  @Test
  void invalidInputIsRejectedOrCleaned() throws Exception {
    putLesson(studentToken, lessonId, false, List.of("BORING"), null).andExpect(status().isBadRequest());
    putLesson(studentToken, lessonId, false, List.of(), "x".repeat(501)).andExpect(status().isBadRequest());
    for (String link : List.of("see http://evil.example", "visit www.evil.example", "mail me at evil.com")) {
      putLesson(studentToken, lessonId, false, List.of(), link).andExpect(status().isBadRequest());
    }
    putLesson(studentToken, lessonId, false, List.of("OTHER"), "<b>Too</b> fast <script>x</script>")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.comment").value("Too fast x"));
    putRating(studentToken, lessonId, 0, null).andExpect(status().isBadRequest());
    putRating(studentToken, lessonId, 6, null).andExpect(status().isBadRequest());
    putRating(studentToken, lessonId, 4, "see http://evil.example").andExpect(status().isBadRequest());
    assertEquals(0, ratings.count());
  }

  @Test
  void adminPreviewCannotSubmit() throws Exception {
    putLesson(adminToken, lessonId, true, List.of(), null).andExpect(status().isForbidden());
    putRating(adminToken, lessonId, 5, null).andExpect(status().isForbidden());
  }

  @Test
  void moduleRatingIsOnePerModuleAndEditable() throws Exception {
    putRating(studentToken, lessonId, 2, "slow").andExpect(status().isOk());
    putRating(studentToken, lessonId, 5, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.stars").value(5))
        .andExpect(jsonPath("$.comment").doesNotExist());
    assertEquals(1, ratings.findByUserIdAndCourseIdOrderByUpdatedAtDesc(student.getId(), courseId).size());
    mvc.perform(
            get("/api/student/modules/" + lessonId + "/rating")
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(jsonPath("$.stars").value(5));
  }

  @Test
  void skippingFeedbackNeverBlocksLessonsOrQuizzes() throws Exception {
    long quizId =
        json.readTree(
                mvc.perform(
                        get("/api/admin/courses/" + courseId + "/modules/" + lessonId + "/quiz-link")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString())
            .get("quizId")
            .asLong();
    seedReadyBank(quizId);
    mvc.perform(
            put("/api/admin/quizzes/" + quizId + "/settings")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"maxAttempts\":null,\"cooldownMinutes\":0}"))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/student/progress/" + lessonId + "/events")
                .header("Authorization", "Bearer " + studentToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.lesson.complete").value(true));
    mvc.perform(
            post("/api/student/quizzes/" + quizId + "/attempts")
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isOk());
    assertEquals(0, lessonFeedback.count());
  }

  @Test
  void reportMathMatchesSeededVotes() throws Exception {
    long lessonB = createLesson("Lesson B");
    List<User> voters = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      voters.add(newStudent("voter" + i));
    }
    // Lesson A: 4 of 5 understood = 80% (amber). Lesson B: only 3 votes = not enough.
    for (int i = 0; i < 5; i++) {
      vote(voters.get(i), lessonId, i != 0, i == 0 ? List.of("TOO_FAST", "VIDEO_UNCLEAR") : List.of(), null);
    }
    for (int i = 0; i < 3; i++) {
      vote(voters.get(i), lessonB, i == 0, List.of(), null);
    }
    rate(voters.get(0), lessonId, 5);
    rate(voters.get(1), lessonId, 4);
    rate(voters.get(2), lessonId, 3);

    mvc.perform(
            get("/api/admin/reports/feedback/courses/" + courseId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.summary.overallUnderstoodPercent").value(62.5))
        .andExpect(jsonPath("$.summary.totalResponses").value(11))
        .andExpect(jsonPath("$.summary.averageModuleRating").value(4.0))
        .andExpect(jsonPath("$.summary.lessonsNeedingAttention").value(1))
        .andExpect(jsonPath("$.lessons[0].moduleId").value(lessonId))
        .andExpect(jsonPath("$.lessons[0].votes").value(5))
        .andExpect(jsonPath("$.lessons[0].percent").value(80.0))
        .andExpect(jsonPath("$.lessons[0].status").value("AMBER"))
        .andExpect(jsonPath("$.lessons[1].moduleId").value(lessonB))
        .andExpect(jsonPath("$.lessons[1].enoughVotes").value(false))
        .andExpect(jsonPath("$.lessons[1].percent").doesNotExist())
        .andExpect(jsonPath("$.modules[?(@.moduleId == " + lessonId + ")].averageStars").value(4.0))
        .andExpect(jsonPath("$.modules[?(@.moduleId == " + lessonId + ")].ratings").value(3));

    mvc.perform(
            get("/api/admin/reports/feedback/courses/" + courseId + "/lessons/" + lessonId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.notUnderstood").value(1))
        .andExpect(jsonPath("$.reasons[0].reason").value("TOO_FAST"))
        .andExpect(jsonPath("$.reasons[0].percent").value(100.0))
        .andExpect(jsonPath("$.weekly[0].votes").value(5));

    mvc.perform(
            get("/api/admin/reports/feedback/courses/" + courseId + "/export")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith("text/csv"))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("\"Not enough votes\"")));
  }

  @Test
  void reportsAreAdminOnlyAndThresholdsAreValidated() throws Exception {
    mvc.perform(
            get("/api/admin/reports/feedback/courses/" + courseId)
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isForbidden());
    mvc.perform(
            get("/api/admin/reports/feedback/courses/" + courseId + "?from=2026-05-02&to=2026-05-01")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isBadRequest());

    Map<String, Object> settings =
        json.readValue(
            mvc.perform(get("/api/admin/settings").header("Authorization", "Bearer " + adminToken))
                .andReturn()
                .getResponse()
                .getContentAsString(),
            new com.fasterxml.jackson.core.type.TypeReference<>() {});
    settings.put("adminMayGrantAccess", true);
    settings.put("inviteLinksEnabled", false);
    settings.put("feedbackRedBelow", "90");
    settings.put("feedbackAmberBelow", "80");
    mvc.perform(
            put("/api/admin/settings")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(settings)))
        .andExpect(status().isBadRequest());
    settings.put("feedbackRedBelow", "60");
    settings.put("feedbackAmberBelow", "90");
    mvc.perform(
            put("/api/admin/settings")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(settings)))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/admin/reports/feedback/courses/" + courseId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(jsonPath("$.thresholds.red").value(60))
        .andExpect(jsonPath("$.thresholds.amber").value(90));
  }

  @Test
  void commentCleaningAndCsvCellsAreSafe() {
    assertEquals("hi there", FeedbackService.cleanComment("  <i>hi</i>\u0007   there "));
    assertEquals(null, FeedbackService.cleanComment("<br>"));
    assertTrue(
        assertThrowsApi(() -> FeedbackService.cleanComment("go to HTTPS://evil.example")) == 400);
    assertEquals("\"'=SUM(A1)\"", FeedbackReportService.cell("=SUM(A1)"));
    assertEquals("\"say \"\"hi\"\"\"", FeedbackReportService.cell("say \"hi\""));
  }

  private static int assertThrowsApi(Runnable action) {
    try {
      action.run();
    } catch (ApiException exception) {
      return exception.status();
    }
    return 0;
  }

  private User newStudent(String prefix) {
    return QaSupport.account(
        users, roles, passwordEncoder, prefix + "-" + UUID.randomUUID() + "@example.com", "STUDENT");
  }

  private void grant(User target) {
    access.grant(
        AuthUser.from(QaSupport.superAdmin(users)),
        target.getId(),
        courseId,
        "MANUAL",
        30,
        null,
        "127.0.0.1");
  }

  private void vote(User voter, long moduleId, boolean understood, List<String> reasons, String comment) {
    LessonFeedback row = new LessonFeedback();
    row.setUserId(voter.getId());
    row.setCourseId(courseId);
    row.setModuleId(moduleId);
    row.setUnderstood(understood);
    row.setReasons(reasons);
    row.setComment(comment);
    row.setCreatedAt(Time.now());
    row.setUpdatedAt(Time.now());
    lessonFeedback.save(row);
  }

  private void rate(User voter, long topModuleId, int stars) {
    ModuleRating row = new ModuleRating();
    row.setUserId(voter.getId());
    row.setCourseId(courseId);
    row.setTopModuleId(topModuleId);
    row.setStars(stars);
    row.setCreatedAt(Time.now());
    row.setUpdatedAt(Time.now());
    ratings.save(row);
  }

  private ResultActions putLesson(
      String token, long moduleId, boolean understood, List<String> reasons, String comment)
      throws Exception {
    Map<String, Object> body = new java.util.HashMap<>();
    body.put("understood", understood);
    body.put("reasons", reasons);
    body.put("comment", comment);
    return mvc.perform(
        put("/api/student/lessons/" + moduleId + "/feedback")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body)));
  }

  private ResultActions putRating(String token, long moduleId, int stars, String comment)
      throws Exception {
    Map<String, Object> body = new java.util.HashMap<>();
    body.put("stars", stars);
    body.put("comment", comment);
    return mvc.perform(
        put("/api/student/modules/" + moduleId + "/rating")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body)));
  }

  private long createLesson(String title) throws Exception {
    long id =
        createAndRead("/api/admin/courses/" + courseId + "/modules", "{\"title\":\"" + title + "\"}");
    mvc.perform(
            post("/api/admin/courses/" + courseId + "/modules/" + id + "/publish")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());
    return id;
  }

  private long createAndRead(String url, String body) throws Exception {
    return json.readTree(
            mvc.perform(
                    post(url)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString())
        .get("id")
        .asLong();
  }

  private void seedReadyBank(long quizId) throws Exception {
    for (int i = 0; i < 6; i++) {
      for (String difficulty : List.of("EASY", "MEDIUM", "HARD")) {
        mvc.perform(
                post("/api/admin/quizzes/" + quizId + "/questions")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"type":"SINGLE","difficulty":"%s","text":"%s %d",
                         "status":"ACTIVE","options":[{"label":"A","correct":true},{"label":"B","correct":false}]}
                        """
                            .formatted(difficulty, difficulty, i)))
            .andExpect(status().isOk());
      }
    }
  }
}
