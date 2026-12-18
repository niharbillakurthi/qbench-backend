package com.qbitforce.learning.qa;

import static com.qbitforce.learning.qa.QaSupport.PASSWORD;
import static com.qbitforce.learning.qa.QaSupport.cookie;
import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static com.qbitforce.learning.qa.QaSupport.superAdmin;
import static com.qbitforce.learning.qa.QaSupport.tokenFor;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.security.Tokens;
import com.qbitforce.learning.users.RefreshToken;
import com.qbitforce.learning.users.RefreshTokenRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import com.qbitforce.learning.config.Time;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {"app.lockout.max-failures=3"})
@Transactional
class QaAdminLoginIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired RefreshTokenRepository refreshTokens;

  @BeforeEach
  void resetSuperAdminAccount() {
    resetSuperAdmin(users, passwordEncoder, false);
  }

  @Test
  void setupGateBlocksAdminDashboardUntilPasswordChanged() throws Exception {
    String access = tokenFor(mvc, json, superAdmin(users).getEmail());
    mvc.perform(get("/api/admin/dashboard").header("Authorization", "Bearer " + access))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.reason").value("SETUP_REQUIRED"));
  }

  @Test
  void wrongPasswordReturnsGenericMessage() throws Exception {
    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of("email", superAdmin(users).getEmail(), "password", "wrong-one"))))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.message").value("Email or password is incorrect"));
  }

  @Test
  void lockoutAfterMaxFailures() throws Exception {
    String email = superAdmin(users).getEmail();
    for (int i = 0; i < 3; i++) {
      mvc.perform(
              post("/api/auth/login")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      json.writeValueAsString(Map.of("email", email, "password", "wrong-one"))))
          .andExpect(status().isUnauthorized());
    }
    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
        .andExpect(status().isUnauthorized());
    User locked = users.findById(superAdmin(users).getId()).orElseThrow();
    org.junit.jupiter.api.Assertions.assertNotNull(locked.getLockedUntil());
  }

  @Test
  void logoutRejectsOldRefresh() throws Exception {
    resetSuperAdmin(users, passwordEncoder, true);
    String email = superAdmin(users).getEmail();
    MvcResult login =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
            .andExpect(status().isOk())
            .andReturn();
    String refresh = cookie(login, "qb_refresh");
    String csrf = cookie(login, "qb_csrf");

    mvc.perform(
            post("/api/auth/logout")
                .cookie(new Cookie("qb_refresh", refresh), new Cookie("qb_csrf", csrf))
                .header("X-CSRF-Token", csrf))
        .andExpect(status().isNoContent());

    mvc.perform(
            post("/api/auth/refresh")
                .cookie(new Cookie("qb_refresh", refresh), new Cookie("qb_csrf", csrf))
                .header("X-CSRF-Token", csrf))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void idleAdminSessionRejectedOnRefresh() throws Exception {
    resetSuperAdmin(users, passwordEncoder, true);
    String email = superAdmin(users).getEmail();
    MvcResult login =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
            .andExpect(status().isOk())
            .andReturn();
    String refresh = cookie(login, "qb_refresh");
    String csrf = cookie(login, "qb_csrf");
    RefreshToken row =
        refreshTokens.findByTokenHash(Tokens.sha256(refresh)).orElseThrow();
    row.setLastUsedAt(Time.now().minusMinutes(31));
    refreshTokens.saveAndFlush(row);

    mvc.perform(
            post("/api/auth/refresh")
                .cookie(new Cookie("qb_refresh", refresh), new Cookie("qb_csrf", csrf))
                .header("X-CSRF-Token", csrf))
        .andExpect(status().isUnauthorized());
  }

  @Nested
  @SpringBootTest
  @AutoConfigureMockMvc
  @ActiveProfiles("test")
  @Transactional
  @TestPropertySource(
      properties = {
        "app.rate-limit.enabled=true",
        "app.rate-limit.login-per-minute=3",
        "app.lockout.max-failures=100"
      })
  class RateLimitedLogin {

    @Autowired MockMvc rateMvc;
    @Autowired ObjectMapper rateJson;
    @Autowired UserRepository rateUsers;
    @Autowired PasswordEncoder ratePasswordEncoder;

    @Test
    void loginRateLimitReturns429() throws Exception {
      resetSuperAdmin(rateUsers, ratePasswordEncoder, true);
      String email = "rate-limit-" + java.util.UUID.randomUUID() + "@example.com";
      for (int i = 0; i < 3; i++) {
        rateMvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        rateJson.writeValueAsString(
                            Map.of("email", email, "password", "wrong-one"))))
            .andExpect(status().isUnauthorized());
      }
      rateMvc.perform(
              post("/api/auth/login")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      rateJson.writeValueAsString(
                          Map.of("email", email, "password", PASSWORD))))
          .andExpect(status().isTooManyRequests())
          .andExpect(jsonPath("$.reason").value("RATE_LIMIT"));
    }
  }
}