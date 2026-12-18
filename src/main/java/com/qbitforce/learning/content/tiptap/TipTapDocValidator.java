package com.qbitforce.learning.content.tiptap;

import com.qbitforce.learning.config.ApiException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class TipTapDocValidator {

  public static final int MAX_CHARS = 100_000;
  public static final int MAX_DEPTH = 10;

  private static final Set<String> NODES =
      Set.of(
          "doc",
          "paragraph",
          "heading",
          "bulletList",
          "orderedList",
          "listItem",
          "blockquote",
          "codeBlock",
          "horizontalRule",
          "hardBreak",
          "table",
          "tableRow",
          "tableHeader",
          "tableCell",
          "equation",
          "text");
  private static final Set<String> MARKS =
      Set.of(
          "bold",
          "italic",
          "underline",
          "strike",
          "code",
          "subscript",
          "superscript",
          "highlight",
          "link",
          "keyword");
  private static final Set<String> CODE_LANGS =
      Set.of(
          "text",
          "plain",
          "javascript",
          "typescript",
          "python",
          "java",
          "json",
          "bash",
          "shell",
          "sql",
          "xml",
          "html",
          "css",
          "c",
          "cpp",
          "go",
          "rust",
          "yaml",
          "markdown");
  private static final Set<String> LINK_KINDS =
      Set.of("external", "course", "module", "page", "keyword");
  private static final Pattern BANNED_LATEX =
      Pattern.compile("\\\\(href|url|includegraphics|input|include|write|openin|openout)\\b");
  private static final Pattern UUID =
      Pattern.compile(
          "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

  @SuppressWarnings("unchecked")
  public Map<String, Object> validate(Object raw, String label) {
    if (!(raw instanceof Map<?, ?> map)) {
      throw invalid(label + " needs a TipTap doc");
    }
    Map<String, Object> doc = (Map<String, Object>) map;
    if (!"doc".equals(String.valueOf(doc.get("type")))) {
      throw invalid(label + " doc type must be doc");
    }
    Counter counter = new Counter();
    Map<String, Object> cleaned = walk(doc, 0, label, counter);
    if (counter.chars > MAX_CHARS) {
      throw invalid(label + " text is too long");
    }
    return cleaned;
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> walk(Map<String, Object> node, int depth, String label, Counter counter) {
    if (depth > MAX_DEPTH) {
      throw invalid(label + " nesting is too deep");
    }
    String type = String.valueOf(node.get("type"));
    if (!NODES.contains(type)) {
      throw invalid(label + " has unknown node: " + type);
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("type", type);
    if (node.containsKey("attrs")) {
      out.put("attrs", attrs(type, node.get("attrs"), label));
    }
    if ("text".equals(type)) {
      String text = node.get("text") == null ? "" : String.valueOf(node.get("text"));
      counter.chars += text.length();
      out.put("text", text);
      if (node.get("marks") instanceof List<?> marks) {
        List<Map<String, Object>> cleaned = new ArrayList<>();
        for (Object mark : marks) {
          if (!(mark instanceof Map<?, ?>)) {
            throw invalid(label + " mark must be an object");
          }
          cleaned.add(markOf((Map<String, Object>) mark, label));
        }
        out.put("marks", cleaned);
      }
      return out;
    }
    if (node.get("content") instanceof List<?> children) {
      List<Map<String, Object>> content = new ArrayList<>();
      for (Object child : children) {
        if (!(child instanceof Map<?, ?>)) {
          throw invalid(label + " child must be an object");
        }
        content.add(walk((Map<String, Object>) child, depth + 1, label, counter));
      }
      out.put("content", content);
    }
    return out;
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> attrs(String type, Object raw, String label) {
    if (!(raw instanceof Map<?, ?> map)) {
      throw invalid(label + " attrs must be an object");
    }
    Map<String, Object> attrs = (Map<String, Object>) map;
    return switch (type) {
      case "heading" -> {
        Object level = attrs.get("level");
        int value = level instanceof Number n ? n.intValue() : 2;
        if (value < 2 || value > 4) {
          throw invalid(label + " heading level must be 2-4");
        }
        rejectUnknown(attrs, Set.of("level"), label);
        yield Map.of("level", value);
      }
      case "codeBlock" -> {
        String language = String.valueOf(attrs.getOrDefault("language", "text")).toLowerCase(Locale.ROOT);
        if (!CODE_LANGS.contains(language)) {
          language = "text";
        }
        rejectUnknown(attrs, Set.of("language"), label);
        yield Map.of("language", language);
      }
      case "equation" -> {
        String latex = String.valueOf(attrs.getOrDefault("latex", ""));
        if (latex.length() > 4000) {
          throw invalid(label + " equation is too long");
        }
        if (BANNED_LATEX.matcher(latex).find()) {
          throw invalid(label + " equation uses a disallowed command");
        }
        boolean inline = Boolean.TRUE.equals(attrs.get("inline"));
        rejectUnknown(attrs, Set.of("latex", "inline"), label);
        yield Map.of("latex", latex, "inline", inline);
      }
      case "orderedList" -> {
        Object start = attrs.get("start");
        int value = start instanceof Number n ? Math.max(1, n.intValue()) : 1;
        rejectUnknown(attrs, Set.of("start"), label);
        yield Map.of("start", value);
      }
      default -> {
        if (!attrs.isEmpty()) {
          throw invalid(label + " node " + type + " has unknown attrs");
        }
        yield Map.of();
      }
    };
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> markOf(Map<String, Object> mark, String label) {
    String type = String.valueOf(mark.get("type"));
    if (!MARKS.contains(type)) {
      throw invalid(label + " has unknown mark: " + type);
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("type", type);
    if ("link".equals(type)) {
      out.put("attrs", linkAttrs(mark.get("attrs"), label));
    } else if ("keyword".equals(type)) {
      out.put("attrs", keywordAttrs(mark.get("attrs"), label));
    } else if ("highlight".equals(type)) {
      Object raw = mark.get("attrs");
      if (raw instanceof Map<?, ?> map && !map.isEmpty()) {
        rejectUnknown((Map<String, Object>) map, Set.of("color"), label);
        Object color = map.get("color");
        if (color != null) {
          out.put("attrs", Map.of("color", String.valueOf(color)));
        }
      }
    } else if (mark.get("attrs") instanceof Map<?, ?> attrs && !attrs.isEmpty()) {
      throw invalid(label + " mark " + type + " has unknown attrs");
    }
    return out;
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> linkAttrs(Object raw, String label) {
    if (!(raw instanceof Map<?, ?> map)) {
      throw invalid(label + " link needs attrs");
    }
    Map<String, Object> attrs = (Map<String, Object>) map;
    String kind = String.valueOf(attrs.getOrDefault("kind", "external")).toLowerCase(Locale.ROOT);
    if (!LINK_KINDS.contains(kind)) {
      throw invalid(label + " link kind is invalid");
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("kind", kind);
    if ("external".equals(kind)) {
      String href = String.valueOf(attrs.getOrDefault("href", "")).trim();
      validateExternalHref(href, label);
      out.put("href", href);
      rejectUnknown(attrs, Set.of("kind", "href", "target", "rel", "class"), label);
    } else {
      Object target = attrs.get("targetId");
      if (target == null || String.valueOf(target).isBlank()) {
        throw invalid(label + " internal link needs targetId");
      }
      long id;
      try {
        id = target instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(target));
      } catch (NumberFormatException exception) {
        throw invalid(label + " internal link targetId is invalid");
      }
      if (id <= 0) {
        throw invalid(label + " internal link targetId is invalid");
      }
      out.put("targetId", id);
      rejectUnknown(attrs, Set.of("kind", "targetId", "href", "target", "rel", "class"), label);
    }
    return out;
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> keywordAttrs(Object raw, String label) {
    if (!(raw instanceof Map<?, ?> map)) {
      throw invalid(label + " keyword needs attrs");
    }
    Map<String, Object> attrs = (Map<String, Object>) map;
    Object target = attrs.get("keywordId");
    if (target == null) {
      target = attrs.get("targetId");
    }
    if (target == null) {
      throw invalid(label + " keyword needs keywordId");
    }
    long id;
    try {
      id = target instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(target));
    } catch (NumberFormatException exception) {
      throw invalid(label + " keyword id is invalid");
    }
    rejectUnknown(attrs, Set.of("keywordId", "targetId"), label);
    return Map.of("keywordId", id);
  }

  public void validateExternalHref(String href, String label) {
    if (href == null || href.isBlank()) {
      throw invalid(label + " external link needs href");
    }
    String lower = href.toLowerCase(Locale.ROOT);
    if (lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("vbscript:")) {
      throw invalid(label + " link scheme is not allowed");
    }
    URI uri;
    try {
      uri = URI.create(href);
    } catch (IllegalArgumentException exception) {
      throw invalid(label + " link href is invalid");
    }
    String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
    if (!Set.of("https", "http", "mailto").contains(scheme)) {
      throw invalid(label + " link must be https, http, or mailto");
    }
  }

  public static boolean latexSafe(String latex) {
    return latex != null && !BANNED_LATEX.matcher(latex).find();
  }

  private static void rejectUnknown(Map<String, Object> attrs, Set<String> allowed, String label) {
    for (String key : attrs.keySet()) {
      if (!allowed.contains(key)) {
        throw invalid(label + " has unknown attr: " + key);
      }
    }
  }

  private static ApiException invalid(String message) {
    return new ApiException(400, message, "INVALID_BLOCK");
  }

  private static final class Counter {
    int chars;
  }
}
