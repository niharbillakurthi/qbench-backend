package com.qbitforce.learning.qa;

import static com.qbitforce.learning.qa.QaSupport.CONSENT_VERSION;
import static com.qbitforce.learning.qa.QaSupport.PASSWORD;
import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static com.qbitforce.learning.qa.QaSupport.superAdmin;
import static com.qbitforce.learning.qa.QaSupport.tokenFor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.college.LicenceRepository;
import com.qbitforce.learning.college.LicenceSeatRepository;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.progress.CourseProgress;
import com.qbitforce.learning.progress.CourseProgressRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class QaAccountLifecycleIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;
  @Autowired LicenceRepository licences;
  @Autowired LicenceSeatRepository seats;
  @Autowired CourseProgressRepository courseProgress;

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
  void deleteThenReaddRestoresWithNewTempPassword() throws Exception {
    CollegeSetup setup = createCollege(2, null);
    String email = "restore.me+" + setup.tag() + "@college.example";
    AddResult first = addStudent(setup, email, "Restore Me");

    mvc.perform(
            post("/api/college/students/" + first.id() + "/remove")
                .header("Authorization", "Bearer " + tokenFor(mvc, json, setup.adminEmail())))
        .andExpect(status().isNoContent());

    User softDeleted = users.findByEmail(email.toLowerCase()).orElseThrow();
    assertThat(softDeleted.getDeletedAt()).isNotNull();
    assertThat(seats.countActiveSeats(setup.licenceId())).isZero();

    MvcResult restored =
        mvc.perform(
                post("/api/college/students")
                    .header("Authorization", "Bearer " + tokenFor(mvc, json, setup.adminEmail()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "licenceId",
                                setup.licenceId(),
                                "name",
                                "Restore Me",
                                "email",
                                "  " + email.toUpperCase() + "  ",
                                "keepProgress",
                                true))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.restored").value(true))
            .andExpect(jsonPath("$.shareCredentials.temporaryPassword").exists())
            .andReturn();

    String newTemp =
        json.readTree(restored.getResponse().getContentAsString())
            .path("shareCredentials")
            .path("temporaryPassword")
            .asText();
    assertThat(newTemp).isNotBlank().isNotEqualTo(first.tempPassword());
    assertThat(users.findByEmail(email.toLowerCase()).orElseThrow().getDeletedAt()).isNull();
    assertThat(seats.countActiveSeats(setup.licenceId())).isEqualTo(1);

    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of("email", email, "password", first.tempPassword()))))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of("email", email.toUpperCase(), "password", newTemp))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.mustChangePassword").value(true));
  }

  @Test
  void keepVsStartFreshProgress() throws Exception {
    CollegeSetup setup = createCollege(2, null);
    String email = "progress-" + setup.tag() + "@college.example";
    AddResult added = addStudent(setup, email, "Progress");
    CourseProgress progress = new CourseProgress();
    progress.setUserId(added.id());
    progress.setCourseId(courseId);
    progress.setPercent(BigDecimal.valueOf(42));
    progress.setLessonsCompleted(2);
    progress.setLessonsTotal(10);
    courseProgress.save(progress);

    mvc.perform(
            post("/api/college/students/" + added.id() + "/remove")
                .header("Authorization", "Bearer " + tokenFor(mvc, json, setup.adminEmail())))
        .andExpect(status().isNoContent());

    mvc.perform(
            post("/api/college/students")
                .header("Authorization", "Bearer " + tokenFor(mvc, json, setup.adminEmail()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "licenceId",
                            setup.licenceId(),
                            "name",
                            "Progress",
                            "email",
                            email,
                            "keepProgress",
                            true))))
        .andExpect(status().isOk());
    assertThat(courseProgress.findByUserIdAndCourseId(added.id(), courseId)).isPresent();
    assertThat(courseProgress.findByUserIdAndCourseId(added.id(), courseId).get().getPercent())
        .isEqualByComparingTo(BigDecimal.valueOf(42));

    mvc.perform(
            post("/api/college/students/" + added.id() + "/remove")
                .header("Authorization", "Bearer " + tokenFor(mvc, json, setup.adminEmail())))
        .andExpect(status().isNoContent());

    mvc.perform(
            post("/api/college/students")
                .header("Authorization", "Bearer " + tokenFor(mvc, json, setup.adminEmail()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "licenceId",
                            setup.licenceId(),
                            "name",
                            "Progress",
                            "email",
                            email,
                            "keepProgress",
                            false))))
        .andExpect(status().isOk());
    assertThat(courseProgress.findByUserIdAndCourseId(added.id(), courseId)).isEmpty();
  }

  @Test
  void emailActiveElsewhereNeutralForCollegeAdminSuperCanMove() throws Exception {
    CollegeSetup a = createCollege(2, "ca");
    CollegeSetup b = createCollege(2, "cb");
    String email = "cross-" + a.tag() + "@college.example";
    addStudent(a, email, "Cross");

    mvc.perform(
            post("/api/college/students")
                .header("Authorization", "Bearer " + tokenFor(mvc, json, b.adminEmail()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "licenceId",
                            b.licenceId(),
                            "name",
                            "Cross",
                            "email",
                            email))))
        .andExpect(status().isConflict())
        .andExpect(
            jsonPath("$.message")
                .value("This email can't be added here. Contact QbitForce support."));

    Long userId = users.findByEmail(email).orElseThrow().getId();
    mvc.perform(
            post("/api/admin/students")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "name", "Cross"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.reason").value("EMAIL_IN_USE"))
        .andExpect(jsonPath("$.canMove").value(true));

    mvc.perform(
            post("/api/admin/students/" + userId + "/move-college")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("licenceId", b.licenceId()))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.collegeId").value(b.collegeId()));
    assertThat(users.findByEmail(email).orElseThrow().getCollege().getId())
        .isEqualTo(b.collegeId());
  }

  @Test
  void permanentDeleteFreesEmailForNewAccount() throws Exception {
    String email = "perm-" + UUID.randomUUID() + "@example.com";
    MvcResult created =
        mvc.perform(
                post("/api/admin/students")
                    .header("Authorization", "Bearer " + superToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "name", "Perm"))))
            .andExpect(status().isOk())
            .andReturn();
    long id = json.readTree(created.getResponse().getContentAsString()).path("id").asLong();

    mvc.perform(
            post("/api/admin/students/" + id + "/permanent-delete")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("confirmEmail", email))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.anonymised").value(true));

    User anonymised = users.findById(id).orElseThrow();
    assertThat(anonymised.getEmail()).isEqualTo("deleted-" + id + "@invalid.local");
    assertThat(anonymised.getName()).isEqualTo("Deleted user");
    assertThat(users.findByEmail(email)).isEmpty();

    mvc.perform(
            post("/api/admin/students")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "name", "Brand New"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.email").value(email));
  }

  @Test
  void bulkImportDryRunDispositions() throws Exception {
    CollegeSetup setup = createCollege(5, null);
    String existing = "already-" + setup.tag() + "@college.example";
    addStudent(setup, existing, "Already");
    String restoreEmail = "gone-" + setup.tag() + "@college.example";
    AddResult gone = addStudent(setup, restoreEmail, "Gone");
    mvc.perform(
            post("/api/college/students/" + gone.id() + "/remove")
                .header("Authorization", "Bearer " + tokenFor(mvc, json, setup.adminEmail())))
        .andExpect(status().isNoContent());

    CollegeSetup other = createCollege(2, "ot");
    String blocked = "blocked-" + other.tag() + "@college.example";
    addStudent(other, blocked, "Blocked");

    String payload =
        json.writeValueAsString(
            Map.of(
                "licenceId",
                setup.licenceId(),
                "rows",
                List.of(
                    Map.of("name", "New", "email", "new-" + setup.tag() + "@college.example"),
                    Map.of("name", "Restore", "email", restoreEmail),
                    Map.of("name", "Dup", "email", existing),
                    Map.of("name", "Blocked", "email", blocked))));
    MvcResult preview =
        mvc.perform(
                post("/api/college/students/import/preview")
                    .header("Authorization", "Bearer " + tokenFor(mvc, json, setup.adminEmail()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(payload))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode rows = json.readTree(preview.getResponse().getContentAsString()).path("rows");
    assertThat(rows.get(0).path("disposition").asText()).isEqualTo("New");
    assertThat(rows.get(1).path("disposition").asText()).isEqualTo("Will restore");
    assertThat(rows.get(2).path("disposition").asText()).isEqualTo("Already in college");
    assertThat(rows.get(3).path("disposition").asText()).isEqualTo("Blocked");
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
                            Map.of(
                                "licenceId",
                                setup.licenceId(),
                                "name",
                                name,
                                "email",
                                email))))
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
    enquiry.put("consentVersion", CONSENT_VERSION);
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
