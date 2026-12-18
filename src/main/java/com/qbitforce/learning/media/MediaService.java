package com.qbitforce.learning.media;

import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.content.Course;
import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.content.ModuleImage;
import com.qbitforce.learning.content.ModuleImageRepository;
import com.qbitforce.learning.content.ModuleNoteRepository;
import com.qbitforce.learning.content.ModuleNoteVersion;
import com.qbitforce.learning.security.AuthUser;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MediaService {

  private final MediaAssetRepository assets;
  private final StorageService storage;
  private final ModuleImageRepository images;
  private final CourseNodeRepository nodes;
  private final ModuleNoteRepository notes;
  private final CourseRepository courses;
  private final CourseAccessService courseAccess;

  public MediaService(
      MediaAssetRepository assets,
      StorageService storage,
      ModuleImageRepository images,
      CourseNodeRepository nodes,
      ModuleNoteRepository notes,
      CourseRepository courses,
      CourseAccessService courseAccess) {
    this.assets = assets;
    this.storage = storage;
    this.images = images;
    this.nodes = nodes;
    this.notes = notes;
    this.courses = courses;
    this.courseAccess = courseAccess;
  }

  public String publicPath(MediaAsset asset) {
    return "/api/media/" + asset.getPublicKey();
  }

  @Transactional(readOnly = true)
  public MediaAsset requireByPublicKey(String key) {
    if (key == null || key.isBlank() || key.chars().allMatch(Character::isDigit)) {
      throw new ApiException(404, "That file does not exist", null);
    }
    return assets
        .findByPublicKey(key.trim())
        .orElseThrow(() -> new ApiException(404, "That file does not exist", null));
  }

  @Transactional(readOnly = true)
  public MediaAsset requireReadyByPublicKey(String key) {
    MediaAsset asset = requireByPublicKey(key);
    MediaAsset primary = asset.getParentId() == null ? asset : requireById(asset.getParentId());
    if (!"READY".equals(primary.getStatus()) && !"READY".equals(asset.getStatus())) {
      throw new ApiException(404, "That file does not exist", null);
    }
    if (!"READY".equals(asset.getStatus())) {
      throw new ApiException(404, "That file does not exist", null);
    }
    return asset;
  }

  @Transactional(readOnly = true)
  public MediaAsset requireById(Long id) {
    return assets
        .findById(id)
        .orElseThrow(() -> new ApiException(404, "That file does not exist", null));
  }

  @Transactional(readOnly = true)
  public boolean canAccess(MediaAsset asset, AuthUser user) {
    if (user != null && (user.hasRole("SUPER_ADMIN") || user.hasRole("ADMIN"))) {
      return true;
    }
    if (isPubliclyReadable(asset)) {
      return true;
    }
    return user != null && hasGrantedModuleReference(asset, user.id());
  }

  @Transactional(readOnly = true)
  public boolean isPubliclyReadable(MediaAsset asset) {
    MediaAsset root =
        asset.getParentId() == null ? asset : assets.findById(asset.getParentId()).orElse(asset);
    if (!"READY".equals(root.getStatus()) && !root.getId().equals(asset.getId())) {
      return false;
    }
    String key = root.getPublicKey();
    for (ModuleImage image : images.findByAssetId(root.getId())) {
      CourseNode module = image.getModule();
      if (isPublicModule(module) && CourseAccessService.isFreePreview(module.getCourse(), module)) {
        return true;
      }
    }
    String path = publicPath(root);
    for (CourseNode node : nodes.findByCoverImageUrl(path)) {
      if (isPublicModule(node) && CourseAccessService.isFreePreview(node.getCourse(), node)) {
        return true;
      }
    }
    Long mediaId = root.getId();
    if (courses.existsByCoverMediaIdAndStatusAndDeletedAtIsNull(mediaId, "PUBLISHED")
        || courses.existsByIntroVideoMediaIdAndStatusAndDeletedAtIsNull(mediaId, "PUBLISHED")
        || courses.existsByIntroVideoPosterMediaIdAndStatusAndDeletedAtIsNull(
            mediaId, "PUBLISHED")) {
      return true;
    }
    for (CourseNode node : nodes.findAll()) {
      if (!isPublicModule(node)) {
        continue;
      }
      ModuleNoteVersion published =
          notes.findByModuleIdOrderByVersionDesc(node.getId()).stream()
              .filter(ModuleNoteVersion::isPublished)
              .findFirst()
              .orElse(null);
      if (published != null
          && published.getBlocks() != null
          && containsKey(published.getBlocks(), key)
          && CourseAccessService.isFreePreview(node.getCourse(), node)) {
        return true;
      }
    }
    return false;
  }

  private boolean hasGrantedModuleReference(MediaAsset asset, Long userId) {
    MediaAsset root =
        asset.getParentId() == null ? asset : assets.findById(asset.getParentId()).orElse(asset);
    String key = root.getPublicKey();
    for (ModuleImage image : images.findByAssetId(root.getId())) {
      CourseNode module = image.getModule();
      if (isPublicModule(module)
          && courseAccess.hasActiveAccess(userId, module.getCourse().getId())) {
        return true;
      }
    }
    String path = publicPath(root);
    for (CourseNode node : nodes.findByCoverImageUrl(path)) {
      if (isPublicModule(node)
          && courseAccess.hasActiveAccess(userId, node.getCourse().getId())) {
        return true;
      }
    }
    for (CourseNode node : nodes.findAll()) {
      if (!isPublicModule(node)) {
        continue;
      }
      if (!courseAccess.hasActiveAccess(userId, node.getCourse().getId())) {
        continue;
      }
      ModuleNoteVersion published =
          notes.findByModuleIdOrderByVersionDesc(node.getId()).stream()
              .filter(ModuleNoteVersion::isPublished)
              .findFirst()
              .orElse(null);
      if (published != null
          && published.getBlocks() != null
          && containsKey(published.getBlocks(), key)) {
        return true;
      }
    }
    return false;
  }

  public byte[] bytes(MediaAsset asset) {
    return storage.read(asset.getStorageKey());
  }

  private static boolean isPublicModule(CourseNode node) {
    Course course = node.getCourse();
    if (course == null
        || !"PUBLISHED".equals(course.getStatus())
        || course.getDeletedAt() != null) {
      return false;
    }
    CourseNode cursor = node;
    while (cursor != null) {
      if (!"PUBLISHED".equals(cursor.getStatus()) || cursor.getDeletedAt() != null) {
        return false;
      }
      cursor = cursor.getParent();
    }
    return true;
  }

  private static boolean containsKey(Object node, String key) {
    if (node instanceof Map<?, ?> map) {
      if (key.equals(map.get("key"))
          || key.equals(map.get("mediaKey"))
          || key.equals(map.get("posterKey"))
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
    }
    return false;
  }
}
