package com.qbitforce.learning.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.AppProperties;
import com.qbitforce.learning.media.MediaAssetRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BlockValidatorTest {

  private final ObjectMapper json = new ObjectMapper();
  private MediaAssetRepository mediaAssets;
  private BlockValidator validator;

  @BeforeEach
  void setUp() {
    mediaAssets = mock(MediaAssetRepository.class);
    when(mediaAssets.existsByPublicKey(anyString())).thenReturn(true);
    com.qbitforce.learning.media.MediaAsset ready = new com.qbitforce.learning.media.MediaAsset();
    ready.setPublicKey("00000000-0000-0000-0000-000000000001");
    ready.setKind("IMAGE");
    ready.setStatus("READY");
    when(mediaAssets.findByPublicKey(anyString())).thenReturn(java.util.Optional.of(ready));
    AppProperties properties =
        new AppProperties(
            null,
            7,
            "key",
            "http://localhost:5173",
            false,
            null,
            null,
            null,
            null,
            null,
            "./storage",
            List.of("youtube-nocookie.com", "player.vimeo.com"),
            new AppProperties.Storage("local", "./storage", null, null, null),
            new AppProperties.Media(20, 2L << 30, 10L << 20, 25L << 20, 8000, 60),
            null,
            null,
            null);
    validator = new BlockValidator(json, mediaAssets, properties);
  }

  @Test
  void acceptsTextTableAndRejectsUnknownType() throws Exception {
    List<JsonNode> blocks =
        List.of(
            json.readTree(
                """
                {"type":"text","blocks":[{"type":"table","head":["A","B"],"rows":[["1","2"]]}]}
                """));
    assertEquals("text", validator.validate(blocks).getFirst().get("type"));

    List<JsonNode> unknown = List.of(json.readTree("{\"type\":\"script\",\"text\":\"x\"}"));
    assertThrows(ApiException.class, () -> validator.validate(unknown));
  }

  @Test
  void rejectsBadEmbedImageVideoAndLimits() throws Exception {
    assertThrows(
        ApiException.class,
        () ->
            validator.validate(
                List.of(
                    json.readTree(
                        "{\"type\":\"embed\",\"url\":\"https://evil.example/embed/1\"}"))));

    assertThrows(
        ApiException.class,
        () ->
            validator.validate(
                List.of(
                    json.readTree(
                        "{\"type\":\"image\",\"layout\":\"single\",\"images\":[{\"key\":\"https://cdn.example/a.png\",\"alt\":\"x\"}]}"))));

    assertThrows(
        ApiException.class,
        () ->
            validator.validate(
                List.of(
                    json.readTree(
                        "{\"type\":\"image\",\"layout\":\"single\",\"images\":[{\"key\":\""
                            + UUID.randomUUID()
                            + "\",\"alt\":\"\"}]}"))));

    assertThrows(
        ApiException.class,
        () ->
            validator.validate(
                List.of(
                    json.readTree(
                        "{\"type\":\"videoLink\",\"url\":\"https://example.com/video.mp4\"}"))));

    List<JsonNode> many = new ArrayList<>();
    for (int i = 0; i < 201; i++) {
      many.add(json.readTree("{\"type\":\"callout\",\"tone\":\"info\",\"text\":\"x\"}"));
    }
    assertThrows(ApiException.class, () -> validator.validate(many));
  }
}
