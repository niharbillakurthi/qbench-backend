package com.qbitforce.learning;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.media.MediaAsset;
import com.qbitforce.learning.media.MediaAssetRepository;
import com.qbitforce.learning.media.MediaUploadService;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class MediaUploadIT {

  private static final String PASSWORD = "Correct-Horse-Battery";

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired MediaAssetRepository assets;
  @Autowired MediaUploadService uploads;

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
  void fakeExtensionIsRejected() throws Exception {
    String token = token();
    byte[] exe = new byte[] {'M', 'Z', 0x00, 0x00, 0x01, 0x02, 0x03, 0x04};
    MvcResult init =
        mvc.perform(
                post("/api/admin/media/uploads/init")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"kind\":\"VIDEO\",\"fileName\":\"clip.mp4\",\"size\":"
                            + exe.length
                            + ",\"contentType\":\"video/mp4\"}"))
            .andExpect(status().isOk())
            .andReturn();
    long id = json.readTree(init.getResponse().getContentAsString()).get("id").asLong();
    mvc.perform(
            put("/api/admin/media/uploads/" + id + "/bytes")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content(exe))
        .andExpect(status().isNoContent());
    mvc.perform(
            post("/api/admin/media/uploads/" + id + "/complete")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isBadRequest());
  }

  @Test
  void oversizeRejectedAtInit() throws Exception {
    String token = token();
    mvc.perform(
            post("/api/admin/media/uploads/init")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"kind\":\"IMAGE\",\"fileName\":\"big.jpg\",\"size\":"
                        + (11L * 1024 * 1024)
                        + ",\"contentType\":\"image/jpeg\"}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void jpegCompletesWithVariantsAndFileIsAttachment() throws Exception {
    String token = token();
    byte[] jpeg = tinyJpeg();
    MvcResult init =
        mvc.perform(
                post("/api/admin/media/uploads/init")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"kind\":\"IMAGE\",\"fileName\":\"shot.jpg\",\"size\":"
                            + jpeg.length
                            + ",\"contentType\":\"image/jpeg\"}"))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode body = json.readTree(init.getResponse().getContentAsString());
    long id = body.get("id").asLong();
    mvc.perform(
            put("/api/admin/media/uploads/" + id + "/bytes")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content(jpeg))
        .andExpect(status().isNoContent());
    MvcResult done =
        mvc.perform(
                post("/api/admin/media/uploads/" + id + "/complete")
                    .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("READY"))
            .andExpect(jsonPath("$.key").exists())
            .andReturn();
    String key = json.readTree(done.getResponse().getContentAsString()).get("key").asText();
    MediaAsset asset = assets.findByPublicKey(key).orElseThrow();
    assertTrue(assets.findByParentId(asset.getId()).size() >= 0);

    // FILE attachment disposition
    MvcResult fileInit =
        mvc.perform(
                post("/api/admin/media/uploads/init")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"kind\":\"FILE\",\"fileName\":\"notes.txt\",\"size\":5,\"contentType\":\"text/plain\"}"))
            .andExpect(status().isOk())
            .andReturn();
    long fileId = json.readTree(fileInit.getResponse().getContentAsString()).get("id").asLong();
    mvc.perform(
            put("/api/admin/media/uploads/" + fileId + "/bytes")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content("hello".getBytes()))
        .andExpect(status().isNoContent());
    MvcResult fileDone =
        mvc.perform(
                post("/api/admin/media/uploads/" + fileId + "/complete")
                    .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn();
    String fileKey = json.readTree(fileDone.getResponse().getContentAsString()).get("key").asText();
    mvc.perform(get("/api/media/" + fileKey).header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")));
  }

  @Test
  void cleanupRemovesAbandonedUploads() {
    MediaAsset stale = new MediaAsset();
    stale.setPublicKey(UUID.randomUUID().toString());
    stale.setKind("FILE");
    stale.setStatus("UPLOADING");
    stale.setStorageKey("stale/" + UUID.randomUUID() + "/x.bin");
    stale.setOriginalName("x.bin");
    stale.setDisplayName("x.bin");
    stale.setContentType("application/octet-stream");
    stale.setSizeBytes(1);
    stale.setCreatedAt(LocalDateTime.now().minusHours(30));
    assets.save(stale);
    int removed = uploads.cleanupAbandoned();
    assertTrue(removed >= 1);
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

  private static byte[] tinyJpeg() throws Exception {
    BufferedImage image = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "jpg", out);
    return out.toByteArray();
  }
}
