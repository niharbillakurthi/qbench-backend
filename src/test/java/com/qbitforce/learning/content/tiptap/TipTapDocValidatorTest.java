package com.qbitforce.learning.content.tiptap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.qbitforce.learning.config.ApiException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TipTapDocValidatorTest {

  private final TipTapDocValidator validator = new TipTapDocValidator();

  @Test
  void rejectsUnknownNodeAndJavascriptLink() {
    assertThrows(
        ApiException.class,
        () ->
            validator.validate(
                Map.of("type", "doc", "content", List.of(Map.of("type", "script"))), "Block 1"));

    Map<String, Object> doc =
        Map.of(
            "type",
            "doc",
            "content",
            List.of(
                Map.of(
                    "type",
                    "paragraph",
                    "content",
                    List.of(
                        Map.of(
                            "type",
                            "text",
                            "text",
                            "x",
                            "marks",
                            List.of(
                                Map.of(
                                    "type",
                                    "link",
                                    "attrs",
                                    Map.of("kind", "external", "href", "javascript:alert(1)"))))))));
    assertThrows(ApiException.class, () -> validator.validate(doc, "Block 1"));
  }

  @Test
  void rejectsBannedLatexAndDeepNesting() {
    assertTrue(!TipTapDocValidator.latexSafe("\\href{http://x}{y}"));
    Map<String, Object> deep = Map.of("type", "paragraph");
    Map<String, Object> cursor = deep;
    for (int i = 0; i < 12; i++) {
      Map<String, Object> next = new java.util.LinkedHashMap<>();
      next.put("type", "blockquote");
      next.put("content", List.of(cursor));
      cursor = next;
    }
    Map<String, Object> doc = Map.of("type", "doc", "content", List.of(cursor));
    assertThrows(ApiException.class, () -> validator.validate(doc, "Block 1"));
  }

  @Test
  void acceptsHeadingAndExternalHttps() {
    Map<String, Object> doc =
        Map.of(
            "type",
            "doc",
            "content",
            List.of(
                Map.of(
                    "type",
                    "heading",
                    "attrs",
                    Map.of("level", 2),
                    "content",
                    List.of(
                        Map.of(
                            "type",
                            "text",
                            "text",
                            "Hello",
                            "marks",
                            List.of(
                                Map.of(
                                    "type",
                                    "link",
                                    "attrs",
                                    Map.of(
                                        "kind", "external", "href", "https://example.com"))))))));
    Map<String, Object> cleaned = validator.validate(doc, "Block 1");
    assertEquals("doc", cleaned.get("type"));
  }
}
