package com.qbitforce.learning.site;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.media.MediaAssetRepository;
import com.qbitforce.learning.media.MediaService;
import com.qbitforce.learning.security.AuthUser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SiteService {

  private static final Set<String> PAGE_SLUGS = Set.of("home", "institutions", "students", "about");
  private static final Set<String> RESOURCE_TYPES =
      Set.of("BROCHURE", "LAB_GUIDE", "ARTICLE", "VIDEO");

  private final SiteMarketingPageRepository pages;
  private final SiteResourceRepository resources;
  private final MediaAssetRepository mediaAssets;
  private final MediaService media;
  private final ObjectMapper json;

  public SiteService(
      SiteMarketingPageRepository pages,
      SiteResourceRepository resources,
      MediaAssetRepository mediaAssets,
      MediaService media,
      ObjectMapper json) {
    this.pages = pages;
    this.resources = resources;
    this.mediaAssets = mediaAssets;
    this.media = media;
    this.json = json;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> listPages() {
    List<Map<String, Object>> out = new ArrayList<>();
    for (SiteMarketingPage page : pages.findAll()) {
      out.add(pageSummary(page));
    }
    return out;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> getPage(String slug) {
    return pageBody(requirePage(slug));
  }

  @Transactional
  public Map<String, Object> savePage(AuthUser actor, String slug, JsonNode content) {
    SiteMarketingPage page = requirePage(slug);
    if (content == null || content.isNull() || !content.isObject()) {
      throw new ApiException(400, "Content must be a JSON object", "VALIDATION");
    }
    try {
      String raw = json.writeValueAsString(content);
      if (raw.length() > 500_000) {
        throw new ApiException(400, "Page content is too large", "VALIDATION");
      }
      page.setContent(raw);
    } catch (ApiException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ApiException(400, "Content could not be saved", "VALIDATION");
    }
    page.setUpdatedAt(Time.now());
    page.setUpdatedBy(actor == null ? null : actor.id());
    pages.save(page);
    return pageBody(page);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> publicPage(String slug) {
    SiteMarketingPage page = requirePage(slug);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("slug", page.getSlug());
    body.put("content", parseContent(page.getContent()));
    return body;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> listResourcesAdmin() {
    return resources.findAllByOrderBySortOrderAscIdDesc().stream().map(this::resourceAdmin).toList();
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> listResourcesPublic() {
    return resources.findByPublishedTrueOrderBySortOrderAscIdDesc().stream()
        .map(this::resourcePublic)
        .toList();
  }

  @Transactional
  public Map<String, Object> createResource(Map<String, Object> body) {
    SiteResource row = new SiteResource();
    applyResource(row, body);
    row.setCreatedAt(Time.now());
    row.setUpdatedAt(Time.now());
    resources.save(row);
    return resourceAdmin(row);
  }

  @Transactional
  public Map<String, Object> updateResource(Long id, Map<String, Object> body) {
    SiteResource row =
        resources.findById(id).orElseThrow(() -> new ApiException(404, "Resource not found", null));
    applyResource(row, body);
    row.setUpdatedAt(Time.now());
    resources.save(row);
    return resourceAdmin(row);
  }

  @Transactional
  public void deleteResource(Long id) {
    if (!resources.existsById(id)) {
      throw new ApiException(404, "Resource not found", null);
    }
    resources.deleteById(id);
  }

  private void applyResource(SiteResource row, Map<String, Object> body) {
    String title = stringVal(body.get("title"));
    if (title == null || title.isBlank()) {
      throw new ApiException(400, "Title is required", "VALIDATION");
    }
    if (title.length() > 200) {
      throw new ApiException(400, "Title is too long", "VALIDATION");
    }
    String type = stringVal(body.get("resourceType"));
    if (type == null) {
      type = stringVal(body.get("type"));
    }
    if (type == null) {
      throw new ApiException(400, "Resource type is required", "VALIDATION");
    }
    type = type.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
    if (!RESOURCE_TYPES.contains(type)) {
      throw new ApiException(400, "Resource type is not valid", "VALIDATION");
    }
    Long mediaId = longVal(body.get("mediaId"));
    String externalUrl = stringVal(body.get("externalUrl"));
    if (mediaId == null && (externalUrl == null || externalUrl.isBlank())) {
      throw new ApiException(400, "Provide a file or an external link", "VALIDATION");
    }
    if (mediaId != null) {
      mediaAssets
          .findById(mediaId)
          .orElseThrow(() -> new ApiException(400, "Media was not found", "VALIDATION"));
    }
    Long thumbId = longVal(body.get("thumbnailMediaId"));
    if (thumbId != null) {
      mediaAssets
          .findById(thumbId)
          .orElseThrow(() -> new ApiException(400, "Thumbnail media was not found", "VALIDATION"));
    }
    if (externalUrl != null && externalUrl.length() > 500) {
      throw new ApiException(400, "External URL is too long", "VALIDATION");
    }
    String summary = stringVal(body.get("summary"));
    if (summary != null && summary.length() > 500) {
      throw new ApiException(400, "Summary is too long", "VALIDATION");
    }
    row.setTitle(title.trim());
    row.setResourceType(type);
    row.setMediaId(mediaId);
    row.setExternalUrl(blankToNull(externalUrl));
    row.setThumbnailMediaId(thumbId);
    row.setSummary(blankToNull(summary));
    row.setPublished(boolVal(body.get("published")));
    Integer sort = intVal(body.get("sortOrder"));
    row.setSortOrder(sort == null ? 0 : sort);
  }

  private SiteMarketingPage requirePage(String slug) {
    String key = slug == null ? "" : slug.trim().toLowerCase(Locale.ROOT);
    if (!PAGE_SLUGS.contains(key)) {
      throw new ApiException(404, "Page not found", null);
    }
    return pages
        .findById(key)
        .orElseThrow(() -> new ApiException(404, "Page not found", null));
  }

  private Map<String, Object> pageSummary(SiteMarketingPage page) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("slug", page.getSlug());
    body.put("updatedAt", page.getUpdatedAt());
    return body;
  }

  private Map<String, Object> pageBody(SiteMarketingPage page) {
    Map<String, Object> body = pageSummary(page);
    body.put("content", parseContent(page.getContent()));
    body.put("updatedBy", page.getUpdatedBy());
    return body;
  }

  private Map<String, Object> resourceAdmin(SiteResource row) {
    Map<String, Object> body = resourceBase(row);
    body.put("mediaId", row.getMediaId());
    body.put("thumbnailMediaId", row.getThumbnailMediaId());
    body.put("published", row.isPublished());
    body.put("createdAt", row.getCreatedAt());
    body.put("updatedAt", row.getUpdatedAt());
    return body;
  }

  private Map<String, Object> resourcePublic(SiteResource row) {
    return resourceBase(row);
  }

  private Map<String, Object> resourceBase(SiteResource row) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", row.getId());
    body.put("title", row.getTitle());
    body.put("resourceType", row.getResourceType());
    body.put("externalUrl", row.getExternalUrl());
    body.put("summary", row.getSummary());
    body.put("sortOrder", row.getSortOrder());
    if (row.getThumbnailMediaId() != null) {
      mediaAssets
          .findById(row.getThumbnailMediaId())
          .ifPresent(asset -> body.put("thumbnailUrl", media.publicPath(asset)));
    }
    if (row.getMediaId() != null) {
      mediaAssets
          .findById(row.getMediaId())
          .ifPresent(
              asset -> {
                body.put("fileUrl", media.publicPath(asset));
                body.put("fileName", asset.getOriginalName());
                body.put("fileSizeBytes", asset.getSizeBytes());
              });
    }
    return body;
  }

  private Object parseContent(String raw) {
    if (raw == null || raw.isBlank()) {
      return Map.of();
    }
    try {
      return json.readValue(raw, Object.class);
    } catch (Exception ex) {
      return Map.of();
    }
  }

  private static String stringVal(Object value) {
    return value == null ? null : String.valueOf(value);
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static Long longVal(Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof Number number) {
      return number.longValue();
    }
    String text = String.valueOf(value).trim();
    if (text.isEmpty()) {
      return null;
    }
    try {
      return Long.parseLong(text);
    } catch (NumberFormatException ex) {
      throw new ApiException(400, "Invalid id", "VALIDATION");
    }
  }

  private static Integer intVal(Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof Number number) {
      return number.intValue();
    }
    try {
      return Integer.parseInt(String.valueOf(value).trim());
    } catch (NumberFormatException ex) {
      throw new ApiException(400, "Invalid sort order", "VALIDATION");
    }
  }

  private static boolean boolVal(Object value) {
    if (value instanceof Boolean bool) {
      return bool;
    }
    return "true".equalsIgnoreCase(String.valueOf(value));
  }
}
