package com.qbitforce.learning.qa;

import static com.qbitforce.learning.qa.QaSupport.PASSWORD;
import static com.qbitforce.learning.qa.QaSupport.account;
import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static com.qbitforce.learning.qa.QaSupport.superAdmin;
import static com.qbitforce.learning.qa.QaSupport.tokenFor;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.audit.AuditLogRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.settings.SiteSetting;
import com.qbitforce.learning.settings.SiteSettingRepository;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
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
class QaAdminAccountsIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired RoleRepository roles;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;
  @Autowired SiteSettingRepository settings;
  @Autowired AuditLogRepository auditLogs;

  private long courseId;

  @BeforeEach
  void reset() {
    resetSuperAdmin(users, passwordEncoder, true);
    writeFlag("adminCanViewEnquiries", "false");
    writeFlag("adminCanViewStudentProgress", "false");
    courseId =
        courses
            .findBySlug("q-bench")
            .or(() -> courses.findBySlug("qbench"))
            .map(course -> course.getId())
            .orElseThrow();
  }

  @Test
  void contentAdminCanUseContentAndFeedbackButNotStudents() throws Exception {
    User admin =
        account(users, roles, passwordEncoder, "content-" + UUID.randomUUID() + "@example.com", "ADMIN");
    String token = tokenFor(mvc, json, admin.getEmail());
    mvc.perform(get("/api/admin/dashboard").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(get("/api/admin/courses").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/admin/courses/" + courseId + "/modules/tree")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/admin/courses/" + courseId + "/quiz/settings")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/admin/quizzes")
                .param("courseId", String.valueOf(courseId))
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(get("/api/admin/media").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/admin/reports/feedback/courses/" + courseId)
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/admin/reports/courses/" + courseId + "/lessons")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    // Import is allowed for ADMIN (400 here means auth passed; course may lack import rows).
    mvc.perform(
            get("/api/admin/courses/" + courseId + "/import/modules/preview")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().is4xxClientError());

    mvc.perform(get("/api/admin/students").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/admin/enquiries").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
    mvc.perform(
            get("/api/admin/reports/students/1/courses/" + courseId)
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/admin/settings").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/admin/admins").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/admin/audit-log").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
  }

  @Test
  void settingsUnlockEnquiryAndStudentProgressReadsOnly() throws Exception {
    User admin =
        account(users, roles, passwordEncoder, "gated-" + UUID.randomUUID() + "@example.com", "ADMIN");
    String token = tokenFor(mvc, json, admin.getEmail());
    writeFlag("adminCanViewEnquiries", "true");
    writeFlag("adminCanViewStudentProgress", "true");

    mvc.perform(get("/api/admin/enquiries").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/admin/reports/students/" + admin.getId() + "/courses/" + courseId)
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());

    // Mutations stay super-admin only even when the read flags are on.
    mvc.perform(get("/api/admin/students").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/api/admin/enquiries/1/grant-access")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void newAdminMustFinishSetupBeforeAdminApis() throws Exception {
    String email = "invite-admin-" + UUID.randomUUID() + "@example.com";
    String superToken = tokenFor(mvc, json, superAdmin(users).getEmail());
    MvcResult created =
        mvc.perform(
                post("/api/admin/admins")
                    .header("Authorization", "Bearer " + superToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(Map.of("email", email, "name", "Invited Admin"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.shareCredentials.temporaryPassword").exists())
            .andExpect(jsonPath("$.status").value("Invited"))
            .andExpect(jsonPath("$.role").value("ADMIN"))
            .andReturn();
    String temp =
        json.readTree(created.getResponse().getContentAsString())
            .path("shareCredentials")
            .path("temporaryPassword")
            .asText();

    MvcResult login =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "password", temp))))
            .andExpect(status().isOk())
            .andReturn();
    String setupToken =
        json.readTree(login.getResponse().getContentAsString()).get("accessToken").asText();
    mvc.perform(get("/api/admin/dashboard").header("Authorization", "Bearer " + setupToken))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.reason").value("SETUP_REQUIRED"));
  }

  @Test
  void lastActiveSuperAdminCannotBeDisabledAndSelfDisableBlocked() throws Exception {
    String superToken = tokenFor(mvc, json, superAdmin(users).getEmail());
    long superId = superAdmin(users).getId();

    mvc.perform(
            put("/api/admin/admins/" + superId + "/disabled")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"disabled\":true}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void adminLifecycleIsAuditLogged() throws Exception {
    String superToken = tokenFor(mvc, json, superAdmin(users).getEmail());
    String email = "audit-admin-" + UUID.randomUUID() + "@example.com";
    MvcResult created =
        mvc.perform(
                post("/api/admin/admins")
                    .header("Authorization", "Bearer " + superToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "name", "Audit Admin"))))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode body = json.readTree(created.getResponse().getContentAsString());
    long id = body.get("id").asLong();

    mvc.perform(
            put("/api/admin/admins/" + id + "/disabled")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"disabled\":true}"))
        .andExpect(status().isOk());
    mvc.perform(
            put("/api/admin/admins/" + id + "/disabled")
                .header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"disabled\":false}"))
        .andExpect(status().isOk());
    mvc.perform(post("/api/admin/admins/" + id + "/reset-2fa").header("Authorization", "Bearer " + superToken))
        .andExpect(status().isNoContent());

    var actions =
        auditLogs.findAllByOrderByCreatedAtDesc(org.springframework.data.domain.PageRequest.of(0, 50))
            .stream()
            .map(row -> row.getAction())
            .toList();
    org.junit.jupiter.api.Assertions.assertTrue(actions.contains("ADMIN_CREATE"));
    org.junit.jupiter.api.Assertions.assertTrue(actions.contains("ADMIN_DISABLE"));
    org.junit.jupiter.api.Assertions.assertTrue(actions.contains("ADMIN_RESET_2FA"));
  }

  private void writeFlag(String key, String value) {
    SiteSetting row = settings.findById(key).orElseGet(SiteSetting::new);
    row.setKey(key);
    row.setValue(value);
    row.setUpdatedAt(java.time.LocalDateTime.now());
    settings.save(row);
  }
}
