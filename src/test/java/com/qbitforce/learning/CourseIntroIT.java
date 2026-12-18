package com.qbitforce.learning;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.access.CourseAccess;
import com.qbitforce.learning.access.CourseAccessRepository;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.Course;
import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.content.ModuleImage;
import com.qbitforce.learning.content.ModuleImageRepository;
import com.qbitforce.learning.media.MediaAsset;
import com.qbitforce.learning.media.MediaAssetRepository;
import com.qbitforce.learning.media.StorageService;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.UUID;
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
class CourseIntroIT {

  private static final String PASSWORD = "Correct-Horse-Battery";

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired RoleRepository roles;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courses;
  @Autowired CourseNodeRepository nodes;
  @Autowired MediaAssetRepository assets;
  @Autowired ModuleImageRepository images;
  @Autowired CourseAccessRepository access;
  @Autowired StorageService storage;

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
  void anonymousCanPlayPublishedIntroButDraftIs404() throws Exception {
    String token = token(superAdmin().getEmail());
    MediaAsset video = readyVideo();
    MediaAsset poster = readyImageViaApi(token);

    MvcResult created =
        mvc.perform(
                post("/api/admin/courses")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"Intro Public\"}"))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode course = json.readTree(created.getResponse().getContentAsString());
    long id = course.get("id").asLong();
    int version = course.get("version").asInt();
    String slug = course.get("slug").asText();

