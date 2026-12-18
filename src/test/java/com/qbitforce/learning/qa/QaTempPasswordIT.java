package com.qbitforce.learning.qa;

import static com.qbitforce.learning.qa.QaSupport.STRONG_PASSWORD;
import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static com.qbitforce.learning.qa.QaSupport.superAdmin;
import static com.qbitforce.learning.qa.QaSupport.tokenFor;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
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
class QaTempPasswordIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder passwordEncoder;

  @BeforeEach
  void resetAdmin() {
    resetSuperAdmin(users, passwordEncoder, true);
  }

  @Test
  void createStudentTempPasswordGateAndChange() throws Exception {
    String email = "temp-" + UUID.randomUUID() + "@example.com";
    String adminToken = tokenFor(mvc, json, superAdmin(users).getEmail());

    MvcResult created =
        mvc.perform(
                post("/api/admin/students")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"email":"%s","name":"Temp Student"}
                        """
                            .formatted(email)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.shareCredentials.temporaryPassword").exists())
            .andReturn();

    String tempPassword =
        json.readTree(created.getResponse().getContentAsString())
            .path("shareCredentials")
            .path("temporaryPassword")
            .asText();
    assertNotNull(tempPassword);
    assertTrue(tempPassword.length() >= 12);

    User stored = users.findByEmail(email).orElseThrow();
    assertTrue(stored.isMustChangePassword());
    assertNotNull(stored.getTempPasswordExpiresAt());
    assertTrue(passwordEncoder.matches(tempPassword, stored.getPasswordHash()));

    MvcResult login =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(java.util.Map.of("email", email, "password", tempPassword))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").exists())
            .andExpect(jsonPath("$.user.mustChangePassword").value(true))
            .andReturn();
    String studentToken =
        json.readTree(login.getResponse().getContentAsString()).path("accessToken").asText();

    mvc.perform(get("/api/student/me/courses").header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.reason").value("PASSWORD_CHANGE_REQUIRED"));

    mvc.perform(
            post("/api/auth/change-password")
                .header("Authorization", "Bearer " + studentToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        java.util.Map.of("currentPassword", "", "newPassword", STRONG_PASSWORD))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.mustChangePassword").value(false));

    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(java.util.Map.of("email", email, "password", tempPassword))))
        .andExpect(status().isUnauthorized());

    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        java.util.Map.of("email", email, "password", STRONG_PASSWORD))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.mustChangePassword").value(false));
  }

  @Test
  void expiredTempPasswordRejectedAndResetRevokesSessions() throws Exception {
    String email = "exp-" + UUID.randomUUID() + "@example.com";
    String adminToken = tokenFor(mvc, json, superAdmin(users).getEmail());
    MvcResult created =
        mvc.perform(
                post("/api/admin/students")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\",\"name\":\"Exp Student\"}"))
            .andExpect(status().isOk())
            .andReturn();
    String tempPassword =
        json.readTree(created.getResponse().getContentAsString())
            .path("shareCredentials")
            .path("temporaryPassword")
            .asText();
    long studentId =
        json.readTree(created.getResponse().getContentAsString()).path("id").asLong();

    User user = users.findByEmail(email).orElseThrow();
    user.setTempPasswordExpiresAt(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC).minusDays(1));
    users.save(user);

    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(java.util.Map.of("email", email, "password", tempPassword))))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.reason").value("TEMP_PASSWORD_EXPIRED"));

    MvcResult reset =
        mvc.perform(
                post("/api/admin/students/" + studentId + "/reset-temporary-password")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.shareCredentials.temporaryPassword").exists())
            .andReturn();
    String nextTemp =
        json.readTree(reset.getResponse().getContentAsString())
            .path("shareCredentials")
            .path("temporaryPassword")
            .asText();

    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(java.util.Map.of("email", email, "password", nextTemp))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.mustChangePassword").value(true));
  }

  @Test
  void deleteStudentLoginRemovesAccount() throws Exception {
    String email = "del-" + UUID.randomUUID() + "@example.com";
    String adminToken = tokenFor(mvc, json, superAdmin(users).getEmail());
    MvcResult created =
        mvc.perform(
                post("/api/admin/students")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\",\"name\":\"Delete Me\"}"))
            .andExpect(status().isOk())
            .andReturn();
    long studentId =
        json.readTree(created.getResponse().getContentAsString()).path("id").asLong();
    String tempPassword =
        json.readTree(created.getResponse().getContentAsString())
            .path("shareCredentials")
            .path("temporaryPassword")
            .asText();

    mvc.perform(
            delete("/api/admin/students/" + studentId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isNoContent());

    assertTrue(users.findByEmail(email).isPresent());
    assertTrue(users.findByEmail(email).orElseThrow().getDeletedAt() != null);
    mvc.perform(get("/api/admin/students/" + studentId).header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isNotFound());
    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(java.util.Map.of("email", email, "password", tempPassword))))
        .andExpect(status().isUnauthorized());
  }
}
