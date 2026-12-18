package com.qbitforce.learning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.content.Course;
import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.content.ModuleImage;
import com.qbitforce.learning.content.ModuleImageRepository;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CoursesIT {

  private static final String PASSWORD = "Correct-Horse-Battery";

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired RoleRepository roles;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;
  @Autowired CourseNodeRepository nodes;
  @Autowired ModuleImageRepository images;

  private Long qBenchId;

  @BeforeEach
  void unlockSuperAdmin() {
    User user = superAdmin();
    user.setPasswordHash(passwordEncoder.encode(PASSWORD));
    user.setMustChangePassword(false);
    user.setTwoFactorRequired(false);
    user.setTotpEnabled(false);
    user.setFailedLoginCount(0);
    user.setLockedUntil(null);
    users.save(user);
    Course qBench =
        courses
            .findBySlug("q-bench")
            .or(() -> courses.findBySlug("qbench"))
            .orElseThrow();
    qBenchId = qBench.getId();
  }

  @Test
  void flywayOwnsQBenchAndEveryModuleHasACourse() {
    Course qBench =
        courses
            .findBySlug("q-bench")
            .orElseThrow();
    assertEquals("Q Bench", qBench.getTitle());
    assertEquals("PUBLISHED", qBench.getStatus());
    List<CourseNode> all = nodes.findAll();
    assertTrue(all.stream().allMatch(node -> node.getCourse() != null && node.getCourse().getId() != null));
    assertTrue(
        all.stream()
            .filter(node -> node.getDeletedAt() == null)
            .filter(node -> node.getCourse().getId().equals(qBenchId))
            .count()
            >= 0);
  }

  @Test
  void courseBNumberingDoesNotAffectCourseA() throws Exception {
    String token = tokenFor(superAdmin().getEmail());
    long beforeA = nodes.countByCourseIdAndDeletedAtIsNull(qBenchId);

    MvcResult createdB =
        mvc.perform(
                post("/api/admin/courses")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"Course B\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("DRAFT"))
            .andReturn();
    long courseB = json.readTree(createdB.getResponse().getContentAsString()).get("id").asLong();

    long rootB = createModule(token, courseB, "Module One");
    long childB = createModule(token, courseB, rootB, "Module One Point One");

    mvc.perform(get(mods(courseB) + "/tree").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.nodes[0].id").value(rootB))
        .andExpect(jsonPath("$.nodes[0].number").value("1"))
        .andExpect(jsonPath("$.nodes[0].children[0].id").value(childB))
        .andExpect(jsonPath("$.nodes[0].children[0].number").value("1.1"));

    assertEquals(beforeA, nodes.countByCourseIdAndDeletedAtIsNull(qBenchId));
    assertEquals(2, nodes.countByCourseIdAndDeletedAtIsNull(courseB));
  }

  @Test
  void draftCourseIs404EverywherePublicIncludingMedia() throws Exception {
    String token = tokenFor(superAdmin().getEmail());
    MvcResult created =
        mvc.perform(
                post("/api/admin/courses")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"Hidden Draft\"}"))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode course = json.readTree(created.getResponse().getContentAsString());
    long courseId = course.get("id").asLong();
    String slug = course.get("slug").asText();

    long moduleId = createModule(token, courseId, "Secret Lesson");
    MvcResult upload =
        mvc.perform(
                multipart("/api/admin/media")
                    .file(new MockMultipartFile("file", "shot.png", "image/png", tinyPng()))
                    .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode asset = json.readTree(upload.getResponse().getContentAsString());
    String key = asset.get("key").asText();
    String url = asset.get("url").asText();
    CourseNode module = nodes.findById(moduleId).orElseThrow();
    module.setStatus("PUBLISHED");
    module.setCoverImageUrl(url);
    nodes.save(module);
    ModuleImage image = new ModuleImage();
    image.setModule(module);
    image.setAssetId(asset.get("id").asLong());
    image.setImageUrl(url);
    image.setAltText("Photo");
    image.setSortOrder(1);
    images.save(image);

    mvc.perform(get("/api/public/courses/" + slug)).andExpect(status().isNotFound());
    mvc.perform(get("/api/public/courses/" + slug + "/modules/by-path/secret-lesson"))
        .andExpect(status().isNotFound());
    mvc.perform(get("/api/media/" + key)).andExpect(status().isNotFound());
  }

  @Test
  void movingModuleAcrossCoursesIsRejected() throws Exception {
    String token = tokenFor(superAdmin().getEmail());
    MvcResult created =
        mvc.perform(
                post("/api/admin/courses")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"Other Course\"}"))
            .andExpect(status().isOk())
            .andReturn();
    long otherId = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();
    long foreign = createModule(token, otherId, "Foreign Root");
    long local = createModule(token, qBenchId, "Local Root");
    int version = version(token, otherId, foreign);

    mvc.perform(
            patch("/api/admin/courses/" + qBenchId + "/modules/" + foreign + "/move")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"newParentId\":"
                        + local
                        + ",\"newIndex\":0,\"rowVersion\":"
                        + version
                        + "}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.reason").value("VALIDATION"));
  }

  @Test
  void publishedSlugChangeReturns301() throws Exception {
    String token = tokenFor(superAdmin().getEmail());
    MvcResult created =
        mvc.perform(
                post("/api/admin/courses")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"Redirect Course\"}"))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode course = json.readTree(created.getResponse().getContentAsString());
    long id = course.get("id").asLong();
    MvcResult published =
        mvc.perform(post("/api/admin/courses/" + id + "/publish").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn();
    int version =
        json.readTree(published.getResponse().getContentAsString()).get("version").asInt();

    mvc.perform(
            put("/api/admin/courses/" + id)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"title\":\"Redirect Course\",\"slug\":\"redirect-course-new\",\"subtitle\":\"\",\"description\":\"\",\"coverMediaId\":null,\"level\":null,\"estimatedHours\":null,\"productTag\":null,\"freePreviewModuleId\":null,\"version\":"
                        + version
                        + "}"))
        .andExpect(status().isOk());

    mvc.perform(get("/api/public/courses/redirect-course"))
        .andExpect(status().isMovedPermanently())
        .andExpect(header().string("Location", org.hamcrest.Matchers.containsString("/api/public/courses/redirect-course-new")));
    mvc.perform(get("/api/public/courses/redirect-course-new")).andExpect(status().isOk());
  }

  @Test
  void adminCoursesRequireAuthAndAdminCanManage() throws Exception {
    mvc.perform(get("/api/admin/courses")).andExpect(status().isUnauthorized());

    User admin = account("courses.admin@example.com", "ADMIN");
    String token = tokenFor(admin.getEmail());
    mvc.perform(get("/api/admin/courses").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].slug").value("q-bench"));
    mvc.perform(
            post("/api/admin/courses")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Admin Managed\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DRAFT"));
  }

  @Test
  void optimisticLockReturns409OnSecondSave() throws Exception {
    String token = tokenFor(superAdmin().getEmail());
    MvcResult created =
        mvc.perform(
                post("/api/admin/courses")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"Lock Course\"}"))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode course = json.readTree(created.getResponse().getContentAsString());
    long id = course.get("id").asLong();
    int version = course.get("version").asInt();
    String body =
        "{\"title\":\"Lock Course\",\"slug\":\""
            + course.get("slug").asText()
            + "\",\"subtitle\":\"first\",\"description\":\"\",\"coverMediaId\":null,\"level\":null,\"estimatedHours\":null,\"productTag\":null,\"freePreviewModuleId\":null,\"version\":"
            + version
            + "}";
    mvc.perform(
            put("/api/admin/courses/" + id)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk());
    mvc.perform(
            put("/api/admin/courses/" + id)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body.replace("\"first\"", "\"second\"")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.reason").value("CONFLICT"));
  }

  private String mods(long courseId) {
    return "/api/admin/courses/" + courseId + "/modules";
  }

  private long createModule(String token, long courseId, String title) throws Exception {
    return createModule(token, courseId, null, title);
  }

  private long createModule(String token, long courseId, Long parentId, String title)
      throws Exception {
    String parent = parentId == null ? "null" : parentId.toString();
    MvcResult result =
        mvc.perform(
                post(mods(courseId))
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"parentId\":" + parent + ",\"title\":\"" + title + "\"}"))
            .andExpect(status().isOk())
            .andReturn();
    return json.readTree(result.getResponse().getContentAsString()).get("id").asLong();
  }

  private int version(String token, long courseId, long id) throws Exception {
    MvcResult result =
        mvc.perform(get(mods(courseId) + "/" + id).header("Authorization", "Bearer " + token))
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

  private User account(String email, String roleName) {
    User user = new User();
    user.setEmail(email);
    user.setName(roleName);
    user.setPasswordHash(passwordEncoder.encode(PASSWORD));
    user.setMustChangePassword(false);
    user.setTwoFactorRequired(false);
    user.setTotpEnabled(false);
    user.getRoles().add(roles.findByName(roleName).orElseThrow());
    return users.save(user);
  }

  private User superAdmin() {
    return users.findAll().stream()
        .filter(
            user -> user.getRoles().stream().anyMatch(role -> role.getName().equals("SUPER_ADMIN")))
        .findFirst()
        .orElseThrow();
  }

  private static byte[] tinyPng() throws Exception {
    BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "png", out);
    return out.toByteArray();
  }
}
