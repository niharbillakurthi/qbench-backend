package com.qbitforce.learning.qa;

import static com.qbitforce.learning.qa.QaSupport.CONSENT_VERSION;
import static com.qbitforce.learning.qa.QaSupport.PASSWORD;
import static com.qbitforce.learning.qa.QaSupport.STRONG_PASSWORD;
import static com.qbitforce.learning.qa.QaSupport.enquiryBody;
import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static com.qbitforce.learning.qa.QaSupport.superAdmin;
import static com.qbitforce.learning.qa.QaSupport.tokenFor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.access.CourseAccessRepository;
import com.qbitforce.learning.auth.AuthService;
import com.qbitforce.learning.college.College;
import com.qbitforce.learning.college.CollegeRepository;
import com.qbitforce.learning.college.LicenceRepository;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.security.Tokens;
import com.qbitforce.learning.users.AuthTokenRepository;
import com.qbitforce.learning.users.TotpSecretRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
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
@ExtendWith(OutputCaptureExtension.class)
class QaEnquiryArchiveCollegeDeleteRecoveryIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;
  @Autowired CollegeRepository colleges;
  @Autowired LicenceRepository licences;
  @Autowired CourseAccessRepository courseAccess;
  @Autowired AuthTokenRepository authTokens;
  @Autowired TotpSecretRepository totpSecrets;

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
  void deletingEnquiryNeverTouchesLinkedStudentOrCollege() throws Exception {
    String studentEmail = "enq-student-" + UUID.randomUUID() + "@example.com";
    mvc.perform(
            post("/api/public/enquiries")
                .contentType(MediaType.APPLICATION_JSON)
                .content(enquiryBody(studentEmail, courseId)))
        .andExpect(status().isOk());
    long studentEnquiryId = latestEnquiryId(studentEmail);
    mvc.perform(
            post("/api/admin/enquiries/" + studentEnquiryId + "/grant-access")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"courseId\":" + courseId + ",\"days\":30}"))
        .andExpect(status().isOk());
    User student = users.findByEmail(studentEmail).orElseThrow();
    assertThat(courseAccess.hasAnyActiveAccess(student.getId(), Time.now())).isTrue();

    CollegeSetup college =
        createCollege("enq-college-" + UUID.randomUUID() + "@example.com", "Archive College");

    mvc.perform(
            delete("/api/admin/enquiries/" + studentEnquiryId)
                .header("Authorization", "Bearer " + superToken))
        .andExpect(status().isNoContent());
    mvc.perform(
            delete("/api/admin/enquiries/" + college.enquiryId())
                .header("Authorization", "Bearer " + superToken))
        .andExpect(status().isNoContent());

    student = users.findByEmail(studentEmail).orElseThrow();
    User collegeAdmin = users.findByEmail(college.adminEmail()).orElseThrow();
    College collegeRow = colleges.findById(college.collegeId()).orElseThrow();
    assertThat(student.getDeletedAt()).isNull();
    assertThat(student.getDisabledAt()).isNull();
    assertThat(courseAccess.hasAnyActiveAccess(student.getId(), Time.now())).isTrue();
    assertThat(collegeAdmin.getDeletedAt()).isNull();
    assertThat(collegeRow.getDeletedAt()).isNull();
    assertThat(licences.findById(college.licenceId())).isPresent();

    mvc.perform(
            get("/api/admin/enquiries")
                .param("status", "ARCHIVED")
                .header("Authorization", "Bearer " + superToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.id==" + studentEnquiryId + ")]").exists());

    mvc.perform(
            post("/api/admin/enquiries/" + studentEnquiryId + "/restore")
                .header("Authorization", "Bearer " + superToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.archived").value(false));
  }

  @Test
  void cannotDeleteActiveCollegeTypedNameRequiredSoftDeleteLocksAccess() throws Exception {
    CollegeSetup setup =
        createCollege("del-" + UUID.randomUUID() + "@example.com", "Delete Me College");
    readyCollegeAdmin(setup.adminEmail());
    String collegeToken = tokenFor(mvc, json, setup.adminEmail());
    MvcResult added =
        mvc.perform(
                post("/api/college/students")
                    .header("Authorization", "Bearer " + collegeToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "name",
                                "Stu",
                                "email",
                                "stu-" + UUID.randomUUID() + "@example.com",
                                "licenceId",
                                setup.licenceId()))))
            .andExpect(status().isOk())
            .andReturn();
    long studentId = json.readTree(added.getResponse().getContentAsString()).get("id").asLong();
    assertThat(courseAccess.hasAnyActiveAccess(studentId, Time.now())).isTrue();

    mvc.perform(
            delete("/api/admin/colleges/" + setup.collegeId())
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmName\":\"Delete Me College\"}"))
        .andExpect(status().isBadRequest());

    mvc.perform(
            put("/api/admin/colleges/" + setup.collegeId() + "/status")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"SUSPENDED\"}"))
        .andExpect(status().isOk());

    mvc.perform(
            delete("/api/admin/colleges/" + setup.collegeId())
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmName\":\"Wrong Name\"}"))
        .andExpect(status().isBadRequest());

    mvc.perform(
            delete("/api/admin/colleges/" + setup.collegeId())
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmName\":\"Delete Me College\"}"))
        .andExpect(status().isNoContent());

    assertThat(courseAccess.hasAnyActiveAccess(studentId, Time.now())).isFalse();
    College college = colleges.findById(setup.collegeId()).orElseThrow();
    assertThat(college.getDeletedAt()).isNotNull();
    User admin = users.findByEmail(setup.adminEmail()).orElseThrow();
    assertThat(admin.getDisabledAt()).isNotNull();
    assertThat(admin.getDeletedAt()).isNull();

    mvc.perform(
            post("/api/admin/colleges/" + setup.collegeId() + "/restore")
                .header("Authorization", "Bearer " + superToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SUSPENDED"));

    college = colleges.findById(setup.collegeId()).orElseThrow();
    college.setDeletedAt(Time.now().minusDays(31));
    colleges.saveAndFlush(college);

    mvc.perform(
            delete("/api/admin/colleges/" + setup.collegeId() + "/permanent")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmName\":\"Delete Me College\"}"))
        .andExpect(status().isNoContent());
    assertThat(colleges.findById(setup.collegeId())).isEmpty();
  }

  @Test
  void permanentCollegeDeleteBlockedBefore30Days() throws Exception {
    CollegeSetup setup =
        createCollege("early-" + UUID.randomUUID() + "@example.com", "Early College");
    mvc.perform(
            put("/api/admin/colleges/" + setup.collegeId() + "/status")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"SUSPENDED\"}"))
        .andExpect(status().isOk());
    mvc.perform(
            delete("/api/admin/colleges/" + setup.collegeId())
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmName\":\"Early College\"}"))
        .andExpect(status().isNoContent());
    mvc.perform(
            delete("/api/admin/colleges/" + setup.collegeId() + "/permanent")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmName\":\"Early College\"}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void superAdminRecoveryGenericResponseTokenHashedSingleUse(CapturedOutput output)
      throws Exception {
    mvc.perform(get("/api/auth/superadmin-recovery/available"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.available").value(true));

    mvc.perform(
            post("/api/auth/superadmin-recovery")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"accountEmail\":\"nobody@example.com\",\"turnstileToken\":\"test-ok\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value(AuthService.SUPERADMIN_RECOVERY_MESSAGE));

    String logs = output.getOut() + output.getErr();
    assertThat(logs).contains("[MAIL] SUPERADMIN_RECOVERY to=recovery-test@example.com link=");
    assertThat(logs).doesNotContain("nobody@example.com");
    Matcher matcher =
        Pattern.compile("\\[MAIL\\] SUPERADMIN_RECOVERY to=recovery-test@example.com link=(\\S+)")
            .matcher(logs);
    assertThat(matcher.find()).isTrue();
    String link = matcher.group(1);
    String raw = link.substring(link.indexOf("token=") + 6);
    assertThat(authTokens.findByTokenHash(Tokens.sha256(raw))).isPresent();
    assertThat(authTokens.findByTokenHash(raw)).isEmpty();

    User admin = superAdmin(users);
    Long adminId = admin.getId();
    admin.setTotpEnabled(true);
    users.save(admin);

    mvc.perform(
            post("/api/auth/superadmin-recovery/complete")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(Map.of("token", raw, "password", STRONG_PASSWORD))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.needsTwoFactorSetup").value(true))
        .andExpect(jsonPath("$.accessToken").exists());

    assertThat(users.findById(adminId).orElseThrow().isTotpEnabled()).isFalse();
    assertThat(totpSecrets.findById(adminId)).isEmpty();

    mvc.perform(
            post("/api/auth/superadmin-recovery/complete")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of("token", raw, "password", STRONG_PASSWORD + "x"))))
        .andExpect(status().isBadRequest());
  }

  private long latestEnquiryId(String email) throws Exception {
    MvcResult listed =
        mvc.perform(
                get("/api/admin/enquiries")
                    .param("email", email)
                    .header("Authorization", "Bearer " + superToken))
            .andExpect(status().isOk())
            .andReturn();
    return json.readTree(listed.getResponse().getContentAsString()).get(0).get("id").asLong();
  }

  private CollegeSetup createCollege(String contactEmail, String collegeName) throws Exception {
    mvc.perform(
            post("/api/public/enquiries")
                .contentType(MediaType.APPLICATION_JSON)
                .content(collegeEnquiryBody(contactEmail)))
        .andExpect(status().isOk());
    long enquiryId = latestEnquiryId(contactEmail);
    String adminEmail = "admin-" + UUID.randomUUID() + "@college.example";
    Map<String, Object> create = new LinkedHashMap<>();
    create.put("collegeName", collegeName);
    create.put("city", "Pune");
    create.put("state", "MH");
    create.put("courseId", courseId);
    create.put("seatsTotal", 5);
    create.put("startsAt", Time.now().toLocalDate().toString());
    create.put("expiresAt", Time.now().plusYears(1).toLocalDate().toString());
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
    return new CollegeSetup(enquiryId, collegeId, licenceId, adminEmail);
  }

  private void readyCollegeAdmin(String email) {
    User user = users.findByEmail(email).orElseThrow();
    user.setPasswordHash(passwordEncoder.encode(PASSWORD));
    user.setMustChangePassword(false);
    user.setTwoFactorRequired(false);
    user.setTotpEnabled(false);
    users.save(user);
  }

  private String collegeEnquiryBody(String email) throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("type", "COLLEGE");
    body.put("fullName", "College Contact");
    body.put("email", email);
    body.put("phone", "+91 90000 00001");
    body.put("organisation", "Test College");
    body.put("designation", "TPO");
    body.put("city", "Pune");
    body.put("state", "MH");
    body.put("courseId", courseId);
    body.put("studentsRequested", 5);
    body.put("message", "We need seats.");
    body.put("consentVersion", CONSENT_VERSION);
    body.put("turnstileToken", "test-ok");
    return json.writeValueAsString(body);
  }

  private record CollegeSetup(long enquiryId, long collegeId, long licenceId, String adminEmail) {}
}
