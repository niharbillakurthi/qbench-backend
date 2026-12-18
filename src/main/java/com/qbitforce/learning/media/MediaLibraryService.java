package com.qbitforce.learning.media;

import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.Course;
import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.content.ModuleNoteRepository;
import com.qbitforce.learning.content.ModuleNoteVersion;
import com.qbitforce.learning.security.AuthUser;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MediaLibraryService {

  private final MediaAssetRepository assets;
  private final MediaUploadService uploads;
  private final StorageService storage;
  private final ModuleNoteRepository notes;
  private final CourseNodeRepository nodes;
  private final CourseRepository courses;
  private final AuditService audit;
  private final com.qbitforce.learning.config.AppProperties properties;

  public MediaLibraryService(
      MediaAssetRepository assets,
      MediaUploadService uploads,
      StorageService storage,
      ModuleNoteRepository notes,
      CourseNodeRepository nodes,
      CourseRepository courses,
      AuditService audit,
      com.qbitforce.learning.config.AppProperties properties) {
    this.assets = assets;
    this.uploads = uploads;
    this.storage = storage;
    this.notes = notes;
    this.nodes = nodes;
    this.courses = courses;
    this.audit = audit;
    this.properties = properties;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> list(String kind, String q) {
    String kindFilter = kind == null || kind.isBlank() ? null : kind.trim().toUpperCase();
    String query = q == null || q.isBlank() ? null : q.trim();
    List<Map<String, Object>> rows = new ArrayList<>();
    for (MediaAsset asset : assets.searchLibrary(kindFilter, query)) {
      Map<String, Object> row = uploads.card(asset);
      List<Map<String, Object>> used = usages(asset.getPublicKey());
      row.put("usedIn", used.size());
      row.put("usages", used);
      rows.add(row);
    }
    return rows;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> get(Long id) {
    MediaAsset asset = requireReady(id);
    Map<String, Object> row = uploads.card(asset);
    List<Map<String, Object>> used = usages(asset.getPublicKey());
    row.put("usedIn", used.size());
    row.put("usages", used);
    row.put("variants", assets.findByParentId(asset.getId()).stream().map(uploads::card).toList());
    return row;
  }

  @Transactional
  public Map<String, Object> update(
      AuthUser actor, Long id, String displayName, String defaultAlt, String ip) {
    MediaAsset asset = requireReady(id);
    Map<String, Object> before =
        Map.of(
            "displayName",
            asset.getDisplayName() == null ? "" : asset.getDisplayName(),
            "defaultAlt",
            asset.getDefaultAlt() == null ? "" : asset.getDefaultAlt());
    if (displayName != null) {
      asset.setDisplayName(MediaKinds.safeName(displayName));
    }
    if (defaultAlt != null) {
      asset.setDefaultAlt(defaultAlt.strip());
    }
    asset.setUpdatedAt(Time.now());
    asset.setUpdatedBy(actor.id());
    assets.save(asset);
    audit.record(
        actor.id(),
        actor.email(),
        "UPDATE",
        "media",
        String.valueOf(id),
        before,
        Map.of("displayName", asset.getDisplayName(), "defaultAlt", asset.getDefaultAlt()),
        ip);
    return get(id);
  }

  @Transactional
  public void delete(AuthUser actor, Long id, String ip) {
    MediaAsset asset = requireReady(id);
    List<Map<String, Object>> used = usages(asset.getPublicKey());
    if (!used.isEmpty()) {
      throw new ApiException(
          409, "This file is used in " + used.size() + " module(s)", "IN_USE", Map.of("usages", used));
    }
    for (MediaAsset variant : assets.findByParentId(asset.getId())) {
      storage.delete(variant.getStorageKey());
      assets.delete(variant);
    }
    storage.delete(asset.getStorageKey());
    assets.delete(asset);
    audit.record(
        actor.id(), actor.email(), "DELETE", "media", String.valueOf(id), null, Map.of(), ip);
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> usages(String publicKey) {
    List<Map<String, Object>> rows = new ArrayList<>();
    for (CourseNode node : nodes.findAll()) {
      if (node.getDeletedAt() != null) {
        continue;
      }
      if (publicKey.equals(extractKey(node.getCoverImageUrl()))) {
        rows.add(usageRow(node));
        continue;
      }
      ModuleNoteVersion note =
          notes.findByModuleIdOrderByVersionDesc(node.getId()).stream().findFirst().orElse(null);
      if (note != null && note.getBlocks() != null && containsKey(note.getBlocks(), publicKey)) {
        rows.add(usageRow(node));
      }
    }
    for (Course course : courses.findAll()) {
      if (course.getCoverMediaId() != null) {
        assets
            .findById(course.getCoverMediaId())
            .filter(asset -> publicKey.equals(asset.getPublicKey()))
            .ifPresent(
                asset -> {
                  Map<String, Object> row = new LinkedHashMap<>();
                  row.put("type", "course");
                  row.put("id", course.getId());
                  row.put("title", course.getTitle());
                  rows.add(row);
                });
      }
    }
    return rows;
  }

  public String playbackUrl(MediaAsset asset) {
    if ("s3".equals(storage.driver())) {
      return storage.signedGetUrl(
          asset.getStorageKey(), Duration.ofMinutes(properties.media().signedUrlMinutes()));
    }
    return "/api/media/" + asset.getPublicKey() + "/stream";
  }

  private MediaAsset requireReady(Long id) {
    MediaAsset asset =
        assets.findById(id).orElseThrow(() -> new ApiException(404, "That file does not exist", null));
    if (!"READY".equals(asset.getStatus()) || asset.getParentId() != null) {
      throw new ApiException(404, "That file does not exist", null);
    }
    return asset;
  }

  private static Map<String, Object> usageRow(CourseNode node) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("type", "module");
    row.put("id", node.getId());
    row.put("title", node.getTitle());
    row.put("courseId", node.getCourse().getId());
    return row;
  }

  private static String extractKey(String url) {
    if (url == null) {
      return null;
    }
    String marker = "/api/media/";
    int at = url.indexOf(marker);
    if (at < 0) {
      return null;
    }
    String rest = url.substring(at + marker.length());
    int slash = rest.indexOf('/');
    return slash < 0 ? rest : rest.substring(0, slash);
  }

  private static boolean containsKey(Object node, String key) {
    if (node instanceof Map<?, ?> map) {
      Object value = map.get("key");
      if (key.equals(value) || key.equals(map.get("mediaKey")) || key.equals(map.get("posterKey"))
          || key.equals(map.get("captionsKey"))) {
        return true;
      }
      for (Object child : map.values()) {
        if (containsKey(child, key)) {
          return true;
        }
      }
    } else if (node instanceof List<?> list) {
      for (Object child : list) {
        if (containsKey(child, key)) {
          return true;
        }
      }
    } else if (node instanceof String text && text.contains(key)) {
      return true;
    }
    return false;
  }
}
