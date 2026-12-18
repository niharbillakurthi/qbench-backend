package com.qbitforce.learning.qa;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.content.CourseRepository;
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
class QaSeriesCoursePageIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;

  private String adminToken;
  private long qBenchId;
  private int qBenchVersion;

  @BeforeEach
  void setUp() throws Exception {
    QaSupport.resetSuperAdmin(users, passwordEncoder, true);
    adminToken = QaSupport.tokenFor(mvc, json, QaSupport.superAdmin(users).getEmail());
    MvcResult adminCourse =
        mvc.perform(
                get("/api/admin/courses/" + courses.findBySlug("q-bench").orElseThrow().getId())
                    .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode row = json.readTree(adminCourse.getResponse().getContentAsString());
    qBenchId = row.get("id").asLong();
    qBenchVersion = row.get("version").asInt();
  }

  @Test
  void publicListReturnsFourSeriesCoursesInOrder() throws Exception {
    mvc.perform(get("/api/public/courses"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(4))
        .andExpect(jsonPath("$[0].seriesNumber").value(1))
        .andExpect(jsonPath("$[1].seriesNumber").value(2))
        .andExpect(jsonPath("$[2].seriesNumber").value(3))
        .andExpect(jsonPath("$[3].seriesNumber").value(4))
        .andExpect(jsonPath("$[0].seriesStatus").value("AVAILABLE"))
        .andExpect(jsonPath("$[1].seriesStatus").value("AVAILABLE"))
        .andExpect(jsonPath("$[2].seriesStatus").value("COMING_SOON"))
        .andExpect(jsonPath("$[3].seriesStatus").value("COMING_SOON"));
  }

  @Test
  void comingSoonCourseTreeHasNoNodes() throws Exception {
    mvc.perform(get("/api/public/courses/qbench-comm"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.course.seriesStatus").value("COMING_SOON"))
        .andExpect(jsonPath("$.nodes.length()").value(0))
        .andExpect(jsonPath("$.viewer.loggedIn").value(false));
  }

  @Test
  void benchTourUrlRejectsExternalAndJavascript() throws Exception {
    mvc.perform(
            put("/api/admin/courses/" + qBenchId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(baseBody(qBenchVersion, "https://evil.com")))
        .andExpect(status().isBadRequest());

    mvc.perform(
            put("/api/admin/courses/" + qBenchId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(baseBody(qBenchVersion, "javascript:alert(1)")))
        .andExpect(status().isBadRequest());
  }

  @Test
  void benchTourUrlAllowsSameSitePath() throws Exception {
    mvc.perform(
            put("/api/admin/courses/" + qBenchId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(baseBody(qBenchVersion, "/bench-tour")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.benchTourUrl").value("/bench-tour"));
  }

  @Test
  void adminTaglineAndFaqShowOnPublicCourse() throws Exception {
    mvc.perform(
            put("/api/admin/courses/" + qBenchId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    baseBody(
                        qBenchVersion,
                        "/bench-tour",
                        "\"tagline\":\"Lab-tested marketing headline\","
                            + "\"faq\":[{\"question\":\"Who is this for?\",\"answer\":\"UG and PG microwave students.\"}]")))
        .andExpect(status().isOk());

    mvc.perform(get("/api/public/courses/q-bench"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.course.tagline").value("Lab-tested marketing headline"))
        .andExpect(jsonPath("$.course.faq[0].question").value("Who is this for?"));
  }

  private String baseBody(int version, String benchTourUrl) {
    return baseBody(version, benchTourUrl, "");
  }

  private String baseBody(int version, String benchTourUrl, String seriesExtra) {
    String extra = seriesExtra == null || seriesExtra.isBlank() ? "" : seriesExtra + ",";
    return """
        {
          "title": "Q Bench",
          "slug": "q-bench",
          "subtitle": "",
          "description": "Design, fabricate and measure resonators on the Q Bench workstation.",
          "coverMediaId": null,
          "level": null,
          "estimatedHours": null,
          "productTag": "Q Bench",
          "freePreviewModuleId": null,
          "introVideoType": "NONE",
          "version": %d,
          "seriesPage": {
            %s
            "benchTourUrl": "%s"
          }
        }
        """
        .formatted(version, extra, benchTourUrl);
  }
}