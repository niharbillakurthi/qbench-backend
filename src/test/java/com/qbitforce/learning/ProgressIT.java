package com.qbitforce.learning;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.progress.WatchedRanges;
import com.qbitforce.learning.qa.QaSupport;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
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
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ProgressIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired RoleRepository roles;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;
  @Autowired CourseNodeRepository nodes;
  @Autowired CourseAccessService access;
  private String adminToken;
  private User student;
  private String studentToken;
  private Long courseId;
  private Long lessonId;

  @BeforeEach
  void setUp() throws Exception {
    QaSupport.resetSuperAdmin(users, passwordEncoder, true);
    adminToken = QaSupport.tokenFor(mvc, json, QaSupport.superAdmin(users).getEmail());
    student =
        QaSupport.account(
            users,
            roles,
            passwordEncoder,
            "progress-" + UUID.randomUUID() + "@example.com",
            "STUDENT");
    studentToken = QaSupport.tokenFor(mvc, json, student.getEmail());
    courseId = ensureCourse();
    lessonId =
        nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId).stream()
            .filter(n -> n.getParent() == null)
            .findFirst()
            .orElseThrow()
            .getId();
    mvc.perform(
            post("/api/admin/courses/" + courseId + "/modules/" + lessonId + "/publish")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/admin/courses/" + courseId + "/publish")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());
    AuthUser admin = AuthUser.from(QaSupport.superAdmin(users));
    access.grant(admin, student.getId(), courseId, "MANUAL", 30, null, "127.0.0.1");
  }

  @Test
  void watchedRangesMergeAndSkipCap() {
    List<List<Integer>> merged = WatchedRanges.merge(List.of(List.of(0, 10)), List.of(List.of(5, 20)));
    assertEquals(20, WatchedRanges.uniqueWatchedSeconds(merged, 60));
    assertEquals(10, WatchedRanges.uniqueWatchedSeconds(List.of(List.of(50, 60)), 60));
    assertEquals(10, WatchedRanges.uniqueWatchedSeconds(List.of(List.of(50, 90)), 60));
  }

  @Test
  void emptyLessonCompletesOnOpen() throws Exception {
    mvc.perform(
            post("/api/student/progress/" + lessonId + "/events")
                .header("Authorization", "Bearer " + studentToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.lesson.complete").value(true));
  }

  @Test
  void readingHeartbeatCappedAtTwenty() throws Exception {
    mvc.perform(
            post("/api/student/progress/" + lessonId + "/events")
                .header("Authorization", "Bearer " + studentToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reading\":{\"activeDelta\":45,\"scrolledToEnd\":true}}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.lesson.readingActiveSeconds").value(20));
  }

  @Test
  void progressRequiresAccess() throws Exception {
    User outsider =
        QaSupport.account(
            users,
            roles,
            passwordEncoder,
            "outsider-" + UUID.randomUUID() + "@example.com",
            "STUDENT");
    String outsiderToken = QaSupport.tokenFor(mvc, json, outsider.getEmail());
    mvc.perform(
            post("/api/student/progress/" + lessonId + "/events")
                .header("Authorization", "Bearer " + outsiderToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void courseProgressEndpointReturnsSnapshot() throws Exception {
    mvc.perform(
            get("/api/student/progress/courses/" + courseId)
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.course.percent").exists());
  }

  @Test
  void videoSkipDoesNotCountWhenElapsedIsZero() throws Exception {
    mvc.perform(
            post("/api/student/progress/" + lessonId + "/events")
                .header("Authorization", "Bearer " + studentToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "video",
                            Map.of("duration", 100, "ranges", List.of(List.of(0, 5)))))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.lesson.videoPercent").value(5.0));
    mvc.perform(
            post("/api/student/progress/" + lessonId + "/events")
                .header("Authorization", "Bearer " + studentToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "video",
                            Map.of("duration", 100, "ranges", List.of(List.of(90, 100)))))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.lesson.videoPercent").value(5.0));
  }

  @Test
  void adminCanUnlockModule() throws Exception {
    long moduleTwo =
        json
            .readTree(
                mvc.perform(
                        post("/api/admin/courses/" + courseId + "/modules")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"Module 2\"}"))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString())
            .get("id")
            .asLong();
    mvc.perform(
            post("/api/admin/courses/" + courseId + "/modules/" + moduleTwo + "/publish")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/admin/reports/students/" + student.getId() + "/modules/" + moduleTwo + "/unlock")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Placement test waived\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.unlocked").value(true));
  }

  @Test
  void quizHiddenUntilReadyThenAutoPublishes() throws Exception {
    long quizId =
        json
            .readTree(
                mvc.perform(
                        get("/api/admin/courses/"
                                + courseId
                                + "/modules/"
                                + lessonId
                                + "/quiz-link")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString())
            .get("quizId")
            .asLong();
    mvc.perform(
            post("/api/admin/quizzes/" + quizId + "/unpublish")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/student/courses/" + courseId + "/quizzes")
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.id == " + quizId + ")]").isEmpty());
    seedReadyBank(quizId);
    mvc.perform(
            get("/api/admin/quizzes/" + quizId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PUBLISHED"));
  }

  @Test
  void quizAttemptBlockedUntilLessonsComplete() throws Exception {
    long quizId =
        json
            .readTree(
                mvc.perform(
                        get("/api/admin/courses/"
                                + courseId
                                + "/modules/"
                                + lessonId
                                + "/quiz-link")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString())
            .get("quizId")
            .asLong();
    seedReadyBank(quizId);
    mvc.perform(
            post("/api/student/quizzes/" + quizId + "/attempts")
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.reason").value("QUIZ_BLOCKED"));
    mvc.perform(
            post("/api/student/progress/" + lessonId + "/events")
                .header("Authorization", "Bearer " + studentToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk());
    mvc.perform(
            put("/api/admin/quizzes/" + quizId + "/settings")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"maxAttempts\":null,\"cooldownMinutes\":0}"))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/student/quizzes/" + quizId + "/attempts")
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isOk());
  }

  @Test
  void moduleTwoLockedUntilAdminUnlock() throws Exception {
    long moduleTwo =
        json
            .readTree(
                mvc.perform(
                        post("/api/admin/courses/" + courseId + "/modules")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"Module Two Gate\"}"))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString())
            .get("id")
            .asLong();
    mvc.perform(
            post("/api/admin/courses/" + courseId + "/modules/" + moduleTwo + "/publish")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/student/progress/courses/" + courseId)
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.modules[?(@.moduleId == " + moduleTwo + ")].unlocked", hasItem(false)));
    mvc.perform(
            post("/api/admin/reports/students/" + student.getId() + "/modules/" + moduleTwo + "/unlock")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Audit unlock for ProgressIT\"}"))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/student/progress/courses/" + courseId)
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.modules[?(@.moduleId == " + moduleTwo + ")].unlocked", hasItem(true)));
  }

  @Test
  void reportsOverviewMatchesTwoStudents() throws Exception {
    User other =
        QaSupport.account(
            users,
            roles,
            passwordEncoder,
            "progress-b-" + UUID.randomUUID() + "@example.com",
            "STUDENT");
    String otherToken = QaSupport.tokenFor(mvc, json, other.getEmail());
    AuthUser admin = AuthUser.from(QaSupport.superAdmin(users));
    access.grant(admin, other.getId(), courseId, "MANUAL", 30, null, "127.0.0.1");
    mvc.perform(
            post("/api/student/progress/" + lessonId + "/events")
                .header("Authorization", "Bearer " + studentToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/student/progress/" + lessonId + "/events")
                .header("Authorization", "Bearer " + otherToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/admin/reports/courses/" + courseId + "/overview")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.studentsWithAccess").value(2))
        .andExpect(jsonPath("$.studentsTracked").value(2));
    mvc.perform(
            get("/api/admin/reports/courses/" + courseId + "/lessons")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].opened").value(2))
        .andExpect(jsonPath("$[0].completed").value(2));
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

  private long ensureCourse() throws Exception {
    if (courses.findBySlug("progress-it").isPresent()) {
      return courses.findBySlug("progress-it").orElseThrow().getId();
    }
    long id =
        json.readTree(
                mvc.perform(
                        post("/api/admin/courses")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"Progress IT\"}"))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString())
            .get("id")
            .asLong();
    if (nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(id).isEmpty()) {
      mvc.perform(
              post("/api/admin/courses/" + id + "/modules")
                  .header("Authorization", "Bearer " + adminToken)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"title\":\"Lesson A\"}"))
          .andExpect(status().isOk());
    }
    return id;
  }
}