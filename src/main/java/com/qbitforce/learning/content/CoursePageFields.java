package com.qbitforce.learning.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.qbitforce.learning.config.ApiException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class CoursePageFields {

  private static final Set<String> SERIES_STATUS = Set.of("AVAILABLE", "COMING_SOON");
  private static final Set<String> AUDIENCE = Set.of("UG", "PG", "UG_PG");
  private static final Set<String> JOURNEY_TYPE = Set.of("WEEKS", "MODES");
  private static final Set<String> BENCH_TYPE = Set.of("MODEL_3D", "DIAGRAM", "IMAGE");
  private static final Set<String> TRACK =
      Set.of("DEVICES", "SENSING", "COMMUNICATION", "OTHER");

  private final ObjectMapper json;

  public CoursePageFields(ObjectMapper json) {
    this.json = json;
  }

  public String sanitizePlain(String value) {
    return sanitizePlain(value, 4000);
  }

  public String sanitizePlain(String value, int maxLen) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String trimmed = value.trim();
    if (trimmed.length() > maxLen) {
      throw invalid("Text is too long");
    }
    return trimmed;
  }

  public String validateBenchTourUrl(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String trimmed = value.trim();
    if (trimmed.length() > 200) {
      throw invalid("Bench tour URL is too long");
    }
    String lower = trimmed.toLowerCase(Locale.ROOT);
    if (!trimmed.startsWith("/")
        || trimmed.startsWith("//")
        || lower.startsWith("javascript:")
        || lower.startsWith("data:")
        || lower.startsWith("http")) {
      throw invalid("Bench tour URL must be a same-site path");
    }
    return trimmed;
  }

  public String parseKeyFacts(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray()) {
      throw invalid("Key facts must be an array");
    }
    if (node.size() > 4) {
      throw invalid("Key facts allows at most four items");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (!item.isObject()) {
        throw invalid("Each key fact must be an object");
      }
      String value = requiredText(item, "value", 80);
      String label = requiredText(item, "label", 80);
      out.addObject().put("value", value).put("label", label);
    }
    return write(out);
  }

  public String parseWorkflowSteps(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray() || node.isEmpty()) {
      throw invalid("Workflow steps must be a non-empty array of strings");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (!item.isTextual() || item.asText().isBlank()) {
        throw invalid("Workflow steps must be non-empty strings");
      }
      String step = item.asText().trim();
      if (step.length() > 80) {
        throw invalid("A workflow step is too long");
      }
      out.add(step);
    }
    return write(out);
  }

  public String parseOutcomes(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray()) {
      throw invalid("Outcomes must be an array");
    }
    if (node.size() > 6) {
      throw invalid("Outcomes allows at most six items");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (item.isTextual()) {
        String text = sanitizePlain(item.asText());
        if (text == null) {
          throw invalid("Outcomes must be non-empty strings");
        }
        out.add(text);
      } else if (item.isObject()) {
        String title = requiredText(item, "title", 200);
        String body = optionalText(item, "body", 800);
        var row = out.addObject().put("title", title);
        if (body != null) {
          row.put("body", body);
        }
      } else {
        throw invalid("Each outcome must be a string or object");
      }
    }
    return write(out);
  }

  public String parseJourney(String journeyType, JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (journeyType == null || journeyType.isBlank()) {
      throw invalid("Journey type is required when journey is set");
    }
    String type = journeyType.trim().toUpperCase(Locale.ROOT);
    if (!JOURNEY_TYPE.contains(type)) {
      throw invalid("Journey type is not valid");
    }
    if (!node.isArray() || node.isEmpty()) {
      throw invalid("Journey must be a non-empty array");
    }
    ArrayNode out = json.createArrayNode();
    if ("WEEKS".equals(type)) {
      for (JsonNode item : node) {
        if (!item.isObject()) {
          throw invalid("Week journey items must be objects");
        }
        String weeks = requiredText(item, "weeks", 40);
        String title = requiredText(item, "title", 200);
        String body = optionalText(item, "body", 800);
        var row = out.addObject().put("weeks", weeks).put("title", title);
        if (body != null) {
          row.put("body", body);
        }
      }
    } else {
      for (JsonNode item : node) {
        if (!item.isObject()) {
          throw invalid("Mode journey items must be objects");
        }
        String mode = requiredText(item, "mode", 40);
        String title = requiredText(item, "title", 200);
        String body = optionalText(item, "body", 800);
        var row = out.addObject().put("mode", mode).put("title", title);
        if (body != null) {
          row.put("body", body);
        }
      }
    }
    return write(out);
  }

  public String parseTiers(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray() || node.isEmpty()) {
      throw invalid("Tiers must be a non-empty array");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (!item.isObject()) {
        throw invalid("Each tier must be an object");
      }
      String name = requiredText(item, "name", 120);
      String body = requiredText(item, "body", 500);
      var row = out.addObject().put("name", name).put("body", body);
      String tier = optionalText(item, "tier", 20);
      if (tier != null) {
        row.put("tier", tier);
      }
      String img = optionalText(item, "img", 300);
      if (img != null) {
        row.put("img", img);
      }
      String alt = optionalText(item, "alt", 300);
      if (alt != null) {
        row.put("alt", alt);
      }
    }
    return write(out);
  }

  public String parseKitItems(JsonNode node) {
    return parseItemUseList(node, "Kit items");
  }

  public String parseTools(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray() || node.isEmpty()) {
      throw invalid("Tools must be a non-empty array");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (item.isTextual()) {
        String text = sanitizePlain(item.asText());
        if (text == null) {
          throw invalid("Tools entries must be non-empty");
        }
        out.add(text);
        continue;
      }
      if (!item.isObject()) {
        throw invalid("Each tool must be a string or object");
      }
      String name = optionalText(item, "name", 120);
      if (name == null) {
        name = requiredText(item, "item", 120);
      }
      String use = optionalText(item, "use", 500);
      if (use == null) {
        out.add(name);
      } else {
        out.addObject().put("name", name).put("use", use);
      }
    }
    return write(out);
  }

  public String parseFaq(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray()) {
      throw invalid("FAQ must be an array");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (!item.isObject()) {
        throw invalid("Each FAQ entry must be an object");
      }
      String question = requiredText(item, "question", 300);
      String answer = requiredText(item, "answer", 2000);
      out.addObject().put("question", question).put("answer", answer);
    }
    return write(out);
  }

  public String parseDiagramLabels(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray() || node.isEmpty()) {
      throw invalid("Diagram labels must be a non-empty array");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (!item.isObject()) {
        throw invalid("Each diagram label must be an object");
      }
      String id = requiredText(item, "id", 40);
      String label = requiredText(item, "label", 120);
      var row = out.addObject().put("id", id).put("label", label);
      if (item.has("x") && !item.get("x").isNull()) {
        row.put("x", numberInRange(item.get("x"), "x", 0, 100));
      }
      if (item.has("y") && !item.get("y").isNull()) {
        row.put("y", numberInRange(item.get("y"), "y", 0, 100));
      }
    }
    return write(out);
  }

  public String parseBenchTour(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray()) {
      throw invalid("Bench tour must be an array");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (!item.isObject()) {
        throw invalid("Each bench tour stop must be an object");
      }
      String name = optionalText(item, "name", 120);
      String title = optionalText(item, "title", 120);
      if ((name == null || name.isBlank()) && (title == null || title.isBlank())) {
        throw invalid("Bench tour stops need a name or title");
      }
      var row = out.addObject();
      if (name != null) {
        row.put("name", name);
      }
      if (title != null) {
        row.put("title", title);
      }
      String kicker = optionalText(item, "kicker", 40);
      if (kicker != null) {
        row.put("kicker", kicker);
      }
      String body = optionalText(item, "body", 800);
      if (body != null) {
        row.put("body", body);
      }
    }
    return write(out);
  }

  public String parseGallery(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray()) {
      throw invalid("Gallery must be an array");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (item.isNumber()) {
        out.add(item.asLong());
        continue;
      }
      if (!item.isObject()) {
        throw invalid("Each gallery entry must be a media id or object");
      }
      if (!item.has("mediaId") || !item.get("mediaId").canConvertToLong()) {
        throw invalid("Gallery entries need mediaId");
      }
      var row = out.addObject().put("mediaId", item.get("mediaId").asLong());
      String caption = optionalText(item, "caption", 200);
      if (caption != null) {
        row.put("caption", caption);
      }
    }
    return write(out);
  }

  public String parseIncludedItems(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray()) {
      throw invalid("Included items must be an array");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (!item.isObject()) {
        throw invalid("Each included item must be an object");
      }
      String title = requiredText(item, "title", 200);
      String text = optionalText(item, "text", 800);
      var row = out.addObject().put("title", title);
      if (text != null) {
        row.put("text", text);
      }
      String icon = optionalText(item, "icon", 40);
      if (icon != null) {
        row.put("icon", icon);
      }
    }
    return write(out);
  }

  public String parseExperiments(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray()) {
      throw invalid("Experiments must be an array");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (!item.isObject()) {
        throw invalid("Each experiment must be an object");
      }
      String title = requiredText(item, "title", 200);
      String text = optionalText(item, "text", 1200);
      var row = out.addObject().put("title", title);
      if (text != null) {
        row.put("text", text);
      }
      if (item.has("tags") && item.get("tags").isArray()) {
        ArrayNode tags = json.createArrayNode();
        for (JsonNode tag : item.get("tags")) {
          if (!tag.isTextual() || tag.asText().isBlank()) {
            throw invalid("Experiment tags must be non-empty strings");
          }
          String t = tag.asText().trim();
          if (t.length() > 40) {
            throw invalid("An experiment tag is too long");
          }
          tags.add(t);
        }
        row.set("tags", tags);
      }
    }
    return write(out);
  }

  public String parseProductSpecs(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray()) {
      throw invalid("Specs must be an array");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (!item.isObject()) {
        throw invalid("Each spec must be an object");
      }
      out.addObject()
          .put("label", requiredText(item, "label", 120))
          .put("value", requiredText(item, "value", 300));
    }
    return write(out);
  }

  public String parseProductDownloads(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray()) {
      throw invalid("Downloads must be an array");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (!item.isObject()) {
        throw invalid("Each download must be an object");
      }
      if (!item.has("mediaId") || !item.get("mediaId").canConvertToLong()) {
        throw invalid("Downloads need mediaId");
      }
      out.addObject()
          .put("title", requiredText(item, "title", 200))
          .put("mediaId", item.get("mediaId").asLong());
    }
    return write(out);
  }

  public String parseRelatedLabIds(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray()) {
      throw invalid("Related labs must be an array of course ids");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (!item.canConvertToLong()) {
        throw invalid("Related labs must be course ids");
      }
      out.add(item.asLong());
    }
    return write(out);
  }

  public void putOnMap(Map<String, Object> row, Course course, CourseRepository courses) {
    row.put("seriesNumber", course.getSeriesNumber());
    row.put("track", course.getTrack());
    row.put("tagline", course.getTagline());
    row.put("shortLine", course.getShortLine());
    row.put("accentColor", course.getAccentColor());
    row.put("seriesStatus", course.getSeriesStatus());
    row.put("durationWeeks", course.getDurationWeeks());
    row.put("audience", course.getAudience());
    row.put("keyFacts", parseForResponse(course.getKeyFacts()));
    row.put("workflowSteps", parseForResponse(course.getWorkflowSteps()));
    row.put("outcomes", parseForResponse(course.getOutcomes()));
    row.put("journeyType", course.getJourneyType());
    row.put("journey", parseForResponse(course.getJourney()));
    row.put("tiers", parseForResponse(course.getTiers()));
    row.put("kitItems", parseForResponse(course.getKitItems()));
    row.put("tools", parseForResponse(course.getTools()));
    row.put("benchType", course.getBenchType());
    row.put("benchModelMediaId", course.getBenchModelMediaId());
    row.put("benchTour", parseForResponse(course.getBenchTour()));
    row.put("benchTourUrl", course.getBenchTourUrl());
    row.put("diagramMediaId", course.getDiagramMediaId());
    row.put("diagramLabels", parseForResponse(course.getDiagramLabels()));
    row.put("faq", parseForResponse(course.getFaq()));
    row.put("nextCourseId", course.getNextCourseId());
    row.put("heroMediaId", course.getHeroMediaId());
    row.put("heroVideoMediaId", course.getHeroVideoMediaId());
    row.put("gallery", parseForResponse(course.getGallery()));
    row.put("includedItems", parseForResponse(course.getIncludedItems()));
    row.put("experiments", parseForResponse(course.getExperiments()));
    row.put("productSpecs", parseForResponse(course.getProductSpecs()));
    row.put("productDownloads", parseForResponse(course.getProductDownloads()));
    row.put("relatedLabIds", parseForResponse(course.getRelatedLabIds()));
    row.put("overviewText", course.getOverviewText());
    row.put("overviewMediaId", course.getOverviewMediaId());
    if (course.getNextCourseId() != null) {
      courses
          .findById(course.getNextCourseId())
          .filter(next -> next.getDeletedAt() == null)
          .map(Course::getSlug)
          .ifPresent(slug -> row.put("nextCourseSlug", slug));
    }
  }

  public String requireSeriesStatus(String value) {
    if (value == null || value.isBlank()) {
      throw invalid("Series status is required");
    }
    String upper = value.trim().toUpperCase(Locale.ROOT);
    if (!SERIES_STATUS.contains(upper)) {
      throw invalid("Series status is not valid");
    }
    return upper;
  }

  public String optionalAudience(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String upper = value.trim().toUpperCase(Locale.ROOT);
    if (!AUDIENCE.contains(upper)) {
      throw invalid("Audience is not valid");
    }
    return upper;
  }

  public String optionalJourneyType(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String upper = value.trim().toUpperCase(Locale.ROOT);
    if (!JOURNEY_TYPE.contains(upper)) {
      throw invalid("Journey type is not valid");
    }
    return upper;
  }

  public String optionalBenchType(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String upper = value.trim().toUpperCase(Locale.ROOT);
    if (!BENCH_TYPE.contains(upper)) {
      throw invalid("Bench type is not valid");
    }
    return upper;
  }

  public String optionalTrack(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String upper = value.trim().toUpperCase(Locale.ROOT);
    if (!TRACK.contains(upper)) {
      throw invalid("Track is not valid");
    }
    return upper;
  }

  private String parseItemUseList(JsonNode node, String label) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isArray() || node.isEmpty()) {
      throw invalid(label + " must be a non-empty array");
    }
    ArrayNode out = json.createArrayNode();
    for (JsonNode item : node) {
      if (item.isTextual()) {
        String text = sanitizePlain(item.asText());
        if (text == null) {
          throw invalid(label + " entries must be non-empty");
        }
        if (text.length() > 200) {
          throw invalid(label + " entry is too long");
        }
        out.add(text);
        continue;
      }
      if (!item.isObject()) {
        throw invalid("Each " + label.toLowerCase(Locale.ROOT) + " entry must be a string or object");
      }
      String name = optionalText(item, "item", 200);
      if (name == null) {
        name = requiredText(item, "name", 200);
      }
      String use = optionalText(item, "use", 500);
      if (use == null) {
        out.add(name);
      } else {
        out.addObject().put("item", name).put("use", use);
      }
    }
    return write(out);
  }

  private Object parseForResponse(String stored) {
    if (stored == null || stored.isBlank()) {
      return null;
    }
    try {
      return json.readValue(stored, Object.class);
    } catch (Exception exception) {
      return stored;
    }
  }

  private String requiredText(JsonNode node, String field, int maxLen) {
    String value = optionalText(node, field, maxLen);
    if (value == null) {
      throw invalid("Missing " + field);
    }
    return value;
  }

  private String optionalText(JsonNode node, String field, int maxLen) {
    if (!node.has(field) || node.get(field).isNull()) {
      return null;
    }
    if (!node.get(field).isTextual()) {
      throw invalid(field + " must be text");
    }
    String value = sanitizePlain(node.get(field).asText());
    if (value != null && value.length() > maxLen) {
      throw invalid(field + " is too long");
    }
    return value;
  }

  private double numberInRange(JsonNode node, String field, double min, double max) {
    if (!node.isNumber()) {
      throw invalid(field + " must be a number");
    }
    double value = node.asDouble();
    if (value < min || value > max) {
      throw invalid(field + " is out of range");
    }
    return value;
  }

  private String write(JsonNode node) {
    try {
      return json.writeValueAsString(node);
    } catch (Exception exception) {
      throw invalid("JSON could not be saved");
    }
  }

  private static ApiException invalid(String message) {
    return new ApiException(400, message, "VALIDATION");
  }
}