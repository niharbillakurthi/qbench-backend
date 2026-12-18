package com.qbitforce.learning.qa;

import static com.qbitforce.learning.auth.AuthService.GENERIC_ACCOUNT_MESSAGE;
import static com.qbitforce.learning.qa.QaSupport.STRONG_PASSWORD;
import static com.qbitforce.learning.qa.QaSupport.account;
import static com.qbitforce.learning.qa.QaSupport.enquiryBody;
import static com.qbitforce.learning.qa.QaSupport.inviteTokenFromLink;
import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static com.qbitforce.learning.qa.QaSupport.superAdmin;
import static com.qbitforce.learning.qa.QaSupport.tokenFor;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.settings.SiteSetting;
import com.qbitforce.learning.settings.SiteSettingRepository;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import dev.samstevens.totp.code.DefaultCodeGenerator;
import dev.samstevens.totp.code.HashingAlgorithm;
import dev.samstevens.totp.time.SystemTimeProvider;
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
class QaStudentAccountsIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired RoleRepository roles;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;
  @Autowired SiteSettingRepository settings;

  private long courseId;

  @BeforeEach
  void resetAccounts() {
    resetSuperAdmin(users, passwordEncoder, true);
    courseId =
        courses
            .findBySlug("q-bench")
            .or(() -> courses.findBySlug("qbench"))
            .map(course -> course.getId())
            .orElseThrow();
  }

  @Test
  void enquiryGrantAccessHappyPath() throws Exception {
    String email = "grant-" + UUID.randomUUID() + "@example.com";
    mvc.perform(
            post("/api/public/enquiries")
                .contentType(MediaType.APPLICATION_JSON)
                .content(enquiryBody(email, courseId)))
        .andExpect(status().isOk());

    String adminToken = tokenFor(mvc, json, superAdmin(users).getEmail());
    MvcResult listed =
        mvc.perform(
                get("/api/admin/enquiries").param("email", email).header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode rows = json.readTree(listed.getResponse().getContentAsString());
    long enquiryId = rows.get(0).get("id").asLong();

    mvc.perform(
            post("/api/admin/enquiries/" + enquiryId + "/grant-access")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCESS_GRANTED"))
        .andExpect(jsonPath("$.shareCredentials.temporaryPassword").exists());

    mvc.perform(
            post("/api/admin/enquiries/" + enquiryId + "/decline-access")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"Not a fit for this cohort\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("NOT_PROCEEDING"));
  }

  @Test
  void inviteStatusAndSetPasswordWeakVsStrong() throws Exception {
    String email = "invite-" + UUID.randomUUID() + "@example.com";
    mvc.perform(
            post("/api/public/enquiries")
                .contentType(MediaType.APPLICATION_JSON)
                .content(enquiryBody(email, courseId)))
        .andExpect(status().isOk());

    String adminToken = tokenFor(mvc, json, superAdmin(users).getEmail());
    // Invite links are off by default until SMTP is ready; enable for this legacy path test.
    SiteSetting invite = settings.findById("inviteLinksEnabled").orElseGet(SiteSetting::new);
    invite.setKey("inviteLinksEnabled");
    invite.setValue("true");
    invite.setUpdatedAt(Time.now());
    settings.save(invite);

    MvcResult listed =
        mvc.perform(
                get("/api/admin/enquiries").param("email", email).header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn();
    long enquiryId = json.readTree(listed.getResponse().getContentAsString()).get(0).get("id").asLong();
    MvcResult granted =
        mvc.perform(
                post("/api/admin/enquiries/" + enquiryId + "/grant-access")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{}"))
            .andExpect(status().isOk())
            .andReturn();
    String inviteLink =
        json.readTree(granted.getResponse().getContentAsString())
            .get("shareCredentials")
            .get("inviteLink")
            .asText();
    String token = inviteTokenFromLink(inviteLink);

    mvc.perform(get("/api/auth/invite/status").param("token", token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.valid").value(true))
        .andExpect(jsonPath("$.purpose").value("INVITE"));

    mvc.perform(
            post("/api/auth/set-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of("token", token, "password", "password1234"))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.reason").value("PASSWORD"));

    mvc.perform(
            post("/api/auth/set-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(Map.of("token", token, "password", STRONG_PASSWORD))))
        .andExpect(status().isNoContent());
  }

  @Test
  void forgotPasswordGenericResponse() throws Exception {
    mvc.perform(
            post("/api/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"nobody@example.com\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value(GENERIC_ACCOUNT_MESSAGE));

    User known = account(users, roles, passwordEncoder, "known-" + UUID.randomUUID() + "@example.com", "STUDENT");
    mvc.perform(
            post("/api/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + known.getEmail() + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value(GENERIC_ACCOUNT_MESSAGE));
  }

  @Test
  void studentTwoFactorEnable() throws Exception {
    User student =
        account(users, roles, passwordEncoder, "2fa-" + UUID.randomUUID() + "@example.com", "STUDENT");
    String access = tokenFor(mvc, json, student.getEmail());

    MvcResult setup =
        mvc.perform(get("/api/auth/2fa/setup").header("Authorization", "Bearer " + access))
            .andExpect(status().isOk())
            .andReturn();
    String secret =
        secretFrom(json.readTree(setup.getResponse().getContentAsString()).get("otpauthUri").asText());
    String code =
        new DefaultCodeGenerator(HashingAlgorithm.SHA1)
            .generate(secret, Math.floorDiv(new SystemTimeProvider().getTime(), 30));

    mvc.perform(
            post("/api/auth/2fa/enable")
                .header("Authorization", "Bearer " + access)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.recoveryCodes.length()").value(8))
        .andExpect(jsonPath("$.user.totpEnabled").value(true));
  }

  @Test
  void disableTwoFactorEndpointMissing() throws Exception {
    User student =
        account(users, roles, passwordEncoder, "disable-" + UUID.randomUUID() + "@example.com", "STUDENT");
    String access = tokenFor(mvc, json, student.getEmail());
    mvc.perform(
            post("/api/auth/2fa/disable")
                .header("Authorization", "Bearer " + access)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden());
  }

  private static String secretFrom(String uri) {
    String query = uri.substring(uri.indexOf('?') + 1);
    for (String part : query.split("&")) {
      if (part.startsWith("secret=")) {
        return part.substring("secret=".length());
      }
    }
    throw new IllegalStateException("missing secret");
  }
}