package com.qbitforce.learning;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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
class ContentBlocksIT {

  private static final String PASSWORD = "Correct-Horse-Battery";

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;

  private Long courseId;

  @BeforeEach
  void unlock() {
    User user = superAdmin();
    user.setPasswordHash(passwordEncoder.encode(PASSWORD));
    user.setMustChangePassword(false);
    user.setTwoFactorRequired(false);
    user.setTotpEnabled(false);
    users.save(user);
    courseId = courses.findBySlug("q-bench").orElseThrow().getId();
  }

  @Test
  void hiddenBlocksStayOutOfPublicResponse() throws Exception {
    String token = tokenFor(superAdmin().getEmail());
    long id = createModule(token, "Hidden demo");
    putDraft(
            token,
            id,
            "[{\"type\":\"callout\",\"tone\":\"tip\",\"text\":\"Visible\"},{\"type\":\"callout\",\"tone\":\"info\",\"text\":\"Secret\",\"hidden\":true}]")
        .andExpect(status().isOk());
    mvc.perform(post(mod() + "/" + id + "/content/publish").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(post(mod() + "/" + id + "/publish").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    MvcResult page =
        mvc.perform(get("/api/public/courses/q-bench/modules/by-path/hidden-demo"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.module.blocks.length()").value(1))
            .andExpect(jsonPath("$.module.blocks[0].text").value("Visible"))
            .andReturn();
    assertTrue(!page.getResponse().getContentAsString().contains("Secret"));
  }

  @Test
  void versionConflictAndRestore() throws Exception {
    String token = tokenFor(superAdmin().getEmail());
    long id = createModule(token, "Versioned");
    int version = version(token, id);
    putDraft(token, id, "[{\"type\":\"callout\",\"tone\":\"info\",\"text\":\"One\"}]", version)
        .andExpect(status().isOk());
    putDraft(token, id, "[{\"type\":\"callout\",\"tone\":\"info\",\"text\":\"Two\"}]", version)
        .andExpect(status().isConflict());
    int next = version(token, id);
    putDraft(token, id, "[{\"type\":\"callout\",\"tone\":\"info\",\"text\":\"Two\"}]", next)
        .andExpect(status().isOk());
    mvc.perform(
            post(mod() + "/" + id + "/content/publish")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    MvcResult versions =
        mvc.perform(
                get(mod() + "/" + id + "/content/versions")
                    .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn();
    int oldest =
        json.readTree(versions.getResponse().getContentAsString()).get(0).get("version").asInt();
    // list is desc; restore an older published/draft version if present
    JsonNode list = json.readTree(versions.getResponse().getContentAsString());
    int restore = list.get(list.size() - 1).get("version").asInt();
    mvc.perform(
            post(mod() + "/" + id + "/content/versions/" + restore + "/restore")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.draftVersion").value(org.hamcrest.Matchers.greaterThan(oldest - 1)));
  }

  @Test
  void rejectsOversizedDocument() throws Exception {
    String token = tokenFor(superAdmin().getEmail());
    long id = createModule(token, "Huge");
    String paragraph = "x".repeat(4000);
    String blocks =
        IntStream.range(0, 140)
            .mapToObj(
                i ->
                    "{\"type\":\"text\",\"blocks\":[{\"type\":\"paragraph\",\"text\":\""
                        + paragraph
                        + "\"}]}")
            .collect(Collectors.joining(",", "[", "]"));
    putDraft(token, id, blocks).andExpect(status().isBadRequest());
  }

  private org.springframework.test.web.servlet.ResultActions putDraft(
      String token, long id, String blocksJson) throws Exception {
    return putDraft(token, id, blocksJson, version(token, id));
  }

  private org.springframework.test.web.servlet.ResultActions putDraft(
      String token, long id, String blocksJson, int rowVersion) throws Exception {
    return mvc.perform(
        put(mod() + "/" + id + "/content/draft")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"rowVersion\":" + rowVersion + ",\"blocks\":" + blocksJson + "}"));
  }

  private String mod() {
    return "/api/admin/courses/" + courseId + "/modules";
  }

  private long createModule(String token, String title) throws Exception {
    MvcResult result =
        mvc.perform(
                post(mod())
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"parentId\":null,\"title\":\"" + title + "\"}"))
            .andExpect(status().isOk())
            .andReturn();
    return json.readTree(result.getResponse().getContentAsString()).get("id").asLong();
  }

  private int version(String token, long id) throws Exception {
    MvcResult result =
        mvc.perform(get(mod() + "/" + id).header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn();
    return json.readTree(result.getResponse().getContentAsString()).get("rowVersion").asInt();
  }

  private String tokenFor(String email) throws Exception {
    MvcResult result =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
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
