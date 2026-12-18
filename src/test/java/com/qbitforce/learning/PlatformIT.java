package com.qbitforce.learning;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import dev.samstevens.totp.code.DefaultCodeGenerator;
import dev.samstevens.totp.code.HashingAlgorithm;
import dev.samstevens.totp.time.SystemTimeProvider;
import java.util.Base64;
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
class PlatformIT {

  private static final String PASSWORD = "Correct-Horse-Battery";

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired RoleRepository roles;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseRepository courseRepo;

  private Long courseId;

  @BeforeEach
  void resetSuperAdmin() {
    User user = superAdmin();
    user.setPasswordHash(passwordEncoder.encode(PASSWORD));
    user.setMustChangePassword(true);
    user.setTwoFactorRequired(true);
    user.setTotpEnabled(false);
    user.setFailedLoginCount(0);
    user.setLockedUntil(null);
    users.save(user);
    courseId =
        courseRepo
            .findBySlug("q-bench")
            .or(() -> courseRepo.findBySlug("qbench"))
            .map(course -> course.getId())
            .orElseThrow();
  }

  private String mod() {
    return "/api/admin/courses/" + courseId + "/modules";
  }

  @Test
  void loginRefreshReuseLogoutAndTwoFactor() throws Exception {
    mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"nobody@example.com\",\"password\":\"wrong-password\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.message").value("Email or password is incorrect"));

    MvcResult login =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            java.util.Map.of(
                                "email", superAdmin().getEmail(), "password", PASSWORD))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.mustChangePassword").value(true))
            .andReturn();
    String access =
        json.readTree(login.getResponse().getContentAsString()).get("accessToken").asText();
    assertTrue(new String(Base64.getUrlDecoder().decode(access.split("\\.")[0])).contains("RS256"));

    mvc.perform(get("/api/admin/dashboard").header("Authorization", "Bearer " + access))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.reason").value("SETUP_REQUIRED"));

    MvcResult changed =
        mvc.perform(
                post("/api/auth/change-password")
                    .header("Authorization", "Bearer " + access)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"currentPassword\":\""
                            + PASSWORD
                            + "\",\"newPassword\":\"Replacement-Password-99\"}"))
            .andExpect(status().isOk())
            .andReturn();
    access = json.readTree(changed.getResponse().getContentAsString()).get("accessToken").asText();

    MvcResult setup =
        mvc.perform(get("/api/auth/2fa/setup").header("Authorization", "Bearer " + access))
            .andExpect(status().isOk())
            .andReturn();
    String secret =
        secretFrom(
            json.readTree(setup.getResponse().getContentAsString()).get("otpauthUri").asText());
    String code =
        new DefaultCodeGenerator(HashingAlgorithm.SHA1)
            .generate(secret, Math.floorDiv(new SystemTimeProvider().getTime(), 30));
    MvcResult enabled =
        mvc.perform(
                post("/api/auth/2fa/enable")
                    .header("Authorization", "Bearer " + access)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"code\":\"" + code + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.recoveryCodes.length()").value(8))
            .andReturn();
    String refresh = cookie(enabled, "qb_refresh");
    String csrf = cookie(enabled, "qb_csrf");

    mvc.perform(
            post("/api/auth/logout")
                .cookie(
                    new jakarta.servlet.http.Cookie("qb_refresh", refresh),
                    new jakarta.servlet.http.Cookie("qb_csrf", csrf))
                .header("X-CSRF-Token", csrf))
        .andExpect(status().isNoContent());

    MvcResult second =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\""
                            + superAdmin().getEmail()
                            + "\",\"password\":\"Replacement-Password-99\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.twoFactorRequired").value(true))
            .andReturn();
    String challenge =
        json.readTree(second.getResponse().getContentAsString()).get("challengeId").asText();
    String nextCode =
        new DefaultCodeGenerator(HashingAlgorithm.SHA1)
            .generate(secret, Math.floorDiv(new SystemTimeProvider().getTime(), 30));
    MvcResult session =
        mvc.perform(
                post("/api/auth/login/2fa")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"challengeId\":\"" + challenge + "\",\"code\":\"" + nextCode + "\"}"))
            .andExpect(status().isOk())
            .andReturn();
    String oldRefresh = cookie(session, "qb_refresh");
    String oldCsrf = cookie(session, "qb_csrf");
    MvcResult rotated =
        mvc.perform(
                post("/api/auth/refresh")
                    .cookie(
                        new jakarta.servlet.http.Cookie("qb_refresh", oldRefresh),
                        new jakarta.servlet.http.Cookie("qb_csrf", oldCsrf))
                    .header("X-CSRF-Token", oldCsrf))
            .andExpect(status().isOk())
            .andReturn();
    String newRefresh = cookie(rotated, "qb_refresh");
    String newCsrf = cookie(rotated, "qb_csrf");
    mvc.perform(
            post("/api/auth/refresh")
                .cookie(
                    new jakarta.servlet.http.Cookie("qb_refresh", oldRefresh),
                    new jakarta.servlet.http.Cookie("qb_csrf", newCsrf))
                .header("X-CSRF-Token", newCsrf))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            post("/api/auth/refresh")
                .cookie(
                    new jakarta.servlet.http.Cookie("qb_refresh", newRefresh),
                    new jakarta.servlet.http.Cookie("qb_csrf", newCsrf))
                .header("X-CSRF-Token", newCsrf))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void adminCannotOpenSuperAdminEndpointsAndStudentCannotOpenAdmin() throws Exception {
    User admin = account("admin.role@example.com", "ADMIN");
    User student = account("student.role@example.com", "STUDENT");
    String adminToken = tokenFor(admin.getEmail());
    String studentToken = tokenFor(student.getEmail());
    mvc.perform(get("/api/admin/dashboard").header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());
    mvc.perform(get("/api/admin/settings").header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/admin/dashboard").header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isForbidden());
    long draft = createModule(adminToken, "Temp module");
    mvc.perform(
            delete(mod() + "/" + draft + "?permanent=true")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isForbidden());
  }

  @Test
  void numberingPublishAndPublicVisibility() throws Exception {
    User user = superAdmin();
    user.setMustChangePassword(false);
    user.setTwoFactorRequired(false);
    users.save(user);
    String token = tokenFor(user.getEmail());

    long first = createModule(token, "Alpha");
    long second = createModule(token, "Beta");
    mvc.perform(
            patch(mod() + "/" + second + "/move")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"newParentId\":null,\"newIndex\":0,\"rowVersion\":"
                        + version(token, second)
                        + "}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.nodes[0].title").value("Beta"));
    mvc.perform(
            post(mod() + "/" + second + "/publish")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(
            post(mod() + "/" + first + "/publish")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());

    long kept = createModule(token, second, "First sub-module");
    long shown = createModule(token, second, "Second sub-module");
    mvc.perform(
            patch(mod() + "/" + shown + "/move")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"newParentId\":"
                        + second
                        + ",\"newIndex\":0,\"rowVersion\":"
                        + version(token, shown)
                        + "}"))
        .andExpect(status().isOk());
    mvc.perform(
            post(mod() + "/" + shown + "/publish")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(get(mod() + "/tree").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.nodes[0].children[0].number").value("1.1"))
        .andExpect(jsonPath("$.nodes[0].children[0].title").value("Second sub-module"))
        .andExpect(jsonPath("$.nodes[0].children[1].number").value("1.2"))
        .andExpect(jsonPath("$.nodes[0].children[1].publicNumber").doesNotExist());

    mvc.perform(
            put(mod() + "/" + shown + "/content/draft")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"rowVersion\":"
                        + version(token, shown)
                        + ",\"blocks\":[{\"type\":\"text\",\"blocks\":[{\"type\":\"heading\",\"text\":\"Safety\"},{\"type\":\"table\",\"head\":[\"Item\",\"Use\"],\"rows\":[[\"Goggles\",\"Eyes\"]]},{\"type\":\"html\",\"text\":\"no\"}]},{\"type\":\"comingSoon\",\"what\":\"Laser goggles\",\"waitingFor\":\"the lead\"}]}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            put(mod() + "/" + shown + "/content/draft")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"rowVersion\":"
                        + version(token, shown)
                        + ",\"blocks\":[{\"type\":\"text\",\"blocks\":[{\"type\":\"heading\",\"text\":\"Safety\"},{\"type\":\"table\",\"head\":[\"Item\",\"Use\"],\"rows\":[[\"Goggles\",\"Eyes\"]]}]},{\"type\":\"comingSoon\",\"what\":\"Laser goggles\",\"waitingFor\":\"the lead\"}]}"))
        .andExpect(status().isOk());
    mvc.perform(
            post(mod() + "/" + shown + "/content/publish")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());

    var course = courseRepo.findById(courseId).orElseThrow();
    course.setFreePreviewModuleId(second);
    courseRepo.save(course);

    mvc.perform(get("/api/public/courses/q-bench"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.nodes[0].title").value("Beta"))
        .andExpect(jsonPath("$.nodes[0].children[0].number").value("1.1"));
    mvc.perform(get("/api/public/courses/q-bench/modules/by-path/beta/second-sub-module"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.module.blocks[1].type").value("comingSoon"))
        .andExpect(jsonPath("$.module.blocks[1].what").doesNotExist())
        .andExpect(jsonPath("$.module.blocks[1].waitingFor").doesNotExist());

    mvc.perform(
            post(mod() + "/" + second + "/unpublish")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(get("/api/public/courses/q-bench/modules/by-path/beta"))
        .andExpect(status().isNotFound());
    mvc.perform(get(mod() + "/tree").header("Authorization", "Bearer " + token))
        .andExpect(jsonPath("$.nodes[1].number").value("2"))
        .andExpect(jsonPath("$.nodes[1].publicNumber").value("1"));
    mvc.perform(get("/api/public/courses/q-bench"))
        .andExpect(jsonPath("$.nodes[0].title").value("Alpha"))
        .andExpect(jsonPath("$.nodes[0].number").value("1"));
    mvc.perform(delete(mod() + "/" + second).header("Authorization", "Bearer " + token))
        .andExpect(status().isNoContent());
    mvc.perform(delete(mod() + "/" + first).header("Authorization", "Bearer " + token))
        .andExpect(status().isNoContent());
    mvc.perform(delete(mod() + "/" + kept).header("Authorization", "Bearer " + token))
        .andExpect(status().isNotFound());
  }

  @Test
  void draftParentHidesPublishedDescendants() throws Exception {
    User user = superAdmin();
    user.setMustChangePassword(false);
    user.setTwoFactorRequired(false);
    users.save(user);
    String token = tokenFor(user.getEmail());

    long draft = createModule(token, "Lab safety");
    long child = createModule(token, draft, "Protective equipment");
    mvc.perform(
            post(mod() + "/" + child + "/publish")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    createModule(token, child, "Goggles");
    long open = createModule(token, "Open lab");
    mvc.perform(
            post(mod() + "/" + open + "/publish")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());

    mvc.perform(get(mod() + "/tree").header("Authorization", "Bearer " + token))
        .andExpect(jsonPath("$.nodes[0].number").value("1"))
        .andExpect(jsonPath("$.nodes[0].status").value("DRAFT"))
        .andExpect(jsonPath("$.nodes[0].publicNumber").doesNotExist())
        .andExpect(jsonPath("$.nodes[0].children[0].number").value("1.1"))
        .andExpect(jsonPath("$.nodes[0].children[0].status").value("PUBLISHED"))
        .andExpect(jsonPath("$.nodes[0].children[0].publicNumber").doesNotExist())
        .andExpect(jsonPath("$.nodes[0].children[0].children[0].number").value("1.1.1"))
        .andExpect(jsonPath("$.nodes[0].children[0].children[0].publicNumber").doesNotExist())
        .andExpect(jsonPath("$.nodes[1].number").value("2"))
        .andExpect(jsonPath("$.nodes[1].status").value("PUBLISHED"))
        .andExpect(jsonPath("$.nodes[1].publicNumber").value("1"));
    mvc.perform(get("/api/public/courses/q-bench"))
        .andExpect(jsonPath("$.nodes.length()").value(1))
        .andExpect(jsonPath("$.nodes[0].title").value("Open lab"))
        .andExpect(jsonPath("$.nodes[0].number").value("1"))
        .andExpect(jsonPath("$.nodes[0].children.length()").value(0));
  }

  @Test
  void videoLinksAreValidatedAndStored() throws Exception {
    User user = superAdmin();
    user.setMustChangePassword(false);
    user.setTwoFactorRequired(false);
    users.save(user);
    String token = tokenFor(user.getEmail());
    long id = createModule(token, "Video lab");

    for (String bad :
        new String[] {
          "https://example.com/watch?v=dQw4w9WgXcQ",
          "http://youtu.be/dQw4w9WgXcQ",
          "https://youtu.be/short",
          "https://www.youtube.com/watch?v=dQw4w9WgXc%3Cscript%3E",
          "https://evil.example/video.mov",
          "https://cdn.example.org/clips/demo.mp4"
        }) {
      putVideoBlock(token, id, bad, 42).andExpect(status().isBadRequest());
    }

    putVideoBlock(token, id, "https://www.youtube.com/shorts/dQw4w9WgXcQ?si=abc", 42)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.blocks[0].provider").value("YOUTUBE"))
        .andExpect(jsonPath("$.blocks[0].videoId").value("dQw4w9WgXcQ"))
        .andExpect(jsonPath("$.blocks[0].url").value("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        .andExpect(jsonPath("$.blocks[0].startSeconds").value(42));
    putVideoBlock(token, id, "https://player.vimeo.com/video/76979871", 0)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.blocks[0].provider").value("VIMEO"))
        .andExpect(jsonPath("$.blocks[0].videoId").value("76979871"));
    putVideoBlock(token, id, "https://youtu.be/dQw4w9WgXcQ?t=42", 42).andExpect(status().isOk());
    mvc.perform(
            post(mod() + "/" + id + "/content/publish")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());

    mvc.perform(
            post(mod() + "/" + id + "/publish")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    var course = courseRepo.findById(courseId).orElseThrow();
    course.setFreePreviewModuleId(id);
    courseRepo.save(course);
    mvc.perform(get("/api/public/courses/q-bench/modules/by-path/video-lab"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.module.blocks[0].type").value("videoLink"))
        .andExpect(jsonPath("$.module.blocks[0].videoId").value("dQw4w9WgXcQ"))
        .andExpect(jsonPath("$.module.blocks[0].startSeconds").value(42));

    mvc.perform(
            get("/api/admin/media/oembed")
                .param("url", "https://example.com/video")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/admin/media/oembed").param("url", "https://youtu.be/dQw4w9WgXcQ"))
        .andExpect(status().isUnauthorized());
  }

  private org.springframework.test.web.servlet.ResultActions putVideoBlock(
      String token, long id, String url, int start) throws Exception {
    return mvc.perform(
        put(mod() + "/" + id + "/content/draft")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"rowVersion\":"
                    + version(token, id)
                    + ",\"blocks\":[{\"type\":\"videoLink\",\"url\":\""
                    + url
                    + "\",\"startSeconds\":"
                    + start
                    + ",\"videoTitle\":\"\",\"note\":\"\"}]}"));
  }

  private long createModule(String token, String title) throws Exception {
    return createModule(token, null, title);
  }

  private long createModule(String token, Long parentId, String title) throws Exception {
    String parent = parentId == null ? "null" : parentId.toString();
    MvcResult result =
        mvc.perform(
                post(mod())
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"parentId\":" + parent + ",\"title\":\"" + title + "\"}"))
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

  private static String cookie(MvcResult result, String name) {
    return result.getResponse().getHeaders("Set-Cookie").stream()
        .filter(value -> value.startsWith(name + "="))
        .map(value -> value.substring(name.length() + 1, value.indexOf(';')))
        .findFirst()
        .orElseThrow();
  }

  private static String secretFrom(String uri) {
    String query = uri.substring(uri.indexOf('?') + 1);
    for (String part : query.split("&")) {
      if (part.startsWith("secret=")) return part.substring("secret=".length());
    }
    throw new IllegalStateException("missing secret");
  }
}
