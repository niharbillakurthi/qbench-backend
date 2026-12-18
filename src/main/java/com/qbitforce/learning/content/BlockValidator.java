package com.qbitforce.learning.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.AppProperties;
import com.qbitforce.learning.media.MediaAssetRepository;
import java.net.URI;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class BlockValidator {

  private static final Pattern HTML = Pattern.compile("<\\s*/?\\s*[A-Za-z!]");
  private static final Pattern MEDIA_KEY =
      Pattern.compile(
          "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
  private static final int MAX_BLOCKS = 200;
  private static final int MAX_BYTES = 512 * 1024;
  private static final Set<String> TOP_TYPES =
      Set.of(
          "text",
          "videoLink",
          "videoUpload",
          "image",
          "file",
          "quickCheck",
          "embed",
          "callout",
          "comingSoon");
  private static final Set<String> TEXT_SUB =
      Set.of("heading", "paragraph", "list", "steps", "callout", "equation", "table", "code");
  private static final Set<String> COMMON =
      Set.of("id", "type", "title", "hidden", "createdAt", "updatedAt");

  private final ObjectMapper json;
  private final MediaAssetRepository mediaAssets;
  private final AppProperties properties;

  public BlockValidator(
      ObjectMapper json, MediaAssetRepository mediaAssets, AppProperties properties) {
    this.json = json;
    this.mediaAssets = mediaAssets;
    this.properties = properties;
  }

  public List<Map<String, Object>> validate(List<JsonNode> blocks) {
    if (blocks == null) {
      throw invalid("Blocks are required");
    }
    List<JsonNode> incoming = maybeWrapLegacy(blocks);
    if (incoming.size() > MAX_BLOCKS) {
      throw invalid("A module can have at most " + MAX_BLOCKS + " blocks");
    }
    List<Map<String, Object>> clean = new ArrayList<>();
    for (int i = 0; i < incoming.size(); i++) {
      clean.add(one(incoming.get(i), i));
    }
    try {
      byte[] bytes = json.writeValueAsBytes(clean);
      if (bytes.length > MAX_BYTES) {
        throw invalid("Module content must be under 512 KB");
      }
    } catch (ApiException exception) {
      throw exception;
    } catch (Exception exception) {
      throw invalid("Module content could not be checked");
    }
    return clean;
  }

  /** True when the first block already uses the top-level content-block model. */
  public static boolean isTopLevelFormat(List<Map<String, Object>> blocks) {
    if (blocks == null || blocks.isEmpty()) {
      return true;
    }
    Object type = blocks.getFirst().get("type");
    return type instanceof String && TOP_TYPES.contains(type);
  }

  private List<JsonNode> maybeWrapLegacy(List<JsonNode> blocks) {
    if (blocks.isEmpty()) {
      return blocks;
    }
    String type = blocks.getFirst().path("type").asText("");
    if (TOP_TYPES.contains(type)) {
      return blocks;
    }
    String now = LocalDateTime.now(ZoneOffset.UTC).toString();
    List<JsonNode> out = new ArrayList<>();
    List<Map<String, Object>> textSubs = new ArrayList<>();
    for (JsonNode block : blocks) {
      String subType = block.path("type").asText("");
      if ("pending".equals(subType)) {
        flushText(out, textSubs, now);
        Map<String, Object> soon = new LinkedHashMap<>();
        soon.put("id", UUID.randomUUID().toString());
        soon.put("type", "comingSoon");
        soon.put("title", "");
        soon.put("hidden", false);
        soon.put("createdAt", now);
        soon.put("updatedAt", now);
        soon.put("what", block.path("what").asText(""));
        soon.put("waitingFor", block.path("waitingFor").asText(""));
        out.add(json.valueToTree(soon));
      } else if (TEXT_SUB.contains(subType)) {
        @SuppressWarnings("unchecked")
        Map<String, Object> mapped = json.convertValue(block, Map.class);
        textSubs.add(mapped);
      }
    }
    flushText(out, textSubs, now);
    return out.isEmpty() ? blocks : out;
  }

  private void flushText(
      List<JsonNode> out, List<Map<String, Object>> textSubs, String now) {
    if (textSubs.isEmpty()) {
      return;
    }
    Map<String, Object> wrapper = new LinkedHashMap<>();
    wrapper.put("id", UUID.randomUUID().toString());
    wrapper.put("type", "text");
    wrapper.put("title", "");
    wrapper.put("hidden", false);
    wrapper.put("createdAt", now);
    wrapper.put("updatedAt", now);
    wrapper.put("blocks", new ArrayList<>(textSubs));
    out.add(json.valueToTree(wrapper));
    textSubs.clear();
  }

  private Map<String, Object> one(JsonNode node, int index) {
    if (node == null || !node.isObject()) {
      throw invalid("Block " + (index + 1) + " must be an object");
    }
    String type = text(node, "type", index, true);
    if (!TOP_TYPES.contains(type)) {
      throw invalid("Block " + (index + 1) + " has an unknown type");
    }
    Map<String, Object> out = common(node, index, type);
    return switch (type) {
      case "text" -> textBlock(node, index, out);
      case "videoLink" -> videoLink(node, index, out);
      case "videoUpload" -> videoUpload(node, index, out);
      case "image" -> imageBlock(node, index, out);
      case "file" -> fileBlock(node, index, out);
      case "quickCheck" -> quickCheck(node, index, out);
      case "embed" -> embed(node, index, out);
      case "callout" -> callout(node, index, out);
      case "comingSoon" -> comingSoon(node, index, out);
      default -> throw invalid("Block " + (index + 1) + " has an unknown type");
    };
  }

  private Map<String, Object> common(JsonNode node, int index, String type) {
    Map<String, Object> out = new LinkedHashMap<>();
    String id = text(node, "id", index, false);
    if (id.isBlank()) {
      id = UUID.randomUUID().toString();
    } else if (!MEDIA_KEY.matcher(id).matches()) {
      throw invalid("Block " + (index + 1) + " id must be a UUID");
    }
    out.put("id", id);
    out.put("type", type);
    out.put("title", limited(text(node, "title", index, false), 200, "Title"));
    out.put("hidden", bool(node, "hidden", false));
    String now = LocalDateTime.now(ZoneOffset.UTC).toString();
    String created = text(node, "createdAt", index, false);
    out.put("createdAt", created.isBlank() ? now : created);
    out.put("updatedAt", now);
    return out;
  }

  private Map<String, Object> textBlock(JsonNode node, int index, Map<String, Object> out) {
    rejectUnknown(node, index, union(COMMON, Set.of("blocks")));
    JsonNode children = node.get("blocks");
    if (children == null || !children.isArray()) {
      throw invalid("Block " + (index + 1) + " text needs a blocks array");
    }
    if (children.size() > MAX_BLOCKS) {
      throw invalid("Block " + (index + 1) + " text has too many sub-blocks");
    }
    List<Map<String, Object>> sub = new ArrayList<>();
    for (int i = 0; i < children.size(); i++) {
      sub.add(textSub(children.get(i), index, i));
    }
    out.put("blocks", sub);
    return out;
  }

  private Map<String, Object> textSub(JsonNode node, int parent, int index) {
    if (node == null || !node.isObject()) {
      throw invalid("Block " + (parent + 1) + " sub-block " + (index + 1) + " must be an object");
    }
    String type = text(node, "type", parent, true);
    String label = "Block " + (parent + 1) + " sub-block " + (index + 1);
    return switch (type) {
      case "heading" ->
          object(
              node,
              label,
              Set.of("type", "text"),
              Map.of(
                  "type",
                  "heading",
                  "text",
                  limited(text(node, "text", parent, true), 300, "Heading")));
      case "paragraph" ->
          object(
              node,
              label,
              Set.of("type", "text"),
              Map.of(
                  "type",
                  "paragraph",
                  "text",
                  limited(text(node, "text", parent, true), 20000, "Paragraph")));
      case "list", "steps" -> items(node, label, type);
      case "callout" ->
          object(
              node,
              label,
              Set.of("type", "title", "text"),
              Map.of(
                  "type",
                  "callout",
                  "title",
                  limited(text(node, "title", parent, true), 200, "Callout title"),
                  "text",
                  limited(text(node, "text", parent, true), 8000, "Callout text")));
      case "equation" ->
          object(
              node,
              label,
              Set.of("type", "label", "text"),
              Map.of(
                  "type",
                  "equation",
                  "label",
                  limited(text(node, "label", parent, false), 80, "Equation label"),
                  "text",
                  limited(text(node, "text", parent, true), 2000, "Equation")));
      case "table" -> table(node, label);
      case "code" ->
          object(
              node,
              label,
              Set.of("type", "file", "code"),
              Map.of(
                  "type",
                  "code",
                  "file",
                  limited(text(node, "file", parent, false), 160, "Code file"),
                  "code",
                  limited(text(node, "code", parent, true), 40000, "Code")));
      default -> throw invalid(label + " has an unknown type");
    };
  }

  private Map<String, Object> videoLink(JsonNode node, int index, Map<String, Object> out) {
    rejectUnknown(
        node,
        index,
        union(COMMON, Set.of("url", "videoTitle", "startSeconds", "durationSeconds", "note")));
    String url = limited(text(node, "url", index, true), 2000, "Video URL");
    VideoUrls.Parsed parsed;
    try {
      parsed = VideoUrls.parse(url);
    } catch (ApiException exception) {
      throw invalid("Block " + (index + 1) + ": " + exception.getMessage());
    }
    if (!"YOUTUBE".equals(parsed.provider()) && !"VIMEO".equals(parsed.provider())) {
      throw invalid("Block " + (index + 1) + " video link must be YouTube or Vimeo");
    }
    out.put("url", parsed.url());
    out.put("provider", parsed.provider());
    out.put("videoId", parsed.videoId());
    out.put("videoTitle", limited(text(node, "videoTitle", index, false), 200, "Video title"));
    out.put("startSeconds", intValue(node, "startSeconds", index, 0, 86400));
    Integer duration = optionalInt(node, "durationSeconds", index, 0, 86400);
    if (duration != null) {
      out.put("durationSeconds", duration);
    }
    out.put("note", limited(text(node, "note", index, false), 2000, "Video note"));
    return out;
  }

  private Map<String, Object> videoUpload(JsonNode node, int index, Map<String, Object> out) {
    rejectUnknown(
        node,
        index,
        union(
            COMMON,
            Set.of(
                "mediaKey",
                "videoTitle",
                "posterKey",
                "captionsKey",
                "durationSeconds",
                "startSeconds")));
    String mediaKey = requireMediaKey(node, index, "mediaKey", "VIDEO");
    out.put("mediaKey", mediaKey);
    out.put("videoTitle", limited(text(node, "videoTitle", index, false), 200, "Video title"));
    String poster = text(node, "posterKey", index, false);
    if (!poster.isBlank()) {
      out.put("posterKey", requireMediaKeyValue(poster, index, "IMAGE"));
    }
    String captions = text(node, "captionsKey", index, false);
    if (!captions.isBlank()) {
      out.put("captionsKey", requireMediaKeyValue(captions, index, "FILE"));
    }
    Integer duration = optionalInt(node, "durationSeconds", index, 0, 86400);
    if (duration != null) {
      out.put("durationSeconds", duration);
    }
    out.put("startSeconds", intValue(node, "startSeconds", index, 0, 86400));
    return out;
  }

  private Map<String, Object> fileBlock(JsonNode node, int index, Map<String, Object> out) {
    rejectUnknown(node, index, union(COMMON, Set.of("mediaKey", "displayName", "description")));
    out.put("mediaKey", requireMediaKey(node, index, "mediaKey", "FILE"));
    out.put("displayName", limited(text(node, "displayName", index, false), 200, "Display name"));
    out.put("description", limited(text(node, "description", index, false), 2000, "Description"));
    return out;
  }

  private String requireMediaKey(JsonNode node, int index, String field, String kind) {
    return requireMediaKeyValue(limited(text(node, field, index, true), 80, field), index, kind);
  }

  private String requireMediaKeyValue(String key, int index, String kind) {
    if (!MEDIA_KEY.matcher(key).matches()) {
      throw invalid("Block " + (index + 1) + " media key is invalid");
    }
    var asset =
        mediaAssets
            .findByPublicKey(key)
            .orElseThrow(() -> invalid("Block " + (index + 1) + " media was not found"));
    if (!"READY".equals(asset.getStatus()) || !kind.equals(asset.getKind())) {
      throw invalid("Block " + (index + 1) + " media must be a ready " + kind.toLowerCase());
    }
    return key;
  }

  private Map<String, Object> imageBlock(JsonNode node, int index, Map<String, Object> out) {
    rejectUnknown(node, index, union(COMMON, Set.of("layout", "images")));
    String layout = text(node, "layout", index, false);
    if (layout.isBlank()) {
      layout = "single";
    }
    if (!"single".equals(layout) && !"gallery".equals(layout)) {
      throw invalid("Block " + (index + 1) + " layout must be single or gallery");
    }
    JsonNode images = node.get("images");
    if (images == null || !images.isArray() || images.isEmpty() || images.size() > 24) {
      throw invalid("Block " + (index + 1) + " needs 1 to 24 images");
    }
    List<Map<String, Object>> rows = new ArrayList<>();
    for (int i = 0; i < images.size(); i++) {
      JsonNode image = images.get(i);
      if (image == null || !image.isObject()) {
        throw invalid("Block " + (index + 1) + " image " + (i + 1) + " is invalid");
      }
      rejectUnknown(image, index, Set.of("key", "alt", "caption"));
      String key = limited(text(image, "key", index, true), 80, "Image key");
      if (!MEDIA_KEY.matcher(key).matches()
          || key.startsWith("http://")
          || key.startsWith("https://")
          || key.contains("/")) {
        throw invalid("Block " + (index + 1) + " images cannot use external URLs");
      }
      requireMediaKeyValue(key, index, "IMAGE");
      String alt = limited(text(image, "alt", index, true), 300, "Image description");
      if (alt.isBlank()) {
        throw invalid("Block " + (index + 1) + " image alt text is required");
      }
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("key", key);
      row.put("alt", alt);
      row.put("caption", limited(text(image, "caption", index, false), 1000, "Caption"));
      rows.add(row);
    }
    out.put("layout", layout);
    out.put("images", rows);
    return out;
  }

  private Map<String, Object> quickCheck(JsonNode node, int index, Map<String, Object> out) {
    rejectUnknown(
        node, index, union(COMMON, Set.of("question", "options", "correctOptionId", "explanation")));
    out.put("question", limited(text(node, "question", index, true), 2000, "Question"));
    JsonNode options = node.get("options");
    if (options == null || !options.isArray() || options.size() < 2 || options.size() > 6) {
      throw invalid("Block " + (index + 1) + " needs 2 to 6 options");
    }
    List<Map<String, Object>> rows = new ArrayList<>();
    Set<String> ids = new java.util.HashSet<>();
    for (int i = 0; i < options.size(); i++) {
      JsonNode option = options.get(i);
      if (option == null || !option.isObject()) {
        throw invalid("Block " + (index + 1) + " option " + (i + 1) + " is invalid");
      }
      rejectUnknown(option, index, Set.of("id", "text"));
      String id = text(option, "id", index, false);
      if (id.isBlank()) {
        id = UUID.randomUUID().toString();
      }
      if (!ids.add(id)) {
        throw invalid("Block " + (index + 1) + " has duplicate option ids");
      }
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("id", id);
      row.put("text", limited(text(option, "text", index, true), 500, "Option"));
      rows.add(row);
    }
    String correct = limited(text(node, "correctOptionId", index, true), 80, "Correct option");
    if (!ids.contains(correct)) {
      throw invalid("Block " + (index + 1) + " correct option must match an option id");
    }
    out.put("options", rows);
    out.put("correctOptionId", correct);
    out.put("explanation", limited(text(node, "explanation", index, false), 4000, "Explanation"));
    return out;
  }

  private Map<String, Object> embed(JsonNode node, int index, Map<String, Object> out) {
    rejectUnknown(node, index, union(COMMON, Set.of("url")));
    String url = limited(text(node, "url", index, true), 2000, "Embed URL");
    URI uri;
    try {
      uri = URI.create(url);
    } catch (IllegalArgumentException exception) {
      throw invalid("Block " + (index + 1) + " embed URL is invalid");
    }
    if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
      throw invalid("Block " + (index + 1) + " embed URL must be https");
    }
    String host = uri.getHost().toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
    List<String> allowed = properties.embedAllowHosts();
    if (allowed == null || allowed.stream().noneMatch(host::equalsIgnoreCase)) {
      throw invalid("Block " + (index + 1) + " embed host is not allowlisted");
    }
    out.put("url", url);
    return out;
  }

  private Map<String, Object> callout(JsonNode node, int index, Map<String, Object> out) {
    rejectUnknown(node, index, union(COMMON, Set.of("tone", "text")));
    String tone = text(node, "tone", index, false);
    if (tone.isBlank()) {
      tone = "info";
    }
    if (!Set.of("info", "tip", "warning").contains(tone)) {
      throw invalid("Block " + (index + 1) + " tone must be info, tip, or warning");
    }
    out.put("tone", tone);
    out.put("text", limited(text(node, "text", index, true), 8000, "Callout text"));
    return out;
  }

  private Map<String, Object> comingSoon(JsonNode node, int index, Map<String, Object> out) {
    rejectUnknown(node, index, union(COMMON, Set.of("what", "waitingFor")));
    out.put("what", limited(text(node, "what", index, false), 500, "Pending item"));
    out.put("waitingFor", limited(text(node, "waitingFor", index, false), 200, "Waiting for"));
    return out;
  }

  private Map<String, Object> items(JsonNode node, String label, String type) {
    rejectUnknownLabeled(node, label, Set.of("type", "items"));
    JsonNode items = node.get("items");
    if (items == null || !items.isArray() || items.isEmpty() || items.size() > 50) {
      throw invalid(label + " needs 1 to 50 items");
    }
    List<String> values = new ArrayList<>();
    for (JsonNode item : items) {
      if (!item.isTextual()) {
        throw invalid(label + " items must be text");
      }
      values.add(limited(item.asText(), 4000, "Item"));
    }
    return Map.of("type", type, "items", values);
  }

  private Map<String, Object> table(JsonNode node, String label) {
    rejectUnknownLabeled(node, label, Set.of("type", "head", "rows"));
    List<String> head = stringArray(node.get("head"), label, "head", 12);
    if (head.isEmpty()) {
      throw invalid(label + " table needs a header");
    }
    JsonNode rows = node.get("rows");
    if (rows == null || !rows.isArray() || rows.size() > 80) {
      throw invalid(label + " table rows are invalid");
    }
    List<List<String>> body = new ArrayList<>();
    for (JsonNode row : rows) {
      if (!row.isArray() || row.size() != head.size()) {
        throw invalid(label + " has a row that does not match the header");
      }
      List<String> cells = new ArrayList<>();
      for (JsonNode cell : row) {
        if (!cell.isTextual()) {
          throw invalid(label + " table cells must be text");
        }
        cells.add(limited(cell.asText(), 2000, "Table cell"));
      }
      body.add(cells);
    }
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("type", "table");
    result.put("head", head);
    result.put("rows", body);
    return result;
  }

  private List<String> stringArray(JsonNode node, String label, String field, int max) {
    if (node == null || !node.isArray() || node.size() > max) {
      throw invalid(label + " " + field + " is invalid");
    }
    List<String> values = new ArrayList<>();
    for (JsonNode item : node) {
      if (!item.isTextual()) {
        throw invalid(label + " " + field + " must be text");
      }
      values.add(limited(item.asText(), 2000, field));
    }
    return values;
  }

  private Map<String, Object> object(
      JsonNode node, String label, Set<String> allowed, Map<String, Object> value) {
    rejectUnknownLabeled(node, label, allowed);
    return value;
  }

  private void rejectUnknown(JsonNode node, int index, Set<String> allowed) {
    rejectUnknownLabeled(node, "Block " + (index + 1), allowed);
  }

  private void rejectUnknownLabeled(JsonNode node, String label, Set<String> allowed) {
    node.fieldNames()
        .forEachRemaining(
            field -> {
              if (!allowed.contains(field)) {
                throw invalid(label + " has an unknown field: " + field);
              }
            });
  }

  private static Set<String> union(Set<String> a, Set<String> b) {
    Set<String> out = new java.util.HashSet<>(a);
    out.addAll(b);
    return out;
  }

  private String text(JsonNode node, String field, int index, boolean required) {
    JsonNode value = node.get(field);
    if (value == null || value.isNull()) {
      if (required) {
        throw invalid("Block " + (index + 1) + " is missing " + field);
      }
      return "";
    }
    if (value.isNumber() || value.isBoolean()) {
      return value.asText();
    }
    if (!value.isTextual()) {
      throw invalid("Block " + (index + 1) + " field " + field + " must be text");
    }
    return value.asText();
  }

  private boolean bool(JsonNode node, String field, boolean fallback) {
    JsonNode value = node.get(field);
    if (value == null || value.isNull()) {
      return fallback;
    }
    if (value.isBoolean()) {
      return value.asBoolean();
    }
    throw invalid("Field " + field + " must be true or false");
  }

  private int intValue(JsonNode node, String field, int index, int min, int max) {
    Integer value = optionalInt(node, field, index, min, max);
    return value == null ? min : value;
  }

  private Integer optionalInt(JsonNode node, String field, int index, int min, int max) {
    JsonNode value = node.get(field);
    if (value == null || value.isNull() || (value.isTextual() && value.asText().isBlank())) {
      return null;
    }
    if (!value.isNumber() && !value.isTextual()) {
      throw invalid("Block " + (index + 1) + " field " + field + " must be a number");
    }
    int parsed;
    try {
      parsed = value.isNumber() ? value.asInt() : Integer.parseInt(value.asText().trim());
    } catch (NumberFormatException exception) {
      throw invalid("Block " + (index + 1) + " field " + field + " must be a number");
    }
    if (parsed < min || parsed > max) {
      throw invalid("Block " + (index + 1) + " field " + field + " is out of range");
    }
    return parsed;
  }

  private String limited(String value, int max, String label) {
    if (value == null) {
      value = "";
    }
    String trimmed = value.strip();
    if (trimmed.length() > max) {
      throw invalid(label + " is too long");
    }
    if (HTML.matcher(trimmed).find()) {
      throw invalid(label + " cannot contain HTML");
    }
    return trimmed;
  }

  private static ApiException invalid(String message) {
    return new ApiException(400, message, "INVALID_BLOCK");
  }
}
