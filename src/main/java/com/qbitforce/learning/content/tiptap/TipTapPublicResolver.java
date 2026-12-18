package com.qbitforce.learning.content.tiptap;

import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.keywords.Keyword;
import com.qbitforce.learning.keywords.KeywordService;
import com.qbitforce.learning.pages.PageRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class TipTapPublicResolver {

  private final CourseRepository courses;
  private final CourseNodeRepository nodes;
  private final PageRepository pages;
  private final KeywordService keywords;

  public TipTapPublicResolver(
      CourseRepository courses,
      CourseNodeRepository nodes,
      PageRepository pages,
      KeywordService keywords) {
    this.courses = courses;
    this.nodes = nodes;
    this.pages = pages;
    this.keywords = keywords;
  }

  @SuppressWarnings("unchecked")
  public Map<String, Object> resolveDoc(
      Map<String, Object> doc, CourseNode module, boolean publicView) {
    if (doc == null) {
      return Map.of("type", "doc", "content", List.of());
    }
    Map<String, Object> copy = deepCopy(doc);
    walkLinks(copy, publicView);
    if (publicView && module != null && module.isAutoLinkKeywords()) {
      Set<Long> never =
          module.getKeywordNeverLink() == null
              ? Set.of()
              : Set.copyOf(module.getKeywordNeverLink());
      autoLink(copy, never);
    }
    return copy;
  }

  @SuppressWarnings("unchecked")
  private void walkLinks(Map<String, Object> node, boolean publicView) {
    if ("text".equals(node.get("type")) && node.get("marks") instanceof List<?> marks) {
      List<Map<String, Object>> next = new ArrayList<>();
      for (Object markObj : marks) {
        if (!(markObj instanceof Map<?, ?>)) {
          continue;
        }
        Map<String, Object> mark = (Map<String, Object>) markObj;
        if ("link".equals(mark.get("type"))) {
          Map<String, Object> resolved = resolveLinkMark(mark, publicView);
          if (resolved != null) {
            next.add(resolved);
          }
        } else if ("keyword".equals(mark.get("type"))) {
          next.add(enrichKeyword(mark));
        } else {
          next.add(mark);
        }
      }
      node.put("marks", next);
    }
    if (node.get("content") instanceof List<?> children) {
      for (Object child : children) {
        if (child instanceof Map<?, ?> map) {
          walkLinks((Map<String, Object>) map, publicView);
        }
      }
    }
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> resolveLinkMark(Map<String, Object> mark, boolean publicView) {
    Map<String, Object> attrs =
        mark.get("attrs") instanceof Map<?, ?> map
            ? new LinkedHashMap<>((Map<String, Object>) map)
            : new LinkedHashMap<>();
    String kind = String.valueOf(attrs.getOrDefault("kind", "external"));
    Map<String, Object> out = new LinkedHashMap<>(mark);
    if ("external".equals(kind)) {
      attrs.put("href", attrs.get("href"));
      attrs.put("external", true);
      out.put("attrs", attrs);
      return out;
    }
    Long targetId = toLong(attrs.get("targetId"));
    Resolved target = resolveInternal(kind, targetId);
    if (target == null || (publicView && !target.published)) {
      if (publicView) {
        return null; // drop mark -> plain text
      }
      attrs.put("broken", true);
      out.put("attrs", attrs);
      return out;
    }
    attrs.put("href", target.href);
    attrs.put("title", target.title);
    attrs.put("broken", false);
    out.put("attrs", attrs);
    return out;
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> enrichKeyword(Map<String, Object> mark) {
    Map<String, Object> attrs =
        mark.get("attrs") instanceof Map<?, ?> map
            ? new LinkedHashMap<>((Map<String, Object>) map)
            : new LinkedHashMap<>();
    Long id = toLong(attrs.getOrDefault("keywordId", attrs.get("targetId")));
    keywords.published().stream()
        .filter(k -> k.getId().equals(id))
        .findFirst()
        .ifPresent(
            k -> {
              attrs.put("term", k.getTerm());
              attrs.put("shortDefinition", k.getShortDefinition());
              attrs.put("landingPageEnabled", k.isLandingPageEnabled());
              attrs.put("slug", k.getSlug());
            });
    Map<String, Object> out = new LinkedHashMap<>(mark);
    out.put("attrs", attrs);
    return out;
  }

  private Resolved resolveInternal(String kind, Long id) {
    if (id == null) {
      return null;
    }
    return switch (kind) {
      case "course" ->
          courses
              .findById(id)
              .filter(c -> c.getDeletedAt() == null)
              .map(
                  c ->
                      new Resolved(
                          "/courses/" + c.getSlug(),
                          c.getTitle(),
                          "PUBLISHED".equalsIgnoreCase(c.getStatus())))
              .orElse(null);
      case "module" ->
          nodes
              .findById(id)
              .filter(n -> n.getDeletedAt() == null)
              .map(
                  n ->
                      new Resolved(
                          "/courses/"
                              + n.getCourse().getSlug()
                              + "/modules/"
                              + pathOf(n),
                          n.getTitle(),
                          "PUBLISHED".equalsIgnoreCase(n.getStatus())
                              && "PUBLISHED".equalsIgnoreCase(n.getCourse().getStatus())))
              .orElse(null);
      case "page" ->
          pages
              .findById(id)
              .filter(p -> p.getDeletedAt() == null)
              .map(
                  p ->
                      new Resolved(
                          "/pages/" + p.getSlug(),
                          p.getTitle(),
                          "PUBLISHED".equals(p.getStatus())))
              .orElse(null);
      case "keyword" ->
          keywords.published().stream()
              .filter(k -> k.getId().equals(id))
              .findFirst()
              .map(k -> new Resolved("/keywords/" + k.getSlug(), k.getTerm(), true))
              .orElse(null);
      default -> null;
    };
  }

  private String pathOf(CourseNode node) {
    List<String> parts = new ArrayList<>();
    CourseNode current = node;
    while (current != null) {
      parts.add(0, current.getSlug());
      current = current.getParent();
    }
    return String.join("/", parts);
  }

  @SuppressWarnings("unchecked")
  private void autoLink(Map<String, Object> doc, Set<Long> never) {
    List<Keyword> published =
        keywords.published().stream()
            .filter(k -> !never.contains(k.getId()))
            .sorted(
                Comparator.comparingInt(
                        (Keyword k) ->
                            -Math.max(
                                k.getTerm().length(),
                                k.getAliases() == null
                                    ? 0
                                    : k.getAliases().stream()
                                        .mapToInt(String::length)
                                        .max()
                                        .orElse(0)))
                    .thenComparing(Keyword::getTerm))
            .toList();
    if (published.isEmpty()) {
      return;
    }
    Set<Long> used = new java.util.HashSet<>();
    walkAuto(doc, published, used, true);
  }

  @SuppressWarnings("unchecked")
  private void walkAuto(
      Map<String, Object> node, List<Keyword> published, Set<Long> used, boolean allow) {
    String type = String.valueOf(node.get("type"));
    boolean childAllow =
        allow
            && !"heading".equals(type)
            && !"codeBlock".equals(type)
            && !"equation".equals(type)
            && !"code".equals(type);
    if ("text".equals(type) && childAllow) {
      List<?> marks = node.get("marks") instanceof List<?> list ? list : List.of();
      boolean hasLinkOrKeyword =
          marks.stream()
              .anyMatch(
                  m ->
                      m instanceof Map<?, ?> map
                          && ("link".equals(map.get("type")) || "keyword".equals(map.get("type"))));
      if (!hasLinkOrKeyword) {
        applyFirstKeyword(node, published, used);
      }
    }
    if (node.get("content") instanceof List<?> children) {
      for (Object child : children) {
        if (child instanceof Map<?, ?> map) {
          walkAuto((Map<String, Object>) map, published, used, childAllow);
        }
      }
    }
  }

  @SuppressWarnings("unchecked")
  private void applyFirstKeyword(Map<String, Object> textNode, List<Keyword> published, Set<Long> used) {
    String text = String.valueOf(textNode.getOrDefault("text", ""));
    if (text.isBlank()) {
      return;
    }
    for (Keyword keyword : published) {
      if (used.contains(keyword.getId())) {
        continue;
      }
      List<String> terms = new ArrayList<>();
      terms.add(keyword.getTerm());
      if (keyword.getAliases() != null) {
        terms.addAll(keyword.getAliases());
      }
      terms.sort(Comparator.comparingInt(String::length).reversed());
      for (String term : terms) {
        if (term == null || term.isBlank()) {
          continue;
        }
        Pattern pattern =
            Pattern.compile("(?i)(?<!\\w)" + Pattern.quote(term) + "(?!\\w)");
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) {
          continue;
        }
        int start = matcher.start();
        int end = matcher.end();
        // Split into three text nodes via content rewrite is hard in-place; mark whole node only if
        // exact whole-string match, else leave for renderer. shortcut: mark when match equals text
        // or wrap by replacing this node text with first occurrence only when start==0 for simplicity.
        // Better: store autoLinkedKeywordId attr for renderer — but marks are required.
        // Split marks approach: replace this single text node fields with first segment only;
        // parent content rewrite happens above. Here we only auto-mark if the match is the full text
        // OR we set a custom attr. Spec wants first occurrence linked — so parent rewrite needed.
        textNode.put("_autoKeyword", Map.of("id", keyword.getId(), "start", start, "end", end));
        used.add(keyword.getId());
        return;
      }
    }
  }

  /** Expands `_autoKeyword` placeholders into split text nodes with keyword marks. */
  @SuppressWarnings("unchecked")
  public Map<String, Object> materializeAutoLinks(Map<String, Object> doc) {
    Map<String, Object> copy = deepCopy(doc);
    rewriteContent(copy);
    return copy;
  }

  @SuppressWarnings("unchecked")
  private void rewriteContent(Map<String, Object> node) {
    if (!(node.get("content") instanceof List<?> children)) {
      return;
    }
    List<Map<String, Object>> next = new ArrayList<>();
    for (Object child : children) {
      if (!(child instanceof Map<?, ?>)) {
        continue;
      }
      Map<String, Object> map = (Map<String, Object>) child;
      if ("text".equals(map.get("type")) && map.get("_autoKeyword") instanceof Map<?, ?> auto) {
        String text = String.valueOf(map.getOrDefault("text", ""));
        int start = ((Number) auto.get("start")).intValue();
        int end = ((Number) auto.get("end")).intValue();
        long id = ((Number) auto.get("id")).longValue();
        if (start > 0) {
          next.add(Map.of("type", "text", "text", text.substring(0, start)));
        }
        Map<String, Object> mid = new LinkedHashMap<>();
        mid.put("type", "text");
        mid.put("text", text.substring(start, end));
        mid.put("marks", List.of(Map.of("type", "keyword", "attrs", Map.of("keywordId", id))));
        next.add(mid);
        if (end < text.length()) {
          next.add(Map.of("type", "text", "text", text.substring(end)));
        }
      } else {
        rewriteContent(map);
        next.add(map);
      }
    }
    node.put("content", next);
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> deepCopy(Map<String, Object> node) {
    Map<String, Object> copy = new LinkedHashMap<>();
    for (Map.Entry<String, Object> entry : node.entrySet()) {
      Object value = entry.getValue();
      if (value instanceof Map<?, ?> map) {
        copy.put(entry.getKey(), deepCopy((Map<String, Object>) map));
      } else if (value instanceof List<?> list) {
        List<Object> items = new ArrayList<>();
        for (Object item : list) {
          if (item instanceof Map<?, ?> map) {
            items.add(deepCopy((Map<String, Object>) map));
          } else {
            items.add(item);
          }
        }
        copy.put(entry.getKey(), items);
      } else {
        copy.put(entry.getKey(), value);
      }
    }
    return copy;
  }

  private static Long toLong(Object value) {
    if (value instanceof Number number) {
      return number.longValue();
    }
    if (value == null) {
      return null;
    }
    try {
      return Long.parseLong(String.valueOf(value));
    } catch (NumberFormatException exception) {
      return null;
    }
  }

  private record Resolved(String href, String title, boolean published) {}
}
