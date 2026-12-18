package com.qbitforce.learning.qa;

import static com.qbitforce.learning.qa.QaSupport.CONSENT_VERSION;
import static com.qbitforce.learning.qa.QaSupport.PASSWORD;
import static com.qbitforce.learning.qa.QaSupport.account;
import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static com.qbitforce.learning.qa.QaSupport.superAdmin;
import static com.qbitforce.learning.qa.QaSupport.tokenFor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.audit.AuditLogRepository;
import com.qbitforce.learning.college.CollegeStudentTxService;
import com.qbitforce.learning.college.Licence;
import com.qbitforce.learning.college.LicenceRepository;
import com.qbitforce.learning.college.LicenceSeatRepository;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class QaCollegeLicencesIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired com.qbitforce.learning.users.RoleRepository roles;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;
  @Autowired LicenceRepository licences;
  @Autowired LicenceSeatRepository seats;
  @Autowired CollegeStudentTxService studentTx;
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
  void collegeEnquiryOtherDesignationStoresCustomText() throws Exception {
    String email = "college-" + UUID.randomUUID() + "@example.com";
    mvc.perform(
            post("/api/public/enquiries")
                .contentType(MediaType.APPLICATION_JSON)
                .content(collegeEnquiryBody(email, "OTHER", "Custom Dean", 100)))
        .andExpect(status().isOk());

    MvcResult listed =
        mvc.perform(get("/api/admin/enquiries").param("email", email).header("Authorization", "Bearer " + superToken))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode row = json.readTree(listed.getResponse().getContentAsString()).get(0);
    assertThat(row.get("studentsRequested").asInt()).isEqualTo(100);
    assertThat(row.get("designationOther").asText()).isEqualTo("Custom Dean");
  }

  @Test
  void licenceSeatsDefaultFromEnquiry() throws Exception {
    CollegeSetup setup = createCollegeFromEnquiry(null, null);
    assertThat(setup.licence().getSeatsTotal()).isEqualTo(100);
    CollegeSetup setup37 = createCollegeFromEnquiry(37, null);
    assertThat(setup37.licence().getSeatsTotal()).isEqualTo(37);
  }

  @Test
  void addStudentsUntilFullThenReject() throws Exception {
    CollegeSetup setup = createCollegeFromEnquiry(5, null);
  readyCollegeAdmin(setup.adminEmail());
    String collegeToken = tokenFor(mvc, json, setup.adminEmail());
    for (int i = 0; i < 5; i++) {
      mvc.perform(
              post("/api/college/students")
                  .header("Authorization", "Bearer " + collegeToken)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      json.writeValueAsString(
                          Map.of(
                              "licenceId",
                              setup.licenceId(),
                              "name",
                              "Student " + i,
                              "email",
                              "s" + i + "-" + setup.tag() + "@college.example"))))
          .andExpect(status().isOk());
    }
    mvc.perform(
            post("/api/college/students")
                .header("Authorization", "Bearer " + collegeToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "licenceId",
                            setup.licenceId(),
                            "name",
                            "Extra",
                            "email",
                            "extra-" + setup.tag() + "@college.example"))))
        .andExpect(status().isBadRequest());
    assertThat(seats.countActiveSeats(setup.licenceId())).isEqualTo(5);
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  void parallelAddsNeverExceedSeatTotal() throws Exception {
    CollegeSetup setup = createCollegeFromEnquiry(10, null);
    assertThat(seats.countActiveSeats(setup.licenceId())).isZero();
    readyCollegeAdmin(setup.adminEmail());
    var admin =
        com.qbitforce.learning.security.AuthUser.from(
            users.findByEmail(setup.adminEmail()).orElseThrow());
    ExecutorService pool = Executors.newFixedThreadPool(10);
    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      int n = i;
      futures.add(
          pool.submit(
              () -> {
                try {
                  studentTx.addStudent(
                      admin,
                      setup.licenceId(),
                      "P " + n,
                      "p" + n + "-" + setup.tag() + "@college.example",
                      null,
                      "127.0.0.1");
                } catch (Exception ignored) {
                  // seat contention
                }
              }));
    }
    for (Future<?> future : futures) {
      try {
        future.get(60, TimeUnit.SECONDS);
      } catch (Exception ignored) {
        // seat contention failures are expected
      }
    }
    pool.shutdown();
    assertThat(pool.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
    assertThat(seats.countActiveSeats(setup.licenceId())).isLessThanOrEqualTo(10);
  }

  @Test
  void superAdminSeatIncreaseAllowsMoreStudents() throws Exception {
    CollegeSetup setup = createCollegeFromEnquiry(100, null);
    readyCollegeAdmin(setup.adminEmail());
    String collegeToken = tokenFor(mvc, json, setup.adminEmail());
    mvc.perform(
            put("/api/admin/licences/" + setup.licenceId() + "/seats")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"seatsTotal\":150,\"reason\":\"Growth\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.seatsTotal").value(150));
    for (int i = 0; i < 50; i++) {
      mvc.perform(
              post("/api/college/students")
                  .header("Authorization", "Bearer " + collegeToken)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      json.writeValueAsString(
                          Map.of(
                              "licenceId",
                              setup.licenceId(),
                              "name",
                              "Grow " + i,
                              "email",
                              "g" + i + "-" + setup.tag() + "@college.example"))))
          .andExpect(status().isOk());
    }
    assertThat(seats.countActiveSeats(setup.licenceId())).isEqualTo(50);
  }

  @Test
  void decreaseSeatsBelowUsedRejectedWithMessage() throws Exception {
    CollegeSetup setup = createCollegeFromEnquiry(100, null);
    readyCollegeAdmin(setup.adminEmail());
    String collegeToken = tokenFor(mvc, json, setup.adminEmail());
    for (int i = 0; i < 62; i++) {
      mvc.perform(
              post("/api/college/students")
                  .header("Authorization", "Bearer " + collegeToken)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      json.writeValueAsString(
                          Map.of(
                              "licenceId",
                              setup.licenceId(),
                              "name",
                              "U " + i,
                              "email",
                              "u" + i + "-" + setup.tag() + "@college.example"))))
          .andExpect(status().isOk());
    }
    mvc.perform(
            put("/api/admin/licences/" + setup.licenceId() + "/seats")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"seatsTotal\":50,\"reason\":\"Shrink\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(
            jsonPath("$.message")
                .value(
                    "62 students are using seats. Remove students first or choose 62 or more."));

    mvc.perform(
            put("/api/admin/licences/" + setup.licenceId() + "/seats")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"seatsTotal\":70,\"reason\":\"Trim\"}"))
        .andExpect(status().isOk());

    boolean rejectedAudited =
        auditLogs.findAllByOrderByCreatedAtDesc(
                org.springframework.data.domain.PageRequest.of(0, 20))
            .stream()
            .anyMatch(row -> "LICENCE_SEATS_REJECTED".equals(row.getAction()));
    boolean changedAudited =
        auditLogs.findAllByOrderByCreatedAtDesc(
                org.springframework.data.domain.PageRequest.of(0, 20))
            .stream()
            .anyMatch(row -> "LICENCE_SEATS_CHANGE".equals(row.getAction()));
    assertThat(rejectedAudited).isTrue();
    assertThat(changedAudited).isTrue();
  }

  @Test
  void approveSeatRequestIncreasesTotal() throws Exception {
    CollegeSetup setup = createCollegeFromEnquiry(10, null);
    readyCollegeAdmin(setup.adminEmail());
    String collegeToken = tokenFor(mvc, json, setup.adminEmail());
    MvcResult req =
        mvc.perform(
                post("/api/college/seat-requests")
                    .header("Authorization", "Bearer " + collegeToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "licenceId",
                                setup.licenceId(),
                                "extraSeats",
                                20,
                                "message",
                                "Need more"))))
            .andExpect(status().isOk())
            .andReturn();
    long requestId =
        json.readTree(req.getResponse().getContentAsString()).get("id").asLong();
    mvc.perform(
            post("/api/admin/seat-requests/" + requestId + "/approve")
                .header("Authorization", "Bearer " + superToken))
        .andExpect(status().isOk());
    assertThat(licences.findById(setup.licenceId()).orElseThrow().getSeatsTotal()).isEqualTo(30);
  }

  @Test
  void collegeAdminCannotAccessOtherCollegeStudents() throws Exception {
    CollegeSetup a = createCollegeFromEnquiry(5, "a");
    CollegeSetup b = createCollegeFromEnquiry(5, "b");
    readyCollegeAdmin(a.adminEmail());
    readyCollegeAdmin(b.adminEmail());
    String tokenA = tokenFor(mvc, json, a.adminEmail());
    Long studentB =
        addStudent(b, b.adminEmail(), "foreign-" + b.tag() + "@college.example");
    mvc.perform(
            get("/api/college/reports/students/" + studentB)
                .header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isNotFound());
    mvc.perform(
            post("/api/college/students/" + studentB + "/remove")
                .header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isNotFound());
  }

  @Test
  void removeStudentFreesSeatForReadd() throws Exception {
    CollegeSetup setup = createCollegeFromEnquiry(1, null);
    readyCollegeAdmin(setup.adminEmail());
    Long studentId = addStudent(setup, setup.adminEmail(), "reuse-" + setup.tag() + "@college.example");
    String collegeToken = tokenFor(mvc, json, setup.adminEmail());
    mvc.perform(
            post("/api/college/students/" + studentId + "/remove")
                .header("Authorization", "Bearer " + collegeToken))
        .andExpect(status().isNoContent());
    assertThat(seats.countActiveSeats(setup.licenceId())).isZero();
    mvc.perform(
            post("/api/college/students")
                .header("Authorization", "Bearer " + collegeToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "licenceId",
                            setup.licenceId(),
                            "name",
                            "Again",
                            "email",
                            "again-" + setup.tag() + "@college.example"))))
        .andExpect(status().isOk());
  }

  @Test
  void suspendRevokesActiveAccessQuickly() throws Exception {
    CollegeSetup setup = createCollegeFromEnquiry(2, null);
    Long studentId = addStudent(setup, setup.adminEmail(), "acc-" + setup.tag() + "@college.example");
    readyStudent(studentId);
    assertThat(access.hasActiveAccess(studentId, courseId)).isTrue();
    mvc.perform(
            put("/api/admin/licences/" + setup.licenceId() + "/status")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"SUSPENDED\"}"))
        .andExpect(status().isOk());
    long deadline = System.currentTimeMillis() + 2000;
    while (System.currentTimeMillis() < deadline && access.hasActiveAccess(studentId, courseId)) {
      Thread.sleep(100);
    }
    assertThat(access.hasActiveAccess(studentId, courseId)).isFalse();
  }

  @Test
  void roleAccessBoundaries() throws Exception {
    CollegeSetup setup = createCollegeFromEnquiry(2, null);
    readyCollegeAdmin(setup.adminEmail());
    String collegeToken = tokenFor(mvc, json, setup.adminEmail());
    User admin = account(users, roles, passwordEncoder, "plain-admin-" + UUID.randomUUID() + "@example.com", "ADMIN");
    User student = account(users, roles, passwordEncoder, "plain-stu-" + UUID.randomUUID() + "@example.com", "STUDENT");
    mvc.perform(get("/api/admin/colleges").header("Authorization", "Bearer " + collegeToken))
        .andExpect(status().isForbidden());
    mvc.perform(
            put("/api/admin/licences/" + setup.licenceId() + "/seats")
                .header("Authorization", "Bearer " + collegeToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"seatsTotal\":5,\"reason\":\"Nope\"}"))
        .andExpect(status().isForbidden());
    String adminToken = tokenFor(mvc, json, admin.getEmail());
    String studentToken = tokenFor(mvc, json, student.getEmail());
    mvc.perform(get("/api/college/dashboard").header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/college/dashboard").header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isForbidden());
  }

  @Test
  void bulkImportPreviewAndConfirm() throws Exception {
    CollegeSetup setup = createCollegeFromEnquiry(2, null);
    readyCollegeAdmin(setup.adminEmail());
    String collegeToken = tokenFor(mvc, json, setup.adminEmail());
    String payload =
        json.writeValueAsString(
            Map.of(
                "licenceId",
                setup.licenceId(),
                "rows",
                List.of(
                    Map.of("name", "Good", "email", "good-" + setup.tag() + "@college.example"),
                    Map.of("name", "Dup", "email", "good-" + setup.tag() + "@college.example"),
                    Map.of("name", "Bad", "email", "not-an-email"))));
    mvc.perform(
            post("/api/college/students/import/preview")
                .header("Authorization", "Bearer " + collegeToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.errors").isArray());
    assertThat(users.findByEmail("good-" + setup.tag() + "@college.example")).isEmpty();

    String confirmPayload =
        json.writeValueAsString(
            Map.of(
                "licenceId",
                setup.licenceId(),
                "rows",
                List.of(
                    Map.of("name", "One", "email", "one-" + setup.tag() + "@college.example"),
                    Map.of("name", "Two", "email", "two-" + setup.tag() + "@college.example"))));
    mvc.perform(
            post("/api/college/students/import/confirm")
                .header("Authorization", "Bearer " + collegeToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(confirmPayload))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.credentials").isArray())
        .andExpect(jsonPath("$.credentials[0].temporaryPassword").exists());
  }

  private Long addStudent(CollegeSetup setup, String adminEmail, String studentEmail) throws Exception {
    readyCollegeAdmin(adminEmail);
    String collegeToken = tokenFor(mvc, json, adminEmail);
    MvcResult result =
        mvc.perform(
                post("/api/college/students")
                    .header("Authorization", "Bearer " + collegeToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "licenceId",
                                setup.licenceId(),
                                "name",
                                "Student",
                                "email",
                                studentEmail))))
            .andExpect(status().isOk())
            .andReturn();
    return json.readTree(result.getResponse().getContentAsString()).get("id").asLong();
  }

  /** @param seatsInCreateRequest null to omit seatsTotal and use enquiry default */
  private CollegeSetup createCollegeFromEnquiry(Integer seatsInCreateRequest, String tagSuffix)
      throws Exception {
    int enquirySeats = seatsInCreateRequest == null ? 100 : seatsInCreateRequest;
    String tag = tagSuffix == null ? UUID.randomUUID().toString().substring(0, 8) : tagSuffix;
    String email = "enq-" + tag + "@example.com";
    mvc.perform(
            post("/api/public/enquiries")
                .contentType(MediaType.APPLICATION_JSON)
                .content(collegeEnquiryBody(email, "TPO", null, enquirySeats)))
        .andExpect(status().isOk());
    MvcResult listed =
        mvc.perform(get("/api/admin/enquiries").param("email", email).header("Authorization", "Bearer " + superToken))
            .andExpect(status().isOk())
            .andReturn();
    long enquiryId = json.readTree(listed.getResponse().getContentAsString()).get(0).get("id").asLong();
    String adminEmail = "admin-" + tag + "@college.example";
    LocalDateTime start = Time.now();
    LocalDateTime expires = start.plusYears(1);
    Map<String, Object> create = new java.util.LinkedHashMap<>();
    create.put("collegeName", "College " + tag);
    create.put("city", "Pune");
    create.put("state", "MH");
    create.put("courseId", courseId);
    if (seatsInCreateRequest != null) {
      create.put("seatsTotal", seatsInCreateRequest);
    }
    create.put("startsAt", start.toLocalDate().toString());
    create.put("expiresAt", expires.toLocalDate().toString());
    create.put("adminName", "Admin");
    create.put("adminEmail", adminEmail);
    String createBody = json.writeValueAsString(create);
    MvcResult created =
        mvc.perform(
                post("/api/admin/enquiries/" + enquiryId + "/create-college-licence")
                    .header("Authorization", "Bearer " + superToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(createBody))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode body = json.readTree(created.getResponse().getContentAsString());
    long licenceId = body.get("licenceId").asLong();
    var licence = licences.findById(licenceId).orElseThrow();
    return new CollegeSetup(tag, licenceId, licence, adminEmail);
  }

  private void readyCollegeAdmin(String email) {
    User user = users.findByEmail(email).orElseThrow();
    user.setPasswordHash(passwordEncoder.encode(PASSWORD));
    user.setMustChangePassword(false);
    user.setTwoFactorRequired(false);
    user.setTotpEnabled(false);
    users.save(user);
  }

  private void readyStudent(Long id) {
    User user = users.findById(id).orElseThrow();
    user.setPasswordHash(passwordEncoder.encode(PASSWORD));
    user.setMustChangePassword(false);
    users.save(user);
  }

  private String collegeEnquiryBody(
      String email, String designation, String designationOther, int studentsRequested)
      throws Exception {
    Map<String, Object> body = new java.util.LinkedHashMap<>();
    body.put("type", "COLLEGE");
    body.put("fullName", "College Contact");
    body.put("email", email);
    body.put("phone", "+91 90000 00001");
    body.put("organisation", "Test College");
    body.put("designation", designation);
    body.put("city", "Pune");
    body.put("state", "MH");
    body.put("courseId", courseId);
    body.put("studentsRequested", studentsRequested);
    body.put("message", "We need seats for our cohort.");
    body.put("consentVersion", CONSENT_VERSION);
    body.put("turnstileToken", "test-ok");
    if (designationOther != null) {
      body.put("designationOther", designationOther);
    }
    return json.writeValueAsString(body);
  }

  private record CollegeSetup(String tag, long licenceId, Licence licence, String adminEmail) {}
}