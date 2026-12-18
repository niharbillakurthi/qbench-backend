package com.qbitforce.learning.qa;

import static com.qbitforce.learning.qa.QaSupport.PASSWORD;
import static com.qbitforce.learning.qa.QaSupport.account;
import static com.qbitforce.learning.qa.QaSupport.cookie;
import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static com.qbitforce.learning.qa.QaSupport.superAdmin;
import static com.qbitforce.learning.qa.QaSupport.tokenFor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.audit.AuditLog;
import com.qbitforce.learning.audit.AuditLogRepository;
import com.qbitforce.learning.college.LicenceRepository;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.progress.CourseProgress;
import com.qbitforce.learning.progress.CourseProgressRepository;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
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
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class QaAdminPasswordResetIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired RoleRepository roles;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;
  @Autowired LicenceRepository licences;
  @Autowired CourseProgressRepository courseProgress;
  @Autowired CourseAccessService access;
  @Autowired AuditLogRepository auditLogs;

  private long courseId;
  private String superToken;

  @BeforeEach
  void reset() throws Exception {
    resetSuperAdmin(users, passwordEncoder, true);
    courseId =
        courses
            .findBySlug("q-bench")
            .or(() -> courses.findBySlug("qbench"))
            .map(c -> c.getId())
            .orElseThrow();
    superToken = tokenFor(mvc, json, superAdmin(users).getEmail());
  }

  @Test
  void superAdminResetsActivatedStudent() throws Exception {
    String email = "pwd-reset-" + UUID.randomUUID() + "@example.com";
    MvcResult created =
        mvc.perform(
                post("/api/admin/students")
                    .header("Authorization", "Bearer " + superToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "name", "Reset Me"))))
            .andExpect(status().isOk())
            .andReturn();
    long studentId = json.readTree(created.getResponse().getContentAsString()).path("id").asLong();

    mvc.perform(
            post("/api/admin/students/" + studentId + "/grants")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("courseId", courseId, "days", 30))))
        .andExpect(status().isOk());

    User student = users.findById(studentId).orElseThrow();
    student.setPasswordHash(passwordEncoder.encode(PASSWORD));
    student.setMustChangePassword(false);
    student.setTempPasswordExpiresAt(null);
    student.setActivatedAt(Time.now());
    student.setTotpEnabled(false);
    users.save(student);

    CourseProgress progress = new CourseProgress();
    progress.setUserId(studentId);
    progress.setCourseId(courseId);
    progress.setPercent(BigDecimal.valueOf(55));
    progress.setLessonsCompleted(3);
    progress.setLessonsTotal(10);
    courseProgress.save(progress);

    MvcResult session =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
            .andExpect(status().isOk())
            .andReturn();
    String refresh = cookie(session, "qb_refresh");
    String csrf = cookie(session, "qb_csrf");

    student = users.findById(studentId).orElseThrow();
    student.setTotpEnabled(true);
    student.setTwoFactorRequired(true);
    users.save(student);

    MvcResult reset =
        mvc.perform(
                post("/api/admin/students/" + studentId + "/reset-temporary-password")
                    .header("Authorization", "Bearer " + superToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.shareCredentials.temporaryPassword").exists())
            .andExpect(jsonPath("$.shareCredentials.loginUrl").exists())
            .andReturn();
    String tempPassword =
        json.readTree(reset.getResponse().getContentAsString())
            .path("shareCredentials")
            .path("temporaryPassword")
            .asText();

    User after = users.findById(studentId).orElseThrow();
    assertThat(after.isMustChangePassword()).isTrue();
    assertThat(after.getActivatedAt()).isNotNull();
    assertThat(after.isTotpEnabled()).isTrue();
    assertThat(after.isTwoFactorRequired()).isTrue();
    assertThat(after.getTempPasswordExpiresAt()).isAfter(Time.now().plusDays(6));
    assertThat(passwordEncoder.matches(PASSWORD, after.getPasswordHash())).isFalse();
    assertThat(passwordEncoder.matches(tempPassword, after.getPasswordHash())).isTrue();
    assertThat(access.hasActiveAccess(studentId, courseId)).isTrue();
    assertThat(courseProgress.findByUserIdAndCourseId(studentId, courseId)).isPresent();
    assertThat(courseProgress.findByUserIdAndCourseId(studentId, courseId).get().getPercent())
        .isEqualByComparingTo(BigDecimal.valueOf(55));

    mvc.perform(
            post("/api/auth/refresh")
                .cookie(new Cookie("qb_refresh", refresh), new Cookie("qb_csrf", csrf))
                .header("X-CSRF-Token", csrf))
        .andExpect(status().isUnauthorized());

    after.setTotpEnabled(false);
    users.save(after);

    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
        .andExpect(status().isUnauthorized());

    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(Map.of("email", email, "password", tempPassword))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.mustChangePassword").value(true));

    assertThat(
            auditLogs.findAll().stream()
                .anyMatch(
                    row ->
                        "ADMIN_PASSWORD_RESET".equals(row.getAction())
                            && String.valueOf(studentId).equals(row.getEntityId())))
        .isTrue();
    AuditLog audit =
        auditLogs.findAll().stream()
            .filter(row -> "ADMIN_PASSWORD_RESET".equals(row.getAction()))
            .filter(row -> String.valueOf(studentId).equals(row.getEntityId()))
            .findFirst()
            .orElseThrow();
    assertThat(String.valueOf(audit.getAfterJson())).doesNotContain(tempPassword);
  }

  @Test
  void collegeAdminCanResetOwnCollegeOnly() throws Exception {
    CollegeSetup a = createCollege(2, "ca");
    CollegeSetup b = createCollege(2, "cb");
    AddResult studentA = addStudent(a, "own-" + a.tag() + "@college.example", "Own");
    AddResult studentB = addStudent(b, "other-" + b.tag() + "@college.example", "Other");
    activate(studentA.id());
    activate(studentB.id());

    mvc.perform(
            post("/api/college/students/" + studentA.id() + "/reset-temporary-password")
                .header("Authorization", "Bearer " + tokenFor(mvc, json, a.adminEmail()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.shareCredentials.temporaryPassword").exists());

    mvc.perform(
            post("/api/college/students/" + studentB.id() + "/reset-temporary-password")
                .header("Authorization", "Bearer " + tokenFor(mvc, json, a.adminEmail()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isNotFound());
  }

  @Test
  void contentAdminForbiddenAndNobodyResetsSelf() throws Exception {
    User content =
        account(
            users,
            roles,
            passwordEncoder,
            "content-pwd-" + UUID.randomUUID() + "@example.com",
            "ADMIN");
    String contentToken = tokenFor(mvc, json, content.getEmail());

    MvcResult created =
        mvc.perform(
                post("/api/admin/students")
                    .header("Authorization", "Bearer " + superToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "email",
                                "gate-" + UUID.randomUUID() + "@example.com",
                                "name",
                                "Gate"))))
            .andExpect(status().isOk())
            .andReturn();
    long studentId = json.readTree(created.getResponse().getContentAsString()).path("id").asLong();

    mvc.perform(
            post("/api/admin/students/" + studentId + "/reset-temporary-password")
                .header("Authorization", "Bearer " + contentToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden());

    long selfId = superAdmin(users).getId();
    mvc.perform(
            post("/api/admin/admins/" + selfId + "/reset-temporary-password")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden());
  }

  private void activate(long userId) {
    User user = users.findById(userId).orElseThrow();
    user.setPasswordHash(passwordEncoder.encode(PASSWORD));
    user.setMustChangePassword(false);
    user.setTempPasswordExpiresAt(null);
    user.setActivatedAt(Time.now());
    users.save(user);
  }

  private AddResult addStudent(CollegeSetup setup, String email, String name) throws Exception {
    readyCollegeAdmin(setup.adminEmail());
    MvcResult result =
        mvc.perform(
                post("/api/college/students")
                    .header("Authorization", "Bearer " + tokenFor(mvc, json, setup.adminEmail()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of("licenceId", setup.licenceId(), "name", name, "email", email))))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode body = json.readTree(result.getResponse().getContentAsString());
    return new AddResult(
        body.path("id").asLong(), body.path("shareCredentials").path("temporaryPassword").asText());
  }

  private CollegeSetup createCollege(int seats, String tagSuffix) throws Exception {
    String tag = tagSuffix == null ? UUID.randomUUID().toString().substring(0, 8) : tagSuffix;
    String email = "enq-" + tag + "@example.com";
    Map<String, Object> enquiry = new LinkedHashMap<>();
    enquiry.put("type", "COLLEGE");
    enquiry.put("fullName", "College Contact");
    enquiry.put("email", email);
    enquiry.put("phone", "+91 90000 00001");
    enquiry.put("organisation", "Test College");
    enquiry.put("designation", "TPO");
    enquiry.put("city", "Pune");
    enquiry.put("state", "MH");
    enquiry.put("courseId", courseId);
    enquiry.put("studentsRequested", seats);
    enquiry.put("message", "We need seats for our cohort.");
    enquiry.put("consentVersion", QaSupport.CONSENT_VERSION);
    enquiry.put("turnstileToken", "test-ok");
    mvc.perform(
            post("/api/public/enquiries")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(enquiry)))
        .andExpect(status().isOk());
    MvcResult listed =
        mvc.perform(
                get("/api/admin/enquiries")
                    .param("email", email)
                    .header("Authorization", "Bearer " + superToken))
            .andExpect(status().isOk())
            .andReturn();
    long enquiryId = json.readTree(listed.getResponse().getContentAsString()).get(0).get("id").asLong();
    String adminEmail = "admin-" + tag + "@college.example";
    LocalDateTime start = Time.now();
    Map<String, Object> create = new LinkedHashMap<>();
    create.put("collegeName", "College " + tag);
    create.put("city", "Pune");
    create.put("state", "MH");
    create.put("courseId", courseId);
    create.put("seatsTotal", seats);
    create.put("startsAt", start.toLocalDate().toString());
    create.put("expiresAt", start.plusYears(1).toLocalDate().toString());
    create.put("adminName", "Admin");
    create.put("adminEmail", adminEmail);
    MvcResult created =
        mvc.perform(
                post("/api/admin/enquiries/" + enquiryId + "/create-college-licence")
                    .header("Authorization", "Bearer " + superToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(create)))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode body = json.readTree(created.getResponse().getContentAsString());
    long licenceId = body.get("licenceId").asLong();
    long collegeId = licences.findById(licenceId).orElseThrow().getCollege().getId();
    readyCollegeAdmin(adminEmail);
    return new CollegeSetup(tag, collegeId, licenceId, adminEmail);
  }

  private void readyCollegeAdmin(String email) {
    User user = users.findByEmail(email).orElseThrow();
    user.setPasswordHash(passwordEncoder.encode(PASSWORD));
    user.setMustChangePassword(false);
    user.setTwoFactorRequired(false);
    user.setTotpEnabled(false);
    users.save(user);
  }

  private record CollegeSetup(String tag, long collegeId, long licenceId, String adminEmail) {}

  private record AddResult(long id, String tempPassword) {}
}
