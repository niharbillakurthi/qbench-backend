package com.qbitforce.learning;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.config.AppProperties;
import com.qbitforce.learning.config.StartupSecurityChecks;
import com.qbitforce.learning.content.Course;
import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.content.ModuleImage;
import com.qbitforce.learning.content.ModuleImageRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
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
class SecurityFixesIT {

  private static final String PASSWORD = "Correct-Horse-Battery";

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;
  @Autowired CourseNodeRepository nodes;
  @Autowired ModuleImageRepository images;
  @Autowired AppProperties properties;

  private Long courseId;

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
    courseId =
        courses
            .findBySlug("q-bench")
            .or(() -> courses.findBySlug("qbench"))
            .map(course -> course.getId())
            .orElseThrow();
  }

  private String mod() {
    return "/api/admin/courses/" + courseId + "/modules";
  }

  @Test
  void mediaKeyAccessAndNumericUrlRejected() throws Exception {
    String token = tokenFor(superAdmin().getEmail());
    byte[] png = tinyPng();
    MvcResult upload =
        mvc.perform(
                multipart("/api/admin/media")
                    .file(new MockMultipartFile("file", "shot.png", "image/png", png))
                    .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode body = json.readTree(upload.getResponse().getContentAsString());
    String key = body.get("key").asText();
    long id = body.get("id").asLong();
    String url = body.get("url").asText();
    assertTrue(url.endsWith("/api/media/" + key));

    CourseNode draft = newModule("Draft photo", "draft-photo", "DRAFT");
    linkImage(draft, id, url);
    mvc.perform(get("/api/media/" + key)).andExpect(status().isNotFound());
    mvc.perform(get("/api/media/" + id)).andExpect(status().isNotFound());

    CourseNode published = newModule("Live photo", "live-photo", "PUBLISHED");
    linkImage(published, id, url);
    Course course = courses.findById(courseId).orElseThrow();
    course.setFreePreviewModuleId(published.getId());
    courses.save(course);
    mvc.perform(get("/api/media/" + key)).andExpect(status().isOk());
    mvc.perform(get("/api/media/" + id)).andExpect(status().isNotFound());
  }

  @Test
  void prodProfileRejectsInsecureCookies() {
    MockEnvironment env = new MockEnvironment();
    env.setActiveProfiles("prod");
    env.setProperty("spring.datasource.username", "qbench_app");
    AppProperties insecure =
        new AppProperties(
            properties.jwt(),
            properties.refreshTtlDays(),
            properties.totpEncryptionKey(),
            properties.corsAllowedOrigins(),
            false,
            properties.superadmin(),
            properties.rateLimit(),
            properties.lockout(),
            properties.password(),
            properties.seedModulesPath(),
            properties.uploadDir(),
            properties.embedAllowHosts(),
            properties.storage(),
            properties.media(),
            properties.mail(),
            properties.session(),
            properties.turnstile());
    IllegalStateException error =
        assertThrows(
            IllegalStateException.class,
            () -> new StartupSecurityChecks(env, insecure).run(null));
    assertTrue(error.getMessage().contains("cookie-secure"));
  }

  @Test
  void prodProfileRejectsRootDatabaseUser() {
    MockEnvironment env = new MockEnvironment();
    env.setActiveProfiles("prod");
    env.setProperty("spring.datasource.username", "root");
    AppProperties secureCookies =
        new AppProperties(
            properties.jwt(),
            properties.refreshTtlDays(),
            properties.totpEncryptionKey(),
            properties.corsAllowedOrigins(),
            true,
            properties.superadmin(),
            properties.rateLimit(),
            properties.lockout(),
            properties.password(),
            properties.seedModulesPath(),
            properties.uploadDir(),
            properties.embedAllowHosts(),
            properties.storage(),
            properties.media(),
            properties.mail(),
            properties.session(),
            properties.turnstile());
    IllegalStateException error =
        assertThrows(
            IllegalStateException.class,
            () -> new StartupSecurityChecks(env, secureCookies).run(null));
    assertTrue(error.getMessage().toLowerCase().contains("root"));
  }

  @Test
  void logoutRevokesWholeRefreshFamily() throws Exception {
    MvcResult login =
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
    String refresh = cookie(login, "qb_refresh");
    String csrf = cookie(login, "qb_csrf");
    MvcResult rotated =
        mvc.perform(
                post("/api/auth/refresh")
                    .cookie(
                        new jakarta.servlet.http.Cookie("qb_refresh", refresh),
                        new jakarta.servlet.http.Cookie("qb_csrf", csrf))
                    .header("X-CSRF-Token", csrf))
            .andExpect(status().isOk())
            .andReturn();
    String nextRefresh = cookie(rotated, "qb_refresh");
    String nextCsrf = cookie(rotated, "qb_csrf");

    mvc.perform(
            post("/api/auth/logout")
                .cookie(
                    new jakarta.servlet.http.Cookie("qb_refresh", nextRefresh),
                    new jakarta.servlet.http.Cookie("qb_csrf", nextCsrf))
                .header("X-CSRF-Token", nextCsrf))
        .andExpect(status().isNoContent());

    mvc.perform(
            post("/api/auth/refresh")
                .cookie(
                    new jakarta.servlet.http.Cookie("qb_refresh", nextRefresh),
                    new jakarta.servlet.http.Cookie("qb_csrf", nextCsrf))
                .header("X-CSRF-Token", nextCsrf))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            post("/api/auth/refresh")
                .cookie(
                    new jakarta.servlet.http.Cookie("qb_refresh", refresh),
                    new jakarta.servlet.http.Cookie("qb_csrf", nextCsrf))
                .header("X-CSRF-Token", nextCsrf))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void publicModuleJsonNeverExposesPending() throws Exception {
    String token = tokenFor(superAdmin().getEmail());
    long id = createModule(token, "Soon module");
    mvc.perform(
            put(mod() + "/" + id + "/content/draft")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"rowVersion\":"
                        + version(token, id)
                        + ",\"blocks\":[{\"type\":\"comingSoon\",\"what\":\"Laser goggles\",\"waitingFor\":\"the lead\"}]}"))
        .andExpect(status().isOk());
    mvc.perform(
            post(mod() + "/" + id + "/content/publish")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(
            post(mod() + "/" + id + "/publish")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    Course course = courses.findById(courseId).orElseThrow();
    course.setFreePreviewModuleId(id);
    courses.save(course);

    MvcResult page =
        mvc.perform(get("/api/public/courses/q-bench/modules/by-path/soon-module"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.module.blocks[0].type").value("comingSoon"))
            .andReturn();
    String payload = page.getResponse().getContentAsString();
    assertTrue(!payload.contains("\"pending\""));
    assertTrue(!payload.contains("Laser goggles"));
    assertTrue(!payload.contains("Waiting for"));
  }

  private CourseNode newModule(String title, String slug, String status) {
    CourseNode node = new CourseNode();
    node.setCourse(
        courses
            .findBySlug("q-bench")
            .or(() -> courses.findBySlug("qbench"))
            .orElseThrow());
    node.setSortOrder(99);
    node.setNumberMode("AUTO");
    node.setTitle(title);
    node.setSlug(slug);
    node.setSummary(title);
    node.setStatus(status);
    node.setRowVersion(0);
    LocalDateTime now = LocalDateTime.now();
    node.setCreatedAt(now);
    node.setUpdatedAt(now);
    return nodes.save(node);
  }

  private void linkImage(CourseNode module, long assetId, String url) {
    ModuleImage image = new ModuleImage();
    image.setModule(module);
    image.setAssetId(assetId);
    image.setImageUrl(url);
    image.setAltText("Photo");
    image.setSortOrder(1);
    images.save(image);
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

  private static String cookie(MvcResult result, String name) {
    return result.getResponse().getHeaders("Set-Cookie").stream()
        .filter(value -> value.startsWith(name + "="))
        .map(value -> value.substring(name.length() + 1, value.indexOf(';')))
        .findFirst()
        .orElseThrow();
  }

  private static byte[] tinyPng() throws Exception {
    BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
    image.setRGB(0, 0, 0x112233);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "png", out);
    return out.toByteArray();
  }
}
