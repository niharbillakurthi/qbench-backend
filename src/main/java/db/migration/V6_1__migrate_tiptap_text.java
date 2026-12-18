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
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Converts form-based text sub-blocks into TipTap JSON docs. Callouts become sibling top-level
 * blocks. Idempotent via rich_text_migration. Adds a "Migrated to rich text" version when content
 * changes.
 */
public class V6_1__migrate_tiptap_text extends BaseJavaMigration {

  private static final Logger log = LoggerFactory.getLogger(V6_1__migrate_tiptap_text.class);
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final TypeReference<List<Map<String, Object>>> LIST_MAP = new TypeReference<>() {};

  @Override
  public void migrate(Context context) throws Exception {
    Connection connection = context.getConnection();
    int modules = 0;
    int converted = 0;
    try (Statement statement = connection.createStatement();
        ResultSet moduleIds = statement.executeQuery("SELECT id FROM modules")) {
      while (moduleIds.next()) {
        long moduleId = moduleIds.getLong(1);
        if (already(connection, moduleId)) {
          continue;
        }
        int count = convertModule(connection, moduleId);
        mark(connection, moduleId, count);
        modules++;
        converted += count;
      }
    }
    log.info("V6 TipTap migrate: modules={}, blocksConverted={}", modules, converted);
  }

