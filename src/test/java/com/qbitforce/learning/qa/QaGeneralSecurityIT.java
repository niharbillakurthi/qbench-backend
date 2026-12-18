package com.qbitforce.learning.qa;

import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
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
class QaGeneralSecurityIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder passwordEncoder;

  @BeforeEach
  void reset() {
    resetSuperAdmin(users, passwordEncoder, true);
  }

  @Test
  void securityHeadersPresent() throws Exception {
    MvcResult result = mvc.perform(get("/api/public/courses/q-bench")).andExpect(status().isOk()).andReturn();
    assertNotNull(result.getResponse().getHeader("X-Content-Type-Options"));
    assertNotNull(result.getResponse().getHeader("X-Frame-Options"));
    assertNotNull(result.getResponse().getHeader("Referrer-Policy"));
    assertNotNull(result.getResponse().getHeader("Content-Security-Policy"));
    assertNotNull(result.getResponse().getHeader("Permissions-Policy"));
  }

  @Test
  void corsRejectsEvilOrigin() throws Exception {
    MvcResult result =
        mvc.perform(
                options("/api/auth/login")
                    .header("Origin", "https://evil.example")
                    .header("Access-Control-Request-Method", "POST"))
            .andReturn();
    String allowOrigin = result.getResponse().getHeader("Access-Control-Allow-Origin");
    assertTrue(allowOrigin == null || !allowOrigin.equals("https://evil.example"));
  }

  @Test
  void errorBodyDoesNotLeakStackTraces() throws Exception {
    MvcResult badLogin =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"not-an-email\",\"password\":\"x\"}"))
            .andExpect(status().isBadRequest())
            .andReturn();
    String body = badLogin.getResponse().getContentAsString();
    assertFalse(body.contains("at com.qbitforce"));
    assertFalse(body.toLowerCase().contains("stacktrace"));
  }
}