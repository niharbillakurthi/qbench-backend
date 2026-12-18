package com.qbitforce.learning.qa;

import static com.qbitforce.learning.qa.QaSupport.CONSENT_VERSION;
import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.content.CourseRepository;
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
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class QaEnquirySecurityIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;

  private long courseId;

  @BeforeEach
  void reset() {
    resetSuperAdmin(users, passwordEncoder, true);
    courseId =
        courses
            .findBySlug("q-bench")
            .or(() -> courses.findBySlug("qbench"))
            .map(course -> course.getId())
            .orElseThrow();
  }

  @Test
  void honeypotWebsiteRejected() throws Exception {
    String email = "honeypot-" + UUID.randomUUID() + "@example.com";
    mvc.perform(
            post("/api/public/enquiries")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "type":"INDIVIDUAL",
                      "fullName":"Bot",
                      "email":"%s",
                      "phone":"+91 90000 00000",
                      "roleLabel":"student",
                      "courseId":%d,
                      "consentVersion":"%s",
                      "website":"http://spam.example",
                      "turnstileToken":"test-ok"
                    }"""
                        .formatted(email, courseId, CONSENT_VERSION)))
        .andExpect(status().isBadRequest());
  }

  @Test
  void overlongFieldsRejected() throws Exception {
    String email = "long-" + UUID.randomUUID() + "@example.com";
    String longName = "N".repeat(121);
    mvc.perform(
            post("/api/public/enquiries")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "type":"INDIVIDUAL",
                      "fullName":"%s",
                      "email":"%s",
                      "phone":"+91 90000 00000",
                      "roleLabel":"student",
                      "courseId":%d,
                      "consentVersion":"%s",
                      "turnstileToken":"test-ok"
                    }"""
                        .formatted(longName, email, courseId, CONSENT_VERSION)))
        .andExpect(status().isBadRequest());
  }

  @Test
  void sqliPayloadDoesNotReturn500() throws Exception {
    String email = "sqli-" + UUID.randomUUID() + "@example.com";
    MvcResult result =
        mvc.perform(
                post("/api/public/enquiries")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "type":"INDIVIDUAL",
                          "fullName":"' OR 1=1; DROP TABLE enquiries; --",
                          "email":"%s",
                          "phone":"+91 90000 00000",
                          "roleLabel":"student",
                          "courseId":%d,
                          "consentVersion":"%s",
                          "message":"' UNION SELECT * FROM users --",
                          "turnstileToken":"test-ok"
                        }"""
                            .formatted(email, courseId, CONSENT_VERSION)))
            .andReturn();
    int status = result.getResponse().getStatus();
    assertFalse(status >= 500, "expected client error or success, got " + status);
    String body = result.getResponse().getContentAsString().toLowerCase();
    assertFalse(body.contains("stacktrace"));
    assertFalse(body.contains("exception"));
  }
}