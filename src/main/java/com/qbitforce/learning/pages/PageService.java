package com.qbitforce.learning.pages;

import com.fasterxml.jackson.databind.JsonNode;
import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.BlockValidator;
import com.qbitforce.learning.search.SearchIndexService;
import com.qbitforce.learning.security.AuthUser;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PageService {

  private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");
  private static final Set<String> RESERVED =
      Set.of(
          "admin",
          "api",
          "login",
          "courses",
          "modules",
          "quantum",
          "verify",
          "assets",
          "media",
          "search",
          "keywords",
          "pages",
          "static",
          "health",
          "actuator");

  private final PageRepository pages;
  private final PageNoteRepository notes;
  private final BlockValidator blocks;
  private final AuditService audit;
  private final SearchIndexService search;

  public PageService(
      PageRepository pages,
      PageNoteRepository notes,
      BlockValidator blocks,
      AuditService audit,
      SearchIndexService search) {
    this.pages = pages;
    this.notes = notes;
    this.blocks = blocks;
    this.audit = audit;
    this.search = search;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> list() {
    return pages.findByDeletedAtIsNullOrderBySortOrderAscIdAsc().stream().map(this::card).toList();
  }

  @Transactional(readOnly = true)
  public Map<String, Object> get(Long id) {
    return detail(require(id));
  }

  @Transactional
  public Map<String, Object> create(AuthUser actor, String title, String ip) {
    Page page = new Page();
    page.setTitle(title == null || title.isBlank() ? "New page" : title.trim());
    page.setSlug(uniqueSlug(slugify(page.getTitle()), null));
    page.setStatus("DRAFT");
    page.setSortOrder(pages.maxSortOrder() + 1);
    page.setRowVersion(0);
    page.setCreatedBy(actor.id());
    page.setUpdatedBy(actor.id());
    page.setCreatedAt(Time.now());
    page.setUpdatedAt(Time.now());
    pages.save(page);
    PageNoteVersion draft = new PageNoteVersion();
    draft.setPage(page);
    draft.setVersion(1);
    draft.setBlocks(List.of());
    draft.setPublished(false);
    draft.setCreatedBy(actor.id());
    draft.setCreatedAt(Time.now());
    notes.save(draft);
    audit.record(actor.id(), actor.email(), "CREATE", "page", String.valueOf(page.getId()), null, card(page), ip);
    return detail(page);
  }

  @Transactional
  public Map<String, Object> update(AuthUser actor, Long id, Map<String, Object> body, String ip) {
    Page page = require(id);
    Integer version = body.get("rowVersion") instanceof Number n ? n.intValue() : null;
    if (version != null && version != page.getRowVersion()) {
      throw new ApiException(409, "This page changed. Reload and try again.", "CONFLICT");
    }
    Map<String, Object> before = card(page);
    if (body.containsKey("title")) {
      page.setTitle(String.valueOf(body.get("title")).trim());
    }
    if (body.containsKey("slug")) {
      String slug = String.valueOf(body.get("slug")).trim().toLowerCase(Locale.ROOT);
      rejectReserved(slug);
      if (!SLUG.matcher(slug).matches()) {
        throw new ApiException(400, "Slug must be lowercase words separated by hyphens", "VALIDATION");
      }
      if (pages.existsBySlugAndIdNotAndDeletedAtIsNull(slug, page.getId())) {
        throw new ApiException(400, "That slug is already used", "VALIDATION");
      }
      page.setSlug(slug);
    }
    if (body.containsKey("seoTitle")) {
      page.setSeoTitle(blank(String.valueOf(body.get("seoTitle"))));
    }
    if (body.containsKey("seoDescription")) {
      page.setSeoDescription(blank(String.valueOf(body.get("seoDescription"))));
    }
    if (body.containsKey("showInHeader")) {
      page.setShowInHeader(Boolean.TRUE.equals(body.get("showInHeader")));
    }
    if (body.containsKey("showInFooter")) {
      page.setShowInFooter(Boolean.TRUE.equals(body.get("showInFooter")));
    }
    page.setUpdatedBy(actor.id());
    page.setUpdatedAt(Time.now());
    page.setRowVersion(page.getRowVersion() + 1);
    pages.save(page);
    audit.record(actor.id(), actor.email(), "UPDATE", "page", String.valueOf(id), before, card(page), ip);
    return detail(page);
  }

  @Transactional
  public Map<String, Object> saveDraft(AuthUser actor, Long id, Integer rowVersion, List<JsonNode> raw, String ip) {
    Page page = require(id);
    if (rowVersion != null && rowVersion != page.getRowVersion()) {
      throw new ApiException(409, "This page changed. Reload and try again.", "CONFLICT");
    }
    List<Map<String, Object>> clean = blocks.validate(raw);
    PageNoteVersion draft =
        notes.findByPageIdOrderByVersionDesc(id).stream()
            .filter(v -> !v.isPublished())
            .findFirst()
            .orElse(null);
    if (draft == null) {
      draft = new PageNoteVersion();
      draft.setPage(page);
      draft.setVersion(notes.maxVersion(id) + 1);
      draft.setPublished(false);
      draft.setCreatedBy(actor.id());
      draft.setCreatedAt(Time.now());
    }
    draft.setBlocks(clean);
    notes.save(draft);
    page.setUpdatedBy(actor.id());
    page.setUpdatedAt(Time.now());
    page.setRowVersion(page.getRowVersion() + 1);
    pages.save(page);
    Map<String, Object> body = detail(page);
    body.put("blocks", clean);
    body.put("savedAt", Time.now().toString());
    return body;
  }

  @Transactional
  public Map<String, Object> publish(AuthUser actor, Long id, String ip) {
    Page page = require(id);
    PageNoteVersion draft =
        notes.findByPageIdOrderByVersionDesc(id).stream().findFirst().orElse(null);
    if (draft == null) {
      throw new ApiException(400, "Nothing to publish", "VALIDATION");
    }
    if (!draft.isPublished()) {
      PageNoteVersion live = new PageNoteVersion();
      live.setPage(page);
      live.setVersion(notes.maxVersion(id) + 1);
      live.setBlocks(draft.getBlocks());
      live.setPublished(true);
      live.setLabel("Published");
      live.setCreatedBy(actor.id());
      live.setCreatedAt(Time.now());
      notes.save(live);
    } else {
      draft.setPublished(true);
      notes.save(draft);
    }
    page.setStatus("PUBLISHED");
    page.setUpdatedBy(actor.id());
    page.setUpdatedAt(Time.now());
    page.setRowVersion(page.getRowVersion() + 1);
    pages.save(page);
    List<Map<String, Object>> blocks =
        notes.findByPageIdOrderByVersionDesc(id).stream()
            .filter(PageNoteVersion::isPublished)
            .findFirst()
            .map(PageNoteVersion::getBlocks)
            .orElse(List.of());
    search.indexBlocks("PAGE", page.getId(), page.getTitle(), blocks, "/pages/" + page.getSlug());
    audit.record(actor.id(), actor.email(), "PUBLISH", "page", String.valueOf(id), null, card(page), ip);
    return detail(page);
  }

  @Transactional
  public void reorder(AuthUser actor, List<Long> ids, String ip) {
    int order = 1;
    for (Long id : ids) {
      Page page = require(id);
      page.setSortOrder(order++);
      page.setUpdatedBy(actor.id());
      page.setUpdatedAt(Time.now());
      pages.save(page);
    }
    audit.record(actor.id(), actor.email(), "REORDER", "page", "batch", null, Map.of("ids", ids), ip);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> publicBySlug(String slug) {
    Page page =
        pages
            .findBySlugAndDeletedAtIsNull(slug)
            .filter(p -> "PUBLISHED".equals(p.getStatus()))
            .orElseThrow(() -> new ApiException(404, "Page not found", null));
    List<Map<String, Object>> blocks =
        notes.findByPageIdOrderByVersionDesc(page.getId()).stream()
            .filter(PageNoteVersion::isPublished)
            .findFirst()
            .map(PageNoteVersion::getBlocks)
            .orElse(List.of());
    Map<String, Object> body = card(page);
    body.put("blocks", blocks);
    return body;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> nav() {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put(
        "header",
        pages.findByStatusAndShowInHeaderTrueAndDeletedAtIsNullOrderBySortOrderAscIdAsc("PUBLISHED")
            .stream()
            .map(this::navCard)
            .toList());
    body.put(
        "footer",
        pages.findByStatusAndShowInFooterTrueAndDeletedAtIsNullOrderBySortOrderAscIdAsc("PUBLISHED")
            .stream()
            .map(this::navCard)
            .toList());
    return body;
  }

  public static void rejectReserved(String slug) {
    if (slug == null || RESERVED.contains(slug.toLowerCase(Locale.ROOT))) {
      throw new ApiException(400, "That slug is reserved", "VALIDATION");
    }
  }

  private Map<String, Object> detail(Page page) {
    Map<String, Object> body = card(page);
    PageNoteVersion draft =
        notes.findByPageIdOrderByVersionDesc(page.getId()).stream().findFirst().orElse(null);
    body.put("blocks", draft == null || draft.getBlocks() == null ? List.of() : draft.getBlocks());
    body.put("contentVersion", draft == null ? 0 : draft.getVersion());
    return body;
  }

  private Map<String, Object> card(Page page) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", page.getId());
    body.put("slug", page.getSlug());
    body.put("title", page.getTitle());
    body.put("status", page.getStatus());
    body.put("seoTitle", page.getSeoTitle());
    body.put("seoDescription", page.getSeoDescription());
    body.put("showInHeader", page.isShowInHeader());
    body.put("showInFooter", page.isShowInFooter());
    body.put("sortOrder", page.getSortOrder());
    body.put("rowVersion", page.getRowVersion());
    return body;
  }

  private Map<String, Object> navCard(Page page) {
    return Map.of("id", page.getId(), "slug", page.getSlug(), "title", page.getTitle(), "href", "/pages/" + page.getSlug());
  }

  private Page require(Long id) {
    Page page = pages.findById(id).orElseThrow(() -> new ApiException(404, "Page not found", null));
    if (page.getDeletedAt() != null) {
      throw new ApiException(404, "Page not found", null);
    }
    return page;
  }

  private String uniqueSlug(String base, Long exclude) {
    rejectReserved(base);
    String slug = base;
    int i = 2;
    while (pages.existsBySlugAndIdNotAndDeletedAtIsNull(slug, exclude == null ? -1L : exclude)) {
      slug = base + "-" + i++;
    }
    return slug;
  }

  private static String slugify(String title) {
    String slug =
        title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
    return slug.isBlank() ? "page" : slug.substring(0, Math.min(160, slug.length()));
  }

  private static String blank(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
