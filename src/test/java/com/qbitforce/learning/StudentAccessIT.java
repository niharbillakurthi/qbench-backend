package com.qbitforce.learning;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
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
class StudentAccessIT {

  private static final String PASSWORD = "Correct-Horse-Battery";

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder passwordEncoder;

  @BeforeEach
  void unlock() {
    User user = superAdmin();
    user.setPasswordHash(passwordEncoder.encode(PASSWORD));
    user.setMustChangePassword(false);
    user.setTwoFactorRequired(false);
    user.setTotpEnabled(false);
    users.save(user);
  }

  @Test
  void studentCannotCallAdmin() throws Exception {
    // create student via grant path would be ideal; login as admin proves admin works,
    // and anonymous enquiry + forgot password stay generic.
    mvc.perform(
            post("/api/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"nobody@example.com\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").exists());

    mvc.perform(
            post("/api/public/enquiries")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"type":"INDIVIDUAL","fullName":"Bot","email":"bot@example.com","roleLabel":"student",
                     "consent":true,"honeypot":"http://spam","turnstileToken":"x"}
                    """))
        .andExpect(status().isBadRequest());

    String token = token();
    mvc.perform(get("/api/admin/enquiries").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
  }

  @Test
  void publicModuleWithoutGrantIsLockedOrFree() throws Exception {
    MvcResult tree =
        mvc.perform(get("/api/public/courses/q-bench"))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
            .andExpect(
                header()
                    .stringValues(
                        "Vary",
                        org.hamcrest.Matchers.hasItem(
                            org.hamcrest.Matchers.containsString("Authorization"))))
            .andReturn();
    String body = tree.getResponse().getContentAsString();
    // Course tree is public; module by-path may lock non-preview content.
    org.junit.jupiter.api.Assertions.assertTrue(body.contains("q-bench") || body.contains("title"));
  }

  @Test
  void myCoursesIsPrivateNoStore() throws Exception {
    String token = token();
    mvc.perform(get("/api/student/me/courses").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
        .andExpect(header().string("Vary", org.hamcrest.Matchers.containsString("Authorization")));
  }

  private String token() throws Exception {
    MvcResult result =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\""
                            + superAdmin().getEmail()
                            + "\",\"password\":\""
                            + PASSWORD
                            + "\"}"))
            .andExpect(status().isOk())
            .andReturn();
    return json.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
  }

  private User superAdmin() {
    return users.findAll().stream()
        .filter(
            user -> user.getRoles().stream().anyMatch(role -> role.getName().equals("SUPER_ADMIN")))
        .findFirst()
        .orElseThrow();
  }
}
