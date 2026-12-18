package com.qbitforce.learning.qa;

import static com.qbitforce.learning.qa.QaSupport.PASSWORD;
import static com.qbitforce.learning.qa.QaSupport.account;
import static com.qbitforce.learning.qa.QaSupport.cookie;
import static com.qbitforce.learning.qa.QaSupport.cookieHeader;
import static com.qbitforce.learning.qa.QaSupport.jwtPayload;
import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static com.qbitforce.learning.qa.QaSupport.superAdmin;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import jakarta.servlet.http.Cookie;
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
class QaTokensSessionsIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired RoleRepository roles;
  @Autowired PasswordEncoder passwordEncoder;

  @BeforeEach
  void resetAccount() {
    resetSuperAdmin(users, passwordEncoder, true);
  }

  @Test
  void refreshMissingCsrfForbidden() throws Exception {
    MvcResult login = loginAdmin();
    String refresh = cookie(login, "qb_refresh");
    mvc.perform(post("/api/auth/refresh").cookie(new Cookie("qb_refresh", refresh)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.reason").value("CSRF"));
  }

  @Test
  void refreshWrongCsrfForbidden() throws Exception {
    MvcResult login = loginAdmin();
    String refresh = cookie(login, "qb_refresh");
    String csrf = cookie(login, "qb_csrf");
    mvc.perform(
            post("/api/auth/refresh")
                .cookie(new Cookie("qb_refresh", refresh), new Cookie("qb_csrf", csrf))
                .header("X-CSRF-Token", "not-the-cookie"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.reason").value("CSRF"));
  }

  @Test
  void sessionCookiesHttpOnlySameSiteAndPath() throws Exception {
    MvcResult login = loginAdmin();
    String refreshSetCookie = cookieHeader(login, "qb_refresh");
    String csrfSetCookie = cookieHeader(login, "qb_csrf");
    assertTrue(refreshSetCookie.toLowerCase().contains("httponly"));
    assertTrue(refreshSetCookie.contains("SameSite=Strict"));
    assertTrue(refreshSetCookie.contains("Path=/api/auth"));
    assertTrue(csrfSetCookie.contains("SameSite=Strict"));
    assertTrue(csrfSetCookie.contains("Path=/"));
  }

  @Test
  void jwtPayloadContainsSidClaim() throws Exception {
    MvcResult login = loginAdmin();
    String access =
        json.readTree(login.getResponse().getContentAsString()).get("accessToken").asText();
    assertTrue(jwtPayload(access).contains("\"sid\""));
  }

  @Test
  void secondStudentLoginInvalidatesFirstSessionWithSessionReplaced() throws Exception {
    User student =
        account(
            users,
            roles,
            passwordEncoder,
            "device-" + UUID.randomUUID() + "@example.com",
            "STUDENT");
    String email = student.getEmail();

    MvcResult first =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
            .andExpect(status().isOk())
            .andReturn();
    String firstAccess =
        json.readTree(first.getResponse().getContentAsString()).get("accessToken").asText();
    String firstRefresh = cookie(first, "qb_refresh");
    String firstCsrf = cookie(first, "qb_csrf");

    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
        .andExpect(status().isOk());

    mvc.perform(
            post("/api/auth/refresh")
                .cookie(new Cookie("qb_refresh", firstRefresh), new Cookie("qb_csrf", firstCsrf))
                .header("X-CSRF-Token", firstCsrf))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.reason").value("SESSION_REPLACED"));

    mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + firstAccess))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.reason").value("SESSION_REPLACED"));
  }

  @Test
  void adminSecondLoginKeepsFirstRefresh() throws Exception {
    String email = superAdmin(users).getEmail();
    MvcResult first =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
            .andExpect(status().isOk())
            .andReturn();
    String firstRefresh = cookie(first, "qb_refresh");
    String firstCsrf = cookie(first, "qb_csrf");

    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
        .andExpect(status().isOk());

    mvc.perform(
            post("/api/auth/refresh")
                .cookie(new Cookie("qb_refresh", firstRefresh), new Cookie("qb_csrf", firstCsrf))
                .header("X-CSRF-Token", firstCsrf))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.accessToken").exists());
  }

  private MvcResult loginAdmin() throws Exception {
    return mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of("email", superAdmin(users).getEmail(), "password", PASSWORD))))
        .andExpect(status().isOk())
        .andReturn();
  }
}