  private static boolean already(Connection connection, long moduleId) throws Exception {
    try (PreparedStatement ps =
        connection.prepareStatement("SELECT 1 FROM rich_text_migration WHERE module_id = ?")) {
      ps.setLong(1, moduleId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  private static void mark(Connection connection, long moduleId, int count) throws Exception {
    try (PreparedStatement ps =
        connection.prepareStatement(
            "INSERT INTO rich_text_migration (module_id, blocks_converted, migrated_at) VALUES (?,?,?)")) {
      ps.setLong(1, moduleId);
      ps.setInt(2, count);
      ps.setTimestamp(3, Timestamp.from(Instant.now()));
      ps.executeUpdate();
    }
  }

  private static int convertModule(Connection connection, long moduleId) throws Exception {
    List<VersionRow> versions = loadVersions(connection, moduleId);
    if (versions.isEmpty()) {
      return 0;
    }
    int total = 0;
    boolean anyChanged = false;
    Boolean keepPublished = null;
    List<Map<String, Object>> latestBlocks = null;
    Long createdBy = null;
    for (VersionRow row : versions) {
      Converted converted = convertBlocks(row.blocks);
      total += converted.convertedCount;
      if (converted.changed) {
        anyChanged = true;
        updateVersion(connection, row.id, converted.blocks);
      }
      keepPublished = row.published;
      latestBlocks = converted.blocks;
      createdBy = row.createdBy;
    }
    if (anyChanged && latestBlocks != null) {
      int next = versions.stream().mapToInt(v -> v.version).max().orElse(0) + 1;
      insertVersion(
          connection,
          moduleId,
          next,
          "Migrated to rich text",
          latestBlocks,
          Boolean.TRUE.equals(keepPublished),
          createdBy);
    }
    return total;
  }

  private static List<VersionRow> loadVersions(Connection connection, long moduleId)
      throws Exception {
    List<VersionRow> rows = new ArrayList<>();
    try (PreparedStatement ps =
        connection.prepareStatement(
            "SELECT id, version, blocks_json, published, created_by FROM module_note_versions WHERE module_id = ? ORDER BY version ASC")) {
      ps.setLong(1, moduleId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          VersionRow row = new VersionRow();
          row.id = rs.getLong("id");
          row.version = rs.getInt("version");
          row.blocks = JSON.readValue(rs.getString("blocks_json"), LIST_MAP);
          row.published = rs.getBoolean("published");
          long by = rs.getLong("created_by");
          row.createdBy = rs.wasNull() ? null : by;
          rows.add(row);
        }
      }
    }
    return rows;
  }

  private static void updateVersion(Connection connection, long id, List<Map<String, Object>> blocks)
      throws Exception {
    try (PreparedStatement ps =
        connection.prepareStatement("UPDATE module_note_versions SET blocks_json = ? WHERE id = ?")) {
      ps.setString(1, JSON.writeValueAsString(blocks));
      ps.setLong(2, id);
      ps.executeUpdate();
    }
  }

  private static void insertVersion(
      Connection connection,
      long moduleId,
      int version,
      String label,
      List<Map<String, Object>> blocks,
      boolean published,
      Long createdBy)
      throws Exception {
    try (PreparedStatement ps =
        connection.prepareStatement(
            """
            INSERT INTO module_note_versions
              (module_id, version, label, blocks_json, published, created_by, created_at)
            VALUES (?,?,?,?,?,?,?)
            """)) {
      ps.setLong(1, moduleId);
      ps.setInt(2, version);
      ps.setString(3, label);
      ps.setString(4, JSON.writeValueAsString(blocks));
      ps.setBoolean(5, published);
      if (createdBy == null) {
        ps.setObject(6, null);
      } else {
        ps.setLong(6, createdBy);
      }
      ps.setTimestamp(7, Timestamp.from(Instant.now()));
      ps.executeUpdate();
    }
  }

  @SuppressWarnings("unchecked")
  static Converted convertBlocks(List<Map<String, Object>> source) {
    List<Map<String, Object>> out = new ArrayList<>();
    int converted = 0;
    boolean changed = false;
    String now = Instant.now().toString();
    for (Map<String, Object> block : source == null ? List.<Map<String, Object>>of() : source) {
      if (!"text".equals(String.valueOf(block.get("type")))) {
        out.add(block);
        continue;
      }
      if (block.get("doc") instanceof Map<?, ?>) {
        out.add(block);
        continue;
      }
      Object raw = block.get("blocks");
      if (!(raw instanceof List<?> subs) || subs.isEmpty()) {
        Map<String, Object> text = new LinkedHashMap<>(block);
        text.remove("blocks");
        text.put("doc", emptyDoc());
        out.add(text);
        converted++;
        changed = true;
        continue;
      }
      List<Map<String, Object>> content = new ArrayList<>();
      List<Map<String, Object>> callouts = new ArrayList<>();
      for (Object item : subs) {
        if (!(item instanceof Map<?, ?> map)) {
          continue;
        }
        Map<String, Object> sub = (Map<String, Object>) map;
        String type = String.valueOf(sub.get("type"));
        if ("callout".equals(type)) {
          Map<String, Object> callout = new LinkedHashMap<>();
          callout.put("id", UUID.randomUUID().toString());
          callout.put("type", "callout");
          callout.put("title", String.valueOf(sub.getOrDefault("title", "")));
          callout.put("hidden", false);
          callout.put("createdAt", now);
          callout.put("updatedAt", now);
          callout.put("tone", "info");
          callout.put("text", String.valueOf(sub.getOrDefault("text", "")));
          callouts.add(callout);
          continue;
        }
        Map<String, Object> node = toTipTap(sub);
        if (node != null) {
          content.add(node);
        }
      }
      if (content.isEmpty()) {
        content.add(paragraph(""));
      }
      Map<String, Object> text = new LinkedHashMap<>(block);
      text.remove("blocks");
      Map<String, Object> doc = new LinkedHashMap<>();
      doc.put("type", "doc");
      doc.put("content", content);
      text.put("doc", doc);
      out.add(text);
      out.addAll(callouts);
      converted++;
      changed = true;
    }
    return new Converted(out, converted, changed);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> toTipTap(Map<String, Object> sub) {
    String type = String.valueOf(sub.get("type"));
    return switch (type) {
      case "heading" -> heading(2, String.valueOf(sub.getOrDefault("text", "")));
      case "paragraph" -> paragraph(String.valueOf(sub.getOrDefault("text", "")));
      case "list" -> bulletList((List<String>) sub.get("items"));
      case "steps" -> orderedList((List<String>) sub.get("items"));
      case "code" -> codeBlock(String.valueOf(sub.getOrDefault("code", "")), "text");
      case "equation" -> equation(String.valueOf(sub.getOrDefault("text", "")), false);
      case "table" -> tableNode((List<String>) sub.get("head"), (List<List<String>>) sub.get("rows"));
      default -> paragraph(String.valueOf(sub.getOrDefault("text", "")));
    };
  }

  private static Map<String, Object> emptyDoc() {
    Map<String, Object> doc = new LinkedHashMap<>();
    doc.put("type", "doc");
    doc.put("content", List.of(paragraph("")));
    return doc;
  }

  private static Map<String, Object> paragraph(String text) {
    Map<String, Object> node = new LinkedHashMap<>();
    node.put("type", "paragraph");
    if (text != null && !text.isBlank()) {
      node.put("content", List.of(textNode(text)));
    }
    return node;
  }

  private static Map<String, Object> heading(int level, String text) {
    Map<String, Object> node = new LinkedHashMap<>();
    node.put("type", "heading");
    node.put("attrs", Map.of("level", level));
    if (text != null && !text.isBlank()) {
      node.put("content", List.of(textNode(text)));
    }
    return node;
  }

  private static Map<String, Object> bulletList(List<String> items) {
    Map<String, Object> node = new LinkedHashMap<>();
    node.put("type", "bulletList");
    node.put("content", listItems(items));
    return node;
  }

  private static Map<String, Object> orderedList(List<String> items) {
    Map<String, Object> node = new LinkedHashMap<>();
    node.put("type", "orderedList");
    node.put("content", listItems(items));
    return node;
  }

  private static List<Map<String, Object>> listItems(List<String> items) {
    List<Map<String, Object>> out = new ArrayList<>();
    if (items == null || items.isEmpty()) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("type", "listItem");
      item.put("content", List.of(paragraph("")));
      out.add(item);
      return out;
    }
    for (String value : items) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("type", "listItem");
      item.put("content", List.of(paragraph(value == null ? "" : value)));
      out.add(item);
    }
    return out;
  }

  private static Map<String, Object> codeBlock(String code, String language) {
    Map<String, Object> node = new LinkedHashMap<>();
    node.put("type", "codeBlock");
    node.put("attrs", Map.of("language", language == null ? "text" : language));
    if (code != null && !code.isEmpty()) {
      node.put("content", List.of(textNode(code)));
    }
    return node;
  }

  private static Map<String, Object> equation(String latex, boolean inline) {
    Map<String, Object> node = new LinkedHashMap<>();
    node.put("type", "equation");
    node.put("attrs", Map.of("latex", latex == null ? "" : latex, "inline", inline));
    return node;
  }

  private static Map<String, Object> tableNode(List<String> head, List<List<String>> rows) {
    Map<String, Object> table = new LinkedHashMap<>();
    table.put("type", "table");
    List<Map<String, Object>> body = new ArrayList<>();
    if (head != null && !head.isEmpty()) {
      Map<String, Object> headerRow = new LinkedHashMap<>();
      headerRow.put("type", "tableRow");
      List<Map<String, Object>> cells = new ArrayList<>();
      for (String cell : head) {
        Map<String, Object> th = new LinkedHashMap<>();
        th.put("type", "tableHeader");
        th.put("content", List.of(paragraph(cell == null ? "" : cell)));
        cells.add(th);
      }
      headerRow.put("content", cells);
      body.add(headerRow);
    }
    if (rows != null) {
      for (List<String> row : rows) {
        Map<String, Object> tr = new LinkedHashMap<>();
        tr.put("type", "tableRow");
        List<Map<String, Object>> cells = new ArrayList<>();
        for (String cell : row == null ? List.<String>of() : row) {
          Map<String, Object> td = new LinkedHashMap<>();
          td.put("type", "tableCell");
          td.put("content", List.of(paragraph(cell == null ? "" : cell)));
          cells.add(td);
        }
        tr.put("content", cells);
        body.add(tr);
      }
    }
    table.put("content", body);
    return table;
  }

  private static Map<String, Object> textNode(String text) {
    Map<String, Object> node = new LinkedHashMap<>();
    node.put("type", "text");
    node.put("text", text);
    return node;
  }

  private static final class VersionRow {
    long id;
    int version;
    List<Map<String, Object>> blocks;
    boolean published;
    Long createdBy;
  }

  static final class Converted {
    final List<Map<String, Object>> blocks;
    final int convertedCount;
    final boolean changed;

    Converted(List<Map<String, Object>> blocks, int convertedCount, boolean changed) {
      this.blocks = blocks;
      this.convertedCount = convertedCount;
      this.changed = changed;
    }
  }
}