    mvc.perform(
            put("/api/admin/courses/" + id)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(course, version, video.getId(), poster.getId())))
        .andExpect(status().isOk());

    mvc.perform(get("/api/public/courses/" + slug)).andExpect(status().isNotFound());
    mvc.perform(get("/api/media/" + video.getPublicKey() + "/stream")).andExpect(status().isNotFound());
    mvc.perform(get("/api/media/" + poster.getPublicKey())).andExpect(status().isNotFound());

    mvc.perform(post("/api/admin/courses/" + id + "/publish").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());

    mvc.perform(get("/api/public/courses/" + slug))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.course.introVideo.type").value("UPLOAD"))
        .andExpect(jsonPath("$.course.introVideo.mediaKey").value(video.getPublicKey()))
        .andExpect(jsonPath("$.viewer.loggedIn").value(false))
        .andExpect(jsonPath("$.viewer.hasAccess").value(false))
        .andExpect(jsonPath("$.viewer.expired").value(false));

    mvc.perform(get("/api/media/" + video.getPublicKey() + "/stream")).andExpect(status().isOk());
    mvc.perform(get("/api/media/" + poster.getPublicKey())).andExpect(status().isOk());
  }

  @Test
  void withFreePreviewNoneAnonymousModulesAreLockedAndIntroStillPlays() throws Exception {
    String token = token(superAdmin().getEmail());
    MediaAsset intro = readyVideo();
    MediaAsset moduleMedia = readyImageViaApi(token);

    MvcResult created =
        mvc.perform(
                post("/api/admin/courses")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"No Free Preview\"}"))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode courseJson = json.readTree(created.getResponse().getContentAsString());
    long courseId = courseJson.get("id").asLong();
    String slug = courseJson.get("slug").asText();

    long rootId = createModule(token, courseId, "Module One");
    long childId = createModule(token, courseId, rootId, "Module One Point One");
    for (long moduleId : new long[] {rootId, childId}) {
      CourseNode module = nodes.findById(moduleId).orElseThrow();
      module.setStatus("PUBLISHED");
      module.setCoverImageUrl("/api/media/" + moduleMedia.getPublicKey());
      nodes.save(module);
    }
    ModuleImage image = new ModuleImage();
    image.setModule(nodes.findById(rootId).orElseThrow());
    image.setAssetId(moduleMedia.getId());
    image.setImageUrl("/api/media/" + moduleMedia.getPublicKey());
    image.setAltText("Locked");
    image.setSortOrder(1);
    images.save(image);

    Course course = courses.findById(courseId).orElseThrow();
    course.setFreePreviewModuleId(null);
    course.setIntroVideoType("UPLOAD");
    course.setIntroVideoMediaId(intro.getId());
    course.setIntroVideoTitle("Welcome");
    course.setIntroVideoDurationSeconds(90);
    course.setStatus("PUBLISHED");
    courses.save(course);

    mvc.perform(get("/api/public/courses/" + slug))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.course.introVideo.type").value("UPLOAD"))
        .andExpect(jsonPath("$.nodes[0].locked").value(true))
        .andExpect(jsonPath("$.nodes[0].freePreview").value(false))
        .andExpect(jsonPath("$.nodes[0].children[0].locked").value(true));

    mvc.perform(get("/api/public/courses/" + slug + "/modules/by-path/module-one"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.module.locked").value(true))
        .andExpect(jsonPath("$.module.blocks").isEmpty());
    mvc.perform(get("/api/public/courses/" + slug + "/modules/by-path/module-one/module-one-point-one"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.module.locked").value(true))
        .andExpect(jsonPath("$.module.blocks").isEmpty());

    mvc.perform(get("/api/media/" + moduleMedia.getPublicKey())).andExpect(status().isNotFound());
    mvc.perform(get("/api/media/" + intro.getPublicKey() + "/stream")).andExpect(status().isOk());
  }

  @Test
  void introMediaIsPublicButLockedModuleMediaIsNot() throws Exception {
    String token = token(superAdmin().getEmail());
    MediaAsset intro = readyVideo();
    MediaAsset locked = readyImageViaApi(token);

    MvcResult created =
        mvc.perform(
                post("/api/admin/courses")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"Intro Vs Locked\"}"))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode courseJson = json.readTree(created.getResponse().getContentAsString());
    long courseId = courseJson.get("id").asLong();
    String slug = courseJson.get("slug").asText();

    long moduleId = createModule(token, courseId, "Paid Lesson");
    CourseNode module = nodes.findById(moduleId).orElseThrow();
    module.setStatus("PUBLISHED");
    module.setCoverImageUrl("/api/media/" + locked.getPublicKey());
    nodes.save(module);
    ModuleImage image = new ModuleImage();
    image.setModule(module);
    image.setAssetId(locked.getId());
    image.setImageUrl("/api/media/" + locked.getPublicKey());
    image.setAltText("Locked");
    image.setSortOrder(1);
    images.save(image);

    mvc.perform(
            put("/api/admin/courses/" + courseId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(courseJson, courseJson.get("version").asInt(), intro.getId(), null)))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/admin/courses/" + courseId + "/publish")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());

    mvc.perform(get("/api/media/" + intro.getPublicKey() + "/stream")).andExpect(status().isOk());
    mvc.perform(get("/api/media/" + locked.getPublicKey())).andExpect(status().isNotFound());

    mvc.perform(get("/api/public/courses/" + slug))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.nodes[0].locked").value(true));
  }

  @Test
  void viewerStatesCoverAnonymousNoGrantExpiredActiveAndAdmin() throws Exception {
    String adminToken = token(superAdmin().getEmail());
    Course course =
        courses.findBySlug("q-bench").or(() -> courses.findBySlug("qbench")).orElseThrow();

    mvc.perform(get("/api/public/courses/" + course.getSlug()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.viewer.loggedIn").value(false))
        .andExpect(jsonPath("$.viewer.hasAccess").value(false))
        .andExpect(jsonPath("$.viewer.expired").value(false))
        .andExpect(jsonPath("$.viewer.isAdmin").value(false));

    User student = account("intro.student@example.com", "STUDENT");
    String studentToken = token(student.getEmail());
    mvc.perform(
            get("/api/public/courses/" + course.getSlug())
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.viewer.loggedIn").value(true))
        .andExpect(jsonPath("$.viewer.hasAccess").value(false))
        .andExpect(jsonPath("$.viewer.expired").value(false))
        .andExpect(jsonPath("$.viewer.isAdmin").value(false));

    CourseAccess grant = new CourseAccess();
    grant.setUser(student);
    grant.setCourse(course);
    grant.setSource("MANUAL");
    grant.setStartsAt(Time.now().minusDays(40));
    grant.setExpiresAt(Time.now().minusDays(10));
    access.save(grant);

    mvc.perform(
            get("/api/public/courses/" + course.getSlug())
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.viewer.hasAccess").value(false))
        .andExpect(jsonPath("$.viewer.expired").value(true))
        .andExpect(jsonPath("$.viewer.accessUntil").exists());

    grant.setStartsAt(Time.now().minusDays(1));
    grant.setExpiresAt(Time.now().plusDays(30));
    access.save(grant);

    mvc.perform(
            get("/api/public/courses/" + course.getSlug())
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.viewer.hasAccess").value(true))
        .andExpect(jsonPath("$.viewer.expired").value(false));

    mvc.perform(
            get("/api/public/courses/" + course.getSlug())
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.viewer.loggedIn").value(true))
        .andExpect(jsonPath("$.viewer.hasAccess").value(true))
        .andExpect(jsonPath("$.viewer.isAdmin").value(true));
  }

  @Test
  void invalidIntroVideoUrlIsRejected() throws Exception {
    String token = token(superAdmin().getEmail());
    MvcResult created =
        mvc.perform(
                post("/api/admin/courses")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"Bad Intro Link\"}"))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode course = json.readTree(created.getResponse().getContentAsString());
    long id = course.get("id").asLong();
    int version = course.get("version").asInt();

    mvc.perform(
            put("/api/admin/courses/" + id)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"title\":\"Bad Intro Link\",\"slug\":\""
                        + course.get("slug").asText()
                        + "\",\"subtitle\":\"\",\"description\":\"\",\"coverMediaId\":null,\"level\":null,"
                        + "\"estimatedHours\":null,\"productTag\":null,\"freePreviewModuleId\":null,"
                        + "\"introVideoType\":\"LINK\",\"introVideoUrl\":\"https://example.com/watch?v=abc\","
                        + "\"introVideoMediaId\":null,\"introVideoPosterMediaId\":null,\"introVideoTitle\":null,"
                        + "\"introVideoDurationSeconds\":null,\"version\":"
                        + version
                        + "}"))
        .andExpect(status().isBadRequest());
  }

  private String updateBody(JsonNode course, int version, Long videoId, Long posterId) {
    return "{\"title\":\""
        + course.get("title").asText()
        + "\",\"slug\":\""
        + course.get("slug").asText()
        + "\",\"subtitle\":\"\",\"description\":\"\",\"coverMediaId\":null,\"level\":null,"
        + "\"estimatedHours\":null,\"productTag\":null,\"freePreviewModuleId\":null,"
        + "\"introVideoType\":\"UPLOAD\",\"introVideoUrl\":null,\"introVideoMediaId\":"
        + videoId
        + ",\"introVideoPosterMediaId\":"
        + (posterId == null ? "null" : posterId)
        + ",\"introVideoTitle\":\"Welcome\",\"introVideoDurationSeconds\":90,\"version\":"
        + version
        + "}";
  }

  private MediaAsset readyVideo() throws Exception {
    String storageKey = "test/" + UUID.randomUUID() + ".mp4";
    byte[] bytes = new byte[] {0, 0, 0, 0, 0, 0, 0, 0};
    storage.write(storageKey, bytes);
    MediaAsset asset = new MediaAsset();
    asset.setPublicKey(UUID.randomUUID().toString());
    asset.setKind("VIDEO");
    asset.setStatus("READY");
    asset.setStorageKey(storageKey);
    asset.setOriginalName("intro.mp4");
    asset.setDisplayName("intro.mp4");
    asset.setContentType("video/mp4");
    asset.setSizeBytes(bytes.length);
    asset.setCreatedAt(LocalDateTime.now());
    asset.setUpdatedAt(LocalDateTime.now());
    return assets.save(asset);
  }

  private MediaAsset readyImageViaApi(String token) throws Exception {
    MvcResult upload =
        mvc.perform(
                multipart("/api/admin/media")
                    .file(new MockMultipartFile("file", "poster.png", "image/png", tinyPng()))
                    .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode body = json.readTree(upload.getResponse().getContentAsString());
    return assets.findById(body.get("id").asLong()).orElseThrow();
  }

  private long createModule(String token, long courseId, String title) throws Exception {
    return createModule(token, courseId, null, title);
  }

  private long createModule(String token, long courseId, Long parentId, String title)
      throws Exception {
    String parent = parentId == null ? "null" : parentId.toString();
    MvcResult result =
        mvc.perform(
                post("/api/admin/courses/" + courseId + "/modules")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"parentId\":" + parent + ",\"title\":\"" + title + "\"}"))
            .andExpect(status().isOk())
            .andReturn();
    return json.readTree(result.getResponse().getContentAsString()).get("id").asLong();
  }

  private String token(String email) throws Exception {
    MvcResult result =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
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
            user ->
                user.getRoles().stream().anyMatch(role -> role.getName().equals("SUPER_ADMIN")))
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
