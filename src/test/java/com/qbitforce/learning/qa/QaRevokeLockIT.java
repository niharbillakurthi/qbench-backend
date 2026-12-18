package com.qbitforce.learning.qa;

import static com.qbitforce.learning.qa.QaSupport.STRONG_PASSWORD;
import static com.qbitforce.learning.qa.QaSupport.enquiryBody;
import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static com.qbitforce.learning.qa.QaSupport.superAdmin;
import static com.qbitforce.learning.qa.QaSupport.tokenFor;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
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

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class QaRevokeLockIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;

  @BeforeEach
  void resetAdmin() {
    resetSuperAdmin(users, passwordEncoder, true);
  }

  @Test
  void revokePublishesSseAndLocksContent() throws Exception {
    long courseId =
        courses
            .findBySlug("q-bench")
            .or(() -> courses.findBySlug("qbench"))
            .map(course -> course.getId())
            .orElseThrow();
    String email = "revoke-" + UUID.randomUUID() + "@example.com";
    mvc.perform(
            post("/api/public/enquiries")
                .contentType(MediaType.APPLICATION_JSON)
                .content(enquiryBody(email, courseId)))
        .andExpect(status().isOk());

    String adminToken = tokenFor(mvc, json, superAdmin(users).getEmail());
    MvcResult listed =
        mvc.perform(
                get("/api/admin/enquiries")
                    .param("email", email)
                    .header("Authorization", "Bearer " + adminToken))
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
    String tempPassword =
        json.readTree(granted.getResponse().getContentAsString())
            .path("shareCredentials")
            .path("temporaryPassword")
            .asText();

    MvcResult login =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            java.util.Map.of("email", email, "password", tempPassword))))
            .andExpect(status().isOk())
            .andReturn();
    String studentToken =
        json.readTree(login.getResponse().getContentAsString()).path("accessToken").asText();

    mvc.perform(
            post("/api/auth/change-password")
                .header("Authorization", "Bearer " + studentToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        java.util.Map.of("currentPassword", "", "newPassword", STRONG_PASSWORD))))
        .andExpect(status().isOk());

    MvcResult login2 =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            java.util.Map.of("email", email, "password", STRONG_PASSWORD))))
            .andExpect(status().isOk())
            .andReturn();
    studentToken =
        json.readTree(login2.getResponse().getContentAsString()).path("accessToken").asText();

    mvc.perform(
            get("/api/student/events")
                .header("Authorization", "Bearer " + studentToken)
                .accept(MediaType.TEXT_EVENT_STREAM))
        .andExpect(request().asyncStarted());

    MvcResult detail =
        mvc.perform(
                get("/api/admin/students")
                    .param("q", email)
                    .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn();
    long studentId = json.readTree(detail.getResponse().getContentAsString()).get(0).get("id").asLong();
    MvcResult studentDetail =
        mvc.perform(
                get("/api/admin/students/" + studentId).header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode grants =
        json.readTree(studentDetail.getResponse().getContentAsString()).path("grants");
    long grantId = grants.get(0).get("id").asLong();

    long t0 = System.currentTimeMillis();
    mvc.perform(
            put("/api/admin/students/grants/" + grantId + "/revoke")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());

    mvc.perform(
            get("/api/student/access/q-bench").header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hasAccess").value(false));
    assertTrue(System.currentTimeMillis() - t0 < 1500, "revoke + access check should finish within 1.5s");
  }
}
