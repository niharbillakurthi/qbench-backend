package com.qbitforce.learning.content.tiptap;

import java.util.List;
import java.util.Map;

public final class PlainTextExtractor {
  private PlainTextExtractor() {}

  @SuppressWarnings("unchecked")
  public static String fromBlocks(List<Map<String, Object>> blocks) {
    if (blocks == null) {
      return "";
    }
    StringBuilder out = new StringBuilder();
    for (Map<String, Object> block : blocks) {
      if (Boolean.TRUE.equals(block.get("hidden"))) {
        continue;
      }
      Object title = block.get("title");
      if (title != null && !String.valueOf(title).isBlank()) {
        out.append(title).append('\n');
      }
      Object doc = block.get("doc");
      if (doc instanceof Map<?, ?> map) {
        appendNode((Map<String, Object>) map, out);
        out.append('\n');
      }
      for (String field : List.of("text", "question", "explanation", "what", "note", "description")) {
        Object value = block.get(field);
        if (value != null && !String.valueOf(value).isBlank()) {
          out.append(value).append('\n');
        }
      }
    }
    return out.toString().trim();
  }

  @SuppressWarnings("unchecked")
  private static void appendNode(Map<String, Object> node, StringBuilder out) {
    if (node == null) {
      return;
    }
    if ("text".equals(node.get("type"))) {
      out.append(node.getOrDefault("text", ""));
      return;
    }
    if ("hardBreak".equals(node.get("type")) || "horizontalRule".equals(node.get("type"))) {
      out.append('\n');
      return;
    }
    if ("equation".equals(node.get("type"))) {
      Object attrs = node.get("attrs");
      if (attrs instanceof Map<?, ?> map) {
        Object latex = map.get("latex");
        out.append(latex == null ? "" : String.valueOf(latex));
      }
      return;
    }
    Object content = node.get("content");
    if (content instanceof List<?> list) {
      for (Object child : list) {
        if (child instanceof Map<?, ?> map) {
          appendNode((Map<String, Object>) map, out);
        }
      }
      if (SetOfBlock.contains(String.valueOf(node.get("type")))) {
        out.append('\n');
      }
    }
  }

  private static final java.util.Set<String> SetOfBlock =
      java.util.Set.of(
          "paragraph",
          "heading",
          "blockquote",
          "codeBlock",
          "listItem",
          "tableCell",
          "tableHeader");
}
