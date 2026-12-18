package com.qbitforce.learning.keywords;

import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.search.SearchIndexService;
import com.qbitforce.learning.security.AuthUser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class KeywordService {

  private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");

  private final KeywordRepository keywords;
  private final AuditService audit;
  private final SearchIndexService search;

  public KeywordService(KeywordRepository keywords, AuditService audit, SearchIndexService search) {
    this.keywords = keywords;
    this.audit = audit;
    this.search = search;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> list(String q) {
    return keywords.search(blankToNull(q)).stream().map(this::card).toList();
  }

  @Transactional(readOnly = true)
  public Map<String, Object> get(Long id) {
    return card(require(id));
  }

  @Transactional
  public Map<String, Object> create(AuthUser actor, Map<String, Object> body, String ip) {
    Keyword keyword = new Keyword();
    apply(keyword, body, true);
    keyword.setCreatedBy(actor.id());
    keyword.setUpdatedBy(actor.id());
    keyword.setCreatedAt(Time.now());
    keyword.setUpdatedAt(Time.now());
    keywords.save(keyword);
    indexIfPublished(keyword);
    audit.record(actor.id(), actor.email(), "CREATE", "keyword", String.valueOf(keyword.getId()), null, card(keyword), ip);
    return card(keyword);
  }

  @Transactional
  public Map<String, Object> update(AuthUser actor, Long id, Map<String, Object> body, String ip) {
    Keyword keyword = require(id);
    Map<String, Object> before = card(keyword);
    apply(keyword, body, false);
    keyword.setUpdatedBy(actor.id());
    keyword.setUpdatedAt(Time.now());
    keywords.save(keyword);
    if ("PUBLISHED".equals(keyword.getStatus())) {
      indexIfPublished(keyword);
    } else {
      search.remove("KEYWORD", keyword.getId());
    }
    audit.record(actor.id(), actor.email(), "UPDATE", "keyword", String.valueOf(id), before, card(keyword), ip);
    return card(keyword);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> dryRunImport(List<Map<String, String>> rows) {
    List<Map<String, Object>> preview = new ArrayList<>();
    int ok = 0;
    int bad = 0;
    for (Map<String, String> row : rows) {
      Map<String, Object> item = new LinkedHashMap<>();
      String term = row.getOrDefault("term", "").trim();
      item.put("term", term);
      item.put("aliases", row.getOrDefault("aliases", ""));
      item.put("shortDefinition", row.getOrDefault("short_definition", row.getOrDefault("shortDefinition", "")));
      item.put("category", row.getOrDefault("category", ""));
      if (term.isBlank() || term.length() > 200) {
        item.put("ok", false);
        item.put("error", "term required");
        bad++;
      } else {
        item.put("ok", true);
        item.put("slug", slugify(term));
        ok++;
      }
      preview.add(item);
    }
    return Map.of("ok", ok, "bad", bad, "rows", preview);
  }

  @Transactional
  public Map<String, Object> importRows(AuthUser actor, List<Map<String, String>> rows, String ip) {
    Map<String, Object> preview = dryRunImport(rows);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> ready = (List<Map<String, Object>>) preview.get("rows");
    int created = 0;
    for (Map<String, Object> row : ready) {
      if (!Boolean.TRUE.equals(row.get("ok"))) {
        continue;
      }
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("term", row.get("term"));
      body.put("slug", row.get("slug"));
      body.put("shortDefinition", row.get("shortDefinition"));
      body.put("category", row.get("category"));
      String aliases = String.valueOf(row.getOrDefault("aliases", ""));
      body.put(
          "aliases",
          aliases.isBlank()
              ? List.of()
              : List.of(aliases.split("\\s*,\\s*")).stream().filter(s -> !s.isBlank()).toList());
      body.put("status", "DRAFT");
      create(actor, body, ip);
      created++;
    }
    return Map.of("created", created);
  }

  @Transactional(readOnly = true)
  public List<Keyword> published() {
    return keywords.findByStatusOrderByTermAsc("PUBLISHED");
  }

  private void apply(Keyword keyword, Map<String, Object> body, boolean creating) {
    String term = String.valueOf(body.getOrDefault("term", creating ? "" : keyword.getTerm())).trim();
    if (term.isBlank() || term.length() > 200) {
      throw new ApiException(400, "Term is required", "VALIDATION");
    }
    String slug =
        String.valueOf(body.getOrDefault("slug", creating ? slugify(term) : keyword.getSlug()))
            .trim()
            .toLowerCase(Locale.ROOT);
    if (!SLUG.matcher(slug).matches() || slug.length() > 160) {
      throw new ApiException(400, "Slug must be lowercase words separated by hyphens", "VALIDATION");
    }
    Long exclude = keyword.getId() == null ? -1L : keyword.getId();
    if (keywords.existsBySlugAndIdNot(slug, exclude)) {
      throw new ApiException(400, "That slug is already used", "VALIDATION");
    }
    String definition =
        String.valueOf(body.getOrDefault("shortDefinition", keyword.getShortDefinition() == null ? "" : keyword.getShortDefinition()));
    if (definition.length() > 300) {
      throw new ApiException(400, "Definition must be 300 characters or fewer", "VALIDATION");
    }
    String status =
        String.valueOf(body.getOrDefault("status", creating ? "DRAFT" : keyword.getStatus()))
            .toUpperCase(Locale.ROOT);
    if (!status.equals("DRAFT") && !status.equals("PUBLISHED")) {
      throw new ApiException(400, "Status must be DRAFT or PUBLISHED", "VALIDATION");
    }
    List<String> aliases = new ArrayList<>();
    Object rawAliases = body.get("aliases");
    if (rawAliases instanceof List<?> list) {
      for (Object item : list) {
        String alias = String.valueOf(item).trim();
        if (!alias.isBlank() && alias.length() <= 200) {
          aliases.add(alias);
        }
      }
    }
    keyword.setTerm(term);
    keyword.setSlug(slug);
    keyword.setAliases(aliases);
    keyword.setShortDefinition(definition.trim());
    keyword.setCategory(
        body.get("category") == null
            ? keyword.getCategory()
            : blankToNull(String.valueOf(body.get("category")).trim()));
    keyword.setStatus(status);
    if (body.containsKey("landingPageEnabled")) {
      keyword.setLandingPageEnabled(Boolean.TRUE.equals(body.get("landingPageEnabled")));
    }
  }

  private void indexIfPublished(Keyword keyword) {
    if (!"PUBLISHED".equals(keyword.getStatus())) {
      return;
    }
    String plain =
        keyword.getTerm()
            + " "
            + (keyword.getAliases() == null ? "" : String.join(" ", keyword.getAliases()))
            + " "
            + keyword.getShortDefinition();
    search.upsert("KEYWORD", keyword.getId(), keyword.getTerm(), plain, "/keywords/" + keyword.getSlug());
  }

  private Keyword require(Long id) {
    return keywords.findById(id).orElseThrow(() -> new ApiException(404, "Keyword not found", null));
  }

  private Map<String, Object> card(Keyword keyword) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", keyword.getId());
    body.put("slug", keyword.getSlug());
    body.put("term", keyword.getTerm());
    body.put("aliases", keyword.getAliases() == null ? List.of() : keyword.getAliases());
    body.put("shortDefinition", keyword.getShortDefinition());
    body.put("category", keyword.getCategory());
    body.put("status", keyword.getStatus());
    body.put("landingPageEnabled", keyword.isLandingPageEnabled());
    body.put("version", keyword.getVersion());
    body.put("usedIn", 0);
    return body;
  }

  private static String slugify(String term) {
    String slug =
        term.toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-+|-+$", "");
    return slug.isBlank() ? "keyword" : slug.substring(0, Math.min(160, slug.length()));
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value;
  }
}
