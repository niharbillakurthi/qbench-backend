package db.migration;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Converts module_media + note sub-blocks into top-level content blocks. Idempotent via
 * content_block_migration.
 */
public class V4_1__migrate_module_content_blocks extends BaseJavaMigration {

  private static final Logger log = LoggerFactory.getLogger(V4_1__migrate_module_content_blocks.class);
  private static final Pattern MEDIA_PATH = Pattern.compile("^/api/media/([^/?#]+)$");
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final TypeReference<List<Map<String, Object>>> LIST_MAP = new TypeReference<>() {};

  @Override
  public void migrate(Context context) throws Exception {
    Connection connection = context.getConnection();
    int modules = 0;
    int blocks = 0;
    try (Statement statement = connection.createStatement();
        ResultSet moduleIds = statement.executeQuery("SELECT id FROM modules")) {
      while (moduleIds.next()) {
        long moduleId = moduleIds.getLong(1);
        if (alreadyMigrated(connection, moduleId)) {
          continue;
        }
        int created = convertModule(connection, moduleId);
        markMigrated(connection, moduleId, created);
        modules++;
        blocks += created;
      }
    }
    log.info("V4 content blocks: modulesConverted={}, blocksCreated={}", modules, blocks);
  }

  private static boolean alreadyMigrated(Connection connection, long moduleId) throws Exception {
    try (PreparedStatement ps =
        connection.prepareStatement("SELECT 1 FROM content_block_migration WHERE module_id = ?")) {
      ps.setLong(1, moduleId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  private static void markMigrated(Connection connection, long moduleId, int created)
      throws Exception {
    try (PreparedStatement ps =
        connection.prepareStatement(
            "INSERT INTO content_block_migration (module_id, blocks_created, migrated_at) VALUES (?,?,?)")) {
      ps.setLong(1, moduleId);
      ps.setInt(2, created);
      ps.setTimestamp(3, Timestamp.from(Instant.now()));
      ps.executeUpdate();
    }
  }

  private static int convertModule(Connection connection, long moduleId) throws Exception {
    List<Map<String, Object>> blocks = new ArrayList<>();
    String now = Instant.now().toString();

    try (PreparedStatement ps =
        connection.prepareStatement(
            """
            SELECT media_type, source_url, provider, video_id, video_title, duration_seconds,
                   start_seconds, transcript_note
            FROM module_media WHERE module_id = ?
            """)) {
      ps.setLong(1, moduleId);
      try (ResultSet rs = ps.executeQuery()) {
        if (rs.next() && "VIDEO_URL".equals(rs.getString("media_type"))) {
          String url = rs.getString("source_url");
          if (url != null && !url.isBlank()) {
            Map<String, Object> video = common("videoLink", now);
            video.put("url", url);
            String provider = rs.getString("provider");
            if (provider != null) {
              video.put("provider", provider);
            }
            String videoId = rs.getString("video_id");
            if (videoId != null) {
              video.put("videoId", videoId);
            }
            video.put("videoTitle", nullToEmpty(rs.getString("video_title")));
            video.put("startSeconds", rs.getInt("start_seconds"));
            int duration = rs.getInt("duration_seconds");
            if (!rs.wasNull()) {
              video.put("durationSeconds", duration);
            }
            video.put("note", nullToEmpty(rs.getString("transcript_note")));
            blocks.add(video);
          }
        }
      }
    }

    List<Map<String, Object>> images = new ArrayList<>();
    try (PreparedStatement ps =
        connection.prepareStatement(
            """
            SELECT image_url, alt_text, caption
            FROM module_images WHERE module_id = ? ORDER BY sort_order ASC, id ASC
            """)) {
      ps.setLong(1, moduleId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          String key = mediaKey(rs.getString("image_url"));
          if (key == null) {
            continue;
          }
          Map<String, Object> image = new LinkedHashMap<>();
          image.put("key", key);
          image.put("alt", nullToEmpty(rs.getString("alt_text")));
          image.put("caption", nullToEmpty(rs.getString("caption")));
          images.add(image);
        }
      }
    }
    if (!images.isEmpty()) {
      Map<String, Object> imageBlock = common("image", now);
      imageBlock.put("layout", images.size() > 1 ? "gallery" : "single");
      imageBlock.put("images", images);
      blocks.add(imageBlock);
    }

    NoteSnapshot notes = latestNotes(connection, moduleId);
    if (notes != null && notes.blocks != null && !notes.blocks.isEmpty()) {
      if (isTopLevel(notes.blocks)) {
        // Already new format (e.g. re-run); keep as-is without duplicating media.
        blocks = new ArrayList<>(notes.blocks);
      } else {
        List<Map<String, Object>> textSubs = new ArrayList<>();
        for (Map<String, Object> block : notes.blocks) {
          Object type = block.get("type");
          if ("pending".equals(type)) {
            flushText(blocks, textSubs, now);
            Map<String, Object> soon = common("comingSoon", now);
            soon.put("what", String.valueOf(block.getOrDefault("what", "")));
            soon.put("waitingFor", String.valueOf(block.getOrDefault("waitingFor", "")));
            blocks.add(soon);
          } else {
            textSubs.add(block);
          }
        }
        flushText(blocks, textSubs, now);
      }
    }

    boolean published = notes != null && notes.published;
    if (!published) {
      try (PreparedStatement ps =
          connection.prepareStatement("SELECT status FROM modules WHERE id = ?")) {
        ps.setLong(1, moduleId);
        try (ResultSet rs = ps.executeQuery()) {
          if (rs.next() && "PUBLISHED".equals(rs.getString(1)) && !blocks.isEmpty()) {
            published = true;
          }
        }
      }
    }

    int nextVersion = maxVersion(connection, moduleId) + 1;
    try (PreparedStatement ps =
        connection.prepareStatement(
            """
            INSERT INTO module_note_versions
              (module_id, version, label, blocks_json, published, created_by, created_at)
            VALUES (?, ?, ?, CAST(? AS JSON), ?, NULL, ?)
            """)) {
      ps.setLong(1, moduleId);
      ps.setInt(2, nextVersion);
      ps.setString(3, "Migrated to blocks");
      ps.setString(4, JSON.writeValueAsString(blocks));
      ps.setBoolean(5, published);
      ps.setTimestamp(6, Timestamp.from(Instant.now()));
      ps.executeUpdate();
    }
    return blocks.size();
  }

  private static NoteSnapshot latestNotes(Connection connection, long moduleId) throws Exception {
    try (PreparedStatement ps =
        connection.prepareStatement(
            """
            SELECT blocks_json, published FROM module_note_versions
            WHERE module_id = ? ORDER BY version DESC LIMIT 1
            """)) {
      ps.setLong(1, moduleId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return null;
        }
        String raw = rs.getString(1);
        List<Map<String, Object>> blocks =
            raw == null || raw.isBlank() ? List.of() : JSON.readValue(raw, LIST_MAP);
        return new NoteSnapshot(blocks, rs.getBoolean(2));
      }
    }
  }

  private static int maxVersion(Connection connection, long moduleId) throws Exception {
    try (PreparedStatement ps =
        connection.prepareStatement(
            "SELECT COALESCE(MAX(version), 0) FROM module_note_versions WHERE module_id = ?")) {
      ps.setLong(1, moduleId);
      try (ResultSet rs = ps.executeQuery()) {
        rs.next();
        return rs.getInt(1);
      }
    }
  }

  private static boolean isTopLevel(List<Map<String, Object>> blocks) {
    if (blocks.isEmpty()) {
      return true;
    }
    Object type = blocks.getFirst().get("type");
    return "text".equals(type)
        || "videoLink".equals(type)
        || "image".equals(type)
        || "quickCheck".equals(type)
        || "embed".equals(type)
        || "callout".equals(type)
        || "comingSoon".equals(type)
        || "videoUpload".equals(type)
        || "file".equals(type);
  }

  private static void flushText(
      List<Map<String, Object>> blocks, List<Map<String, Object>> textSubs, String now) {
    if (textSubs.isEmpty()) {
      return;
    }
    Map<String, Object> text = common("text", now);
    text.put("blocks", new ArrayList<>(textSubs));
    blocks.add(text);
    textSubs.clear();
  }

  private static Map<String, Object> common(String type, String now) {
    Map<String, Object> block = new LinkedHashMap<>();
    block.put("id", UUID.randomUUID().toString());
    block.put("type", type);
    block.put("title", "");
    block.put("hidden", false);
    block.put("createdAt", now);
    block.put("updatedAt", now);
    return block;
  }

  private static String mediaKey(String url) {
    if (url == null || url.isBlank()) {
      return null;
    }
    Matcher matcher = MEDIA_PATH.matcher(url.trim());
    return matcher.matches() ? matcher.group(1) : null;
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }

  private record NoteSnapshot(List<Map<String, Object>> blocks, boolean published) {}
}
