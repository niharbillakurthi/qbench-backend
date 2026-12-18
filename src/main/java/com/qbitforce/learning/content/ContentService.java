package com.qbitforce.learning.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.AppProperties;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.media.MediaAsset;
import com.qbitforce.learning.media.MediaAssetRepository;
import com.qbitforce.learning.progress.ProgressService;
import com.qbitforce.learning.quiz.QuizService;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContentService {

  public static final String CACHE = "publicContent";
  private static final Pattern CUSTOM_NUMBER =
      Pattern.compile("^[A-Za-z0-9][A-Za-z0-9 ._-]{0,19}$");
  private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");

  private final CourseRepository courses;
  private final CourseNodeRepository nodes;
  private final ModuleNoteRepository notes;
  private final ModuleMediaRepository media;
  private final ModuleImageRepository images;
  private final BlockValidator blocks;
  private final Slugs slugs;
  private final AuditService audit;
  private final CacheManager cacheManager;
  private final ObjectMapper objectMapper;
  private final AppProperties properties;
  private final UserRepository users;
  private final MediaAssetRepository mediaAssets;
  private final CourseAccessService courseAccess;
  private final QuizService quizzes;
  private final ProgressService progress;
  private final CoursePageFields pageFields;

  public ContentService(
      CourseRepository courses,
      CourseNodeRepository nodes,
      ModuleNoteRepository notes,
      ModuleMediaRepository media,
      ModuleImageRepository images,
      BlockValidator blocks,
      Slugs slugs,
      AuditService audit,
      CacheManager cacheManager,
      ObjectMapper objectMapper,
      AppProperties properties,
      UserRepository users,
      MediaAssetRepository mediaAssets,
      CourseAccessService courseAccess,
      QuizService quizzes,
      ProgressService progress,
      CoursePageFields pageFields) {
    this.users = users;
    this.courses = courses;
    this.nodes = nodes;
    this.notes = notes;
    this.media = media;
    this.images = images;
    this.blocks = blocks;
    this.slugs = slugs;
    this.audit = audit;
    this.cacheManager = cacheManager;
    this.objectMapper = objectMapper;
    this.properties = properties;
    this.mediaAssets = mediaAssets;
    this.courseAccess = courseAccess;
    this.quizzes = quizzes;
    this.progress = progress;
    this.pageFields = pageFields;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> tree(Long courseId) {
    requireCourse(courseId);
    Index index = index(courseId);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("nodes", index.roots().stream().map(node -> treeNode(index, node)).toList());
    body.put("warnings", index.warnings());
    body.put(
        "deleted", index.deletedRoots().stream().map(node -> deletedRow(index, node)).toList());
    return body;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> module(Long courseId, Long id) {
    requireCourse(courseId);
    Index index = index(courseId);
    CourseNode node = alive(index, courseId, id);
    return detail(index, node);
  }

  @Transactional
  public Map<String, Object> create(
      AuthUser actor, Long courseId, Long parentId, String title, String ip) {
    Course course = requireCourse(courseId);
    CourseNode parent = parentId == null ? null : alive(index(courseId), courseId, parentId);
    CourseNode node = blank(actor, course, parent, title, "");
    List<CourseNode> siblings = new ArrayList<>(siblingsOf(courseId, parent));
    node.setSortOrder(siblings.size() + 1);
    node.setSlug(slugs.unique(title, slug -> taken(course.getId(), parentId, slug, -1L)));
    nodes.save(node);
    media.save(blankMedia(node));
    audit.record(
        actor.id(),
        actor.email(),
        "CREATE",
        "module",
        String.valueOf(node.getId()),
        null,
        snap(node),
        ip);
    if (parentId == null) {
      quizzes.ensureModuleQuiz(courseId, node.getId());
    }
    evict();
    return detail(index(courseId), node);
  }

  @Transactional
  public Map<String, Object> update(
      AuthUser actor,
      Long courseId,
      Long id,
      String title,
      String slug,
      String summary,
      String numberMode,
      String customNumber,
      Integer estimatedMinutes,
      String coverImageUrl,
      String coverAlt,
      String status,
      Integer version,
      String ip) {
    CourseNode node = nodes.findById(id).orElseThrow(this::missing);
    ensureCourseScope(node, courseId);
    if (node.getDeletedAt() != null) {
      throw missing();
    }
    checkVersion(node, version);
    Map<String, Object> before = snap(node);
    node.setTitle(title.trim());
    node.setSummary(summary == null ? "" : summary.trim());
    String nextSlug = slug == null || slug.isBlank() ? slugs.slugify(title) : slug.trim();
    if (!SLUG.matcher(nextSlug).matches() || nextSlug.length() > 160) {
      throw new ApiException(
          400, "Slug must be short lowercase words separated by hyphens", "VALIDATION");
    }
    Long parentId = node.getParent() == null ? null : node.getParent().getId();
    if (taken(node.getCourse().getId(), parentId, nextSlug, node.getId())) {
      throw new ApiException(400, "A sibling already uses that slug", "VALIDATION");
    }
    node.setSlug(nextSlug);
    applyNumber(node, numberMode, customNumber);
    node.setEstimatedMinutes(estimatedMinutes);
    node.setCoverImageUrl(blankToNull(coverImageUrl));
    node.setCoverAlt(blankToNull(coverAlt));
    if (status != null && !status.isBlank()) {
      node.setStatus(status);
    }
    bump(node, actor.id());
    nodes.save(node);
    audit.record(
        actor.id(), actor.email(), "UPDATE", "module", String.valueOf(id), before, snap(node), ip);
    evict();
    return detail(index(courseId), node);
  }

  @Transactional
  public void delete(AuthUser actor, Long courseId, Long id, boolean permanent, String ip) {
    CourseNode node = nodes.findById(id).orElseThrow(this::missing);
    ensureCourseScope(node, courseId);
    if (permanent) {
      if (!actor.hasRole("SUPER_ADMIN")) {
        throw new ApiException(403, "Only a super admin can permanently delete content", null);
      }
      purge(node);
      audit.record(
          actor.id(),
          actor.email(),
          "DELETE",
          "module",
          String.valueOf(id),
          snap(node),
          Map.of("permanent", true),
          ip);
    } else {
      if (node.getDeletedAt() != null) {
        throw missing();
      }
      LocalDateTime now = Time.now();
      softDelete(node, now, actor.id());
      audit.record(
          actor.id(),
          actor.email(),
          "DELETE",
          "module",
          String.valueOf(id),
          null,
          Map.of("permanent", false),
          ip);
    }
    evict();
  }

  @Transactional
  public Map<String, Object> restore(AuthUser actor, Long courseId, Long id, String ip) {
    CourseNode node = nodes.findById(id).orElseThrow(this::missing);
    ensureCourseScope(node, courseId);
    if (node.getDeletedAt() == null) {
      throw new ApiException(400, "That module is not deleted", "VALIDATION");
    }
    if (node.getParent() != null && node.getParent().getDeletedAt() != null) {
      throw new ApiException(400, "Restore the parent module first", "VALIDATION");
    }
    restoreTree(node, actor.id());
    audit.record(
        actor.id(), actor.email(), "RESTORE", "module", String.valueOf(id), null, snap(node), ip);
    evict();
    return detail(index(courseId), node);
  }

  @Transactional
  public Map<String, Object> move(
      AuthUser actor,
      Long courseId,
      Long id,
      Long newParentId,
      int newIndex,
      Integer version,
      String ip) {
    requireCourse(courseId);
    CourseNode node =
        nodes.findById(id).filter(candidate -> candidate.getDeletedAt() == null).orElseThrow(this::missing);
    if (!node.getCourse().getId().equals(courseId)) {
      throw new ApiException(400, "A module cannot be moved into another course", "VALIDATION");
    }
    Index index = index(courseId);
    checkVersion(node, version);
    CourseNode parent = null;
    if (newParentId != null) {
      parent =
          nodes
              .findById(newParentId)
              .filter(candidate -> candidate.getDeletedAt() == null)
              .orElseThrow(this::missing);
      if (!parent.getCourse().getId().equals(courseId)) {
        throw new ApiException(400, "A module cannot be moved into another course", "VALIDATION");
      }
    }
    if (parent != null
        && (parent.getId().equals(node.getId()) || contains(index, node.getId(), parent.getId()))) {
      throw new ApiException(400, "A module cannot be moved inside itself", "VALIDATION");
    }
    node.setParent(parent);
    Long parentId = parent == null ? null : parent.getId();
    if (taken(node.getCourse().getId(), parentId, node.getSlug(), node.getId())) {
      node.setSlug(
          slugs.unique(
              node.getTitle(),
              slug -> taken(node.getCourse().getId(), parentId, slug, node.getId())));
    }
    List<CourseNode> siblings = new ArrayList<>();
    for (CourseNode sibling : parent == null ? index.roots() : index.children(parent.getId())) {
      if (!sibling.getId().equals(node.getId())) {
        siblings.add(sibling);
      }
    }
    int at = Math.max(0, Math.min(newIndex, siblings.size()));
    siblings.add(at, node);
    int order = 1;
    for (CourseNode sibling : siblings) {
      sibling.setSortOrder(order++);
    }
    bump(node, actor.id());
    nodes.saveAll(siblings);
    audit.record(
        actor.id(),
        actor.email(),
        "MOVE",
        "module",
        String.valueOf(id),
        null,
        Map.of("parentId", parentId == null ? 0 : parentId, "index", at),
        ip);
    evict();
    return tree(courseId);
  }

  @Transactional
  public Map<String, Object> duplicate(
      AuthUser actor, Long courseId, Long id, boolean includeChildren, String ip) {
    Index index = index(courseId);
    CourseNode source = alive(index, courseId, id);
    CourseNode copy =
        copyNode(actor, source, source.getParent(), source.getCourse(), includeChildren);
    List<CourseNode> siblings =
        new ArrayList<>(
            source.getParent() == null
                ? index.roots()
                : index.children(source.getParent().getId()));
    int at = 0;
    for (int i = 0; i < siblings.size(); i++) {
      if (siblings.get(i).getId().equals(source.getId())) {
        at = i + 1;
      }
    }
    siblings.add(at, copy);
    int order = 1;
    for (CourseNode sibling : siblings) {
      sibling.setSortOrder(order++);
    }
    nodes.saveAll(siblings);
    audit.record(
        actor.id(),
        actor.email(),
        "DUPLICATE",
        "module",
        String.valueOf(copy.getId()),
        Map.of("sourceId", id),
        snap(copy),
        ip);
    evict();
    return detail(index(courseId), copy);
  }

  @Transactional
  public Map<String, Object> publish(
      AuthUser actor, Long courseId, Long id, boolean includeChildren, String ip) {
    Index index = index(courseId);
    CourseNode node = alive(index, courseId, id);
    setStatus(node, "PUBLISHED", actor.id());
    if (includeChildren) {
      for (CourseNode child : descendants(index, node.getId())) {
        setStatus(child, "PUBLISHED", actor.id());
      }
    }
    audit.record(
        actor.id(),
        actor.email(),
        "PUBLISH",
        "module",
        String.valueOf(id),
        null,
        Map.of("includeChildren", includeChildren),
        ip);
    evict();
    return detail(index(courseId), node);
  }

  @Transactional
  public Map<String, Object> unpublish(AuthUser actor, Long courseId, Long id, String ip) {
    CourseNode node = alive(index(courseId), courseId, id);
    setStatus(node, "DRAFT", actor.id());
    audit.record(
        actor.id(), actor.email(), "UNPUBLISH", "module", String.valueOf(id), null, snap(node), ip);
    evict();
    return detail(index(courseId), node);
  }

  @Transactional
  public int copyAllModules(AuthUser actor, Long fromCourseId, Long toCourseId, String ip) {
    requireCourse(fromCourseId);
    Course target = requireCourse(toCourseId);
    quizzes.ensureCourseQuizzes(toCourseId);
    Index sourceIndex = index(fromCourseId);
    int copied = 0;
    for (CourseNode root : sourceIndex.roots()) {
      copyNode(actor, root, null, target, true);
      copied += 1 + descendants(sourceIndex, root.getId()).size();
    }
    audit.record(
        actor.id(),
        actor.email(),
        "COPY_MODULES",
        "course",
        String.valueOf(toCourseId),
        Map.of("sourceCourseId", fromCourseId),
        Map.of("modulesCopied", copied),
        ip);
    evict();
    return copied;
  }

  @Transactional
  public void purgeAllModules(Long courseId) {
    requireCourse(courseId);
    for (CourseNode node : nodes.findByCourseIdOrderBySortOrderAscIdAsc(courseId)) {
      if (node.getParent() == null) {
        purge(node);
      }
    }
    evict();
  }

  @Transactional
  public Map<String, Object> saveMedia(
      AuthUser actor,
      Long courseId,
      Long id,
      String mediaType,
      String videoUrl,
      String videoTitle,
      Integer durationSeconds,
      Integer startSeconds,
      String thumbnailUrl,
      String captionsUrl,
      String transcriptNote,
      List<Map<String, Object>> imageRows,
      Integer version,
      String ip) {
    CourseNode node = alive(index(courseId), courseId, id);
    checkVersion(node, version);
    ModuleMedia row = media.findByModuleId(id).orElseGet(() -> blankMedia(node));
    String type = mediaType == null ? "NONE" : mediaType;
    boolean hasVideo = "VIDEO_URL".equals(type);
    row.setVideoTitle(hasVideo ? blankToNull(videoTitle) : null);
    row.setDurationSeconds(hasVideo ? durationSeconds : null);
    row.setStartSeconds(hasVideo ? startSeconds : null);
    row.setThumbnailUrl(hasVideo ? VideoUrls.thumbnail(thumbnailUrl) : null);
    row.setCaptionsUrl(hasVideo ? blankToNull(captionsUrl) : null);
    row.setTranscriptNote(hasVideo ? blankToNull(transcriptNote) : null);
    row.setMuxAssetId(null);
    row.setMuxPlaybackId(null);
    row.setMuxStatus(null);
    if ("VIDEO_URL".equals(type)) {
      VideoUrls.Parsed parsed = VideoUrls.parse(videoUrl);
      row.setMediaType("VIDEO_URL");
      row.setSourceUrl(parsed.url());
      row.setProvider(parsed.provider());
      row.setVideoId(parsed.videoId());
      row.setVideoStatus("READY");
    } else if ("IMAGE".equals(type)) {
      row.setMediaType("IMAGE");
      row.setSourceUrl(null);
      row.setProvider(null);
      row.setVideoId(null);
      row.setVideoStatus("PENDING");
      images.deleteByModuleId(id);
      int order = 1;
      if (imageRows != null) {
        for (Map<String, Object> image : imageRows) {
          String alt = image.get("alt") == null ? "" : image.get("alt").toString().trim();
          if (alt.isBlank()) {
            throw new ApiException(400, "Each image needs alt text", "VALIDATION");
          }
          ModuleImage picture = new ModuleImage();
          picture.setModule(node);
          picture.setAltText(alt);
          picture.setCaption(image.get("caption") == null ? null : image.get("caption").toString());
          if (!(image.get("assetId") instanceof Number number)) {
            throw new ApiException(400, "Upload each image before saving", "VALIDATION");
          }
          MediaAsset asset =
              mediaAssets
                  .findById(number.longValue())
                  .orElseThrow(
                      () -> new ApiException(400, "Upload each image before saving", "VALIDATION"));
          picture.setAssetId(asset.getId());
          picture.setImageUrl("/api/media/" + asset.getPublicKey());
          picture.setSortOrder(order++);
          images.save(picture);
        }
      }
    } else {
      row.setMediaType("NONE");
      row.setSourceUrl(null);
      row.setProvider(null);
      row.setVideoId(null);
      row.setVideoStatus("PENDING");
    }
    media.save(row);
    bump(node, actor.id());
    nodes.save(node);
    audit.record(
        actor.id(),
        actor.email(),
        "UPDATE",
        "module-media",
        String.valueOf(id),
        null,
        Map.of("type", row.getMediaType()),
        ip);
    evict();
    return detail(index(courseId), node);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> getContent(Long courseId, Long id) {
    CourseNode node = alive(index(courseId), courseId, id);
    ModuleNoteVersion draft = latest(id);
    ModuleNoteVersion published = publishedNote(id);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("moduleId", id);
    body.put("rowVersion", node.getRowVersion());
    body.put(
        "blocks",
        draft == null || draft.getBlocks() == null ? List.of() : draft.getBlocks());
    body.put("draftVersion", draft == null ? null : draft.getVersion());
    body.put("draftPublished", draft != null && draft.isPublished());
    body.put("publishedVersion", published == null ? null : published.getVersion());
    body.put("savedAt", draft == null ? null : draft.getCreatedAt());
    return body;
  }

  @Transactional
  public Map<String, Object> saveDraft(
      AuthUser actor, Long courseId, Long id, List<JsonNode> raw, Integer version, String ip) {
    CourseNode node = alive(index(courseId), courseId, id);
    checkVersion(node, version);
    List<Map<String, Object>> clean = blocks.validate(raw);
    ModuleNoteVersion draft =
        notes.findByModuleIdOrderByVersionDesc(id).stream()
            .filter(item -> !item.isPublished())
            .findFirst()
            .orElse(null);
    if (draft == null) {
      draft = new ModuleNoteVersion();
      draft.setModule(node);
      draft.setVersion(notes.maxVersion(id) + 1);
      draft.setCreatedBy(actor.id());
      draft.setCreatedAt(Time.now());
      draft.setPublished(false);
    }
    draft.setLabel(null);
    draft.setBlocks(clean);
    notes.save(draft);
    ModuleMedia row = media.findByModuleId(id).orElseGet(() -> blankMedia(node));
    row.setTextStatus("DRAFT");
    media.save(row);
    bump(node, actor.id());
    nodes.save(node);
    audit.record(
        actor.id(),
        actor.email(),
        "DRAFT",
        "module-content",
        String.valueOf(id),
        null,
        Map.of("version", draft.getVersion(), "blocks", clean.size()),
        ip);
    evict();
    return getContent(courseId, id);
  }

  @Transactional
  public Map<String, Object> publishContent(AuthUser actor, Long courseId, Long id, String ip) {
    CourseNode node = alive(index(courseId), courseId, id);
    ModuleNoteVersion draft =
        notes.findByModuleIdOrderByVersionDesc(id).stream()
            .filter(item -> !item.isPublished())
            .findFirst()
            .orElseThrow(
                () ->
                    new ApiException(
                        400, "Save a draft before publishing content", "VALIDATION"));
    draft.setPublished(true);
    notes.save(draft);
    ModuleMedia row = media.findByModuleId(id).orElseGet(() -> blankMedia(node));
    row.setTextStatus("READY");
    media.save(row);
    bump(node, actor.id());
    nodes.save(node);
    audit.record(
        actor.id(),
        actor.email(),
        "PUBLISH",
        "module-content",
        String.valueOf(id),
        null,
        Map.of("version", draft.getVersion()),
        ip);
    evict();
    return getContent(courseId, id);
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> versions(Long courseId, Long id) {
    alive(index(courseId), courseId, id);
    List<Map<String, Object>> rows = new ArrayList<>();
    for (ModuleNoteVersion version : notes.findByModuleIdOrderByVersionDesc(id)) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("version", version.getVersion());
      row.put("label", version.getLabel());
      row.put("published", version.isPublished());
      row.put("createdAt", version.getCreatedAt());
      row.put("blockCount", version.getBlocks() == null ? 0 : version.getBlocks().size());
      rows.add(row);
    }
    return rows;
  }

  @Transactional
  public Map<String, Object> restoreVersion(
      AuthUser actor, Long courseId, Long id, int version, String ip) {
    CourseNode node = alive(index(courseId), courseId, id);
    ModuleNoteVersion source =
        notes
            .findByModuleIdAndVersion(id, version)
            .orElseThrow(() -> new ApiException(404, "That version does not exist", null));
    return saveDraft(
        actor,
        courseId,
        id,
        source.getBlocks().stream()
            .map(objectMapper::valueToTree)
            .map(item -> (JsonNode) item)
            .toList(),
        node.getRowVersion(),
        ip);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> preview(Long courseId, Long id) {
    Index index = index(courseId);
    CourseNode node = alive(index, courseId, id);
    return page(index, node, true, true, null);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> publicTree(String slug, AuthUser viewer) {
    Course course = requirePublishedCourse(slug);
    Index index = index(course.getId());
    Map<String, Object> viewerState = courseAccess.viewerFor(viewer, course);
    boolean hasAccess = Boolean.TRUE.equals(viewerState.get("hasAccess"));
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("course", publicCourse(course));
    boolean comingSoon = "COMING_SOON".equals(course.getSeriesStatus());
    body.put(
        "nodes",
        comingSoon
            ? List.of()
            : publicNodes(course, index, index.roots(), hasAccess, viewer));
    body.put("viewer", viewerState);
    return body;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> byPath(String slug, String path, AuthUser viewer) {
    Course course = requirePublishedCourse(slug);
    Index index = index(course.getId());
    List<String> slugs = new ArrayList<>();
    for (String part : path.split("/")) {
      if (!part.isBlank()) {
        slugs.add(part);
      }
    }
    if (slugs.isEmpty()) {
      throw missing();
    }
    CourseNode cursor = null;
    List<CourseNode> level = index.roots();
    for (String partSlug : slugs) {
      CourseNode found = null;
      for (CourseNode node : level) {
        if (node.getSlug().equals(partSlug) && visible(node)) {
          found = node;
          break;
        }
      }
      if (found == null) {
        throw missing();
      }
      cursor = found;
      level = index.children(cursor.getId());
    }
    boolean hasAccess =
        Boolean.TRUE.equals(courseAccess.viewerFor(viewer, course).get("hasAccess"));
    if (!courseAccess.canViewContent(viewer, course, cursor)) {
      return lockedPage(index, cursor, course, hasAccess, null);
    }
    String gateReason = progress.contentLockReason(viewer, course, cursor);
    if (gateReason != null) {
      return lockedPage(index, cursor, course, hasAccess, gateReason);
    }
    return page(index, cursor, false, hasAccess, viewer);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> linkCheck(Long courseId, Long moduleId) {
    requireCourse(courseId);
    CourseNode node = alive(index(courseId), courseId, moduleId);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("moduleId", node.getId());
    body.put("broken", List.of());
    body.put("checked", 0);
    return body;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> dashboard() {
    List<Map<String, Object>> perCourse = new ArrayList<>();
    long modules = 0;
    long published = 0;
    long drafts = 0;
    List<Map<String, Object>> recent = new ArrayList<>();
    for (Course course : courses.findByDeletedAtIsNullOrderBySortOrderAscIdAsc()) {
      Index index = index(course.getId());
      List<CourseNode> all = index.all();
      long coursePublished =
          all.stream().filter(node -> "PUBLISHED".equals(node.getStatus())).count();
      long courseDrafts = all.stream().filter(node -> "DRAFT".equals(node.getStatus())).count();
      modules += all.size();
      published += coursePublished;
      drafts += courseDrafts;
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("courseId", course.getId());
      row.put("slug", course.getSlug());
      row.put("title", course.getTitle());
      row.put("modules", all.size());
      row.put("published", coursePublished);
      row.put("drafts", courseDrafts);
      perCourse.add(row);
      all.stream()
          .sorted((left, right) -> right.getUpdatedAt().compareTo(left.getUpdatedAt()))
          .limit(4)
          .forEach(
              node -> {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("courseId", course.getId());
                item.put("courseTitle", course.getTitle());
                item.put("id", node.getId());
                item.put("title", node.getTitle());
                item.put(
                    "detail",
                    node.getParent() == null ? "Module" : node.getParent().getTitle());
                item.put("updatedAt", node.getUpdatedAt());
                recent.add(item);
              });
    }
    recent.sort(
        (left, right) ->
            ((LocalDateTime) right.get("updatedAt"))
                .compareTo((LocalDateTime) left.get("updatedAt")));
    List<Map<String, Object>> recentlyEdited =
        recent.size() > 8 ? new ArrayList<>(recent.subList(0, 8)) : recent;
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("modules", modules);
    body.put("published", published);
    body.put("drafts", drafts);
    body.put("courses", perCourse);
    body.put("recentlyEdited", recentlyEdited);
    return body;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> importPreview(Long courseId) {
    Map<String, Object> plan = planImport(courseId);
    plan.remove("items");
    return plan;
  }

  @Transactional
  @CacheEvict(cacheNames = CACHE, allEntries = true)
  public Map<String, Object> importModules(AuthUser actor, Long courseId, String ip) {
    Map<String, Object> plan = planImport(courseId);
    @SuppressWarnings("unchecked")
    List<JsonNode> adding = (List<JsonNode>) plan.get("items");
    Course course = requireCourse(courseId);
    int order =
        (int) index(courseId).roots().stream().mapToInt(CourseNode::getSortOrder).max().orElse(0);
    int imported = 0;
    for (JsonNode item : adding) {
      order++;
      CourseNode node =
          blank(
              actor,
              course,
              null,
              item.path("title").asText("Module"),
              item.path("summary").asText(""));
      node.setSortOrder(order);
      String wanted = item.path("slug").asText("");
      node.setSlug(
          slugs.unique(
              wanted.isBlank() ? node.getTitle() : wanted,
              slug -> taken(node.getCourse().getId(), null, slug, -1L)));
      nodes.save(node);
      media.save(blankMedia(node));
      List<Map<String, Object>> legacy = new ArrayList<>();
      for (JsonNode block : item.path("blocks")) {
        legacy.add(mapLegacy(block));
      }
      if (!legacy.isEmpty()) {
        Map<String, Object> text = new LinkedHashMap<>();
        text.put("type", "text");
        text.put("title", "");
        text.put("hidden", false);
        text.put("blocks", legacy);
        saveDraft(
            actor,
            courseId,
            node.getId(),
            List.of(objectMapper.valueToTree(text)),
            node.getRowVersion(),
            ip);
      }
      imported++;
      quizzes.ensureModuleQuiz(courseId, node.getId());
    }
    audit.record(
        actor.id(),
        actor.email(),
        "IMPORT",
        "module",
        null,
        null,
        Map.of("imported", imported),
        ip);
    evict();
    return Map.of(
        "imported",
        imported,
        "skipped",
        plan.get("skipped"),
        "message",
        "Imported " + imported + " draft modules");
  }

  private Map<String, Object> planImport(Long courseId) {
    requireCourse(courseId);
    JsonNode root = readSeed();
    List<String> titles = new ArrayList<>();
    for (CourseNode node : index(courseId).all()) {
      titles.add(node.getTitle().trim().toLowerCase());
    }
    List<String> added = new ArrayList<>();
    List<String> skipped = new ArrayList<>();
    List<JsonNode> items = new ArrayList<>();
    for (JsonNode item : root) {
      String title = item.path("title").asText("").trim();
      if (title.isBlank() || titles.contains(title.toLowerCase())) {
        skipped.add(title);
      } else {
        added.add(title);
        items.add(item);
        titles.add(title.toLowerCase());
      }
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("added", added);
    body.put("skipped", skipped);
    body.put("items", items);
    return body;
  }

  private JsonNode readSeed() {
    Path path = Path.of(properties.seedModulesPath());
    if (!Files.isRegularFile(path)) {
      throw new ApiException(400, "Module source file was not found", null);
    }
    try {
      JsonNode root = objectMapper.readTree(path.toFile());
      if (!root.isArray()) {
        throw new ApiException(400, "Module source file is invalid", null);
      }
      return root;
    } catch (ApiException exception) {
      throw exception;
    } catch (Exception exception) {
      throw new ApiException(400, "Module source file could not be imported", null);
    }
  }

  private Map<String, Object> mapLegacy(JsonNode block) {
    return switch (block.path("t").asText("")) {
      case "h" -> Map.of("type", "heading", "text", block.path("text").asText(""));
      case "p" -> Map.of("type", "paragraph", "text", block.path("text").asText(""));
      case "list" -> Map.of("type", "list", "items", textItems(block.get("items")));
      case "steps" -> Map.of("type", "steps", "items", textItems(block.get("items")));
      case "callout" ->
          Map.of(
              "type",
              "callout",
              "title",
              block.path("title").asText(""),
              "text",
              block.path("text").asText(""));
      case "eq" ->
          Map.of(
              "type",
              "equation",
              "label",
              block.path("label").asText(""),
              "text",
              block.path("text").asText(""));
      case "table" ->
          Map.of(
              "type",
              "table",
              "head",
              textItems(block.get("head")),
              "rows",
              tableRows(block.get("rows")));
      case "code" ->
          Map.of(
              "type",
              "code",
              "file",
              block.path("file").asText(""),
              "code",
              block.path("code").asText(""));
      case "pending" ->
          Map.of(
              "type",
              "pending",
              "what",
              block.path("what").asText(""),
              "waitingFor",
              block.path("need").asText("course team"));
      default ->
          throw new ApiException(400, "Unsupported block in the source file", "INVALID_BLOCK");
    };
  }

  private List<String> textItems(JsonNode node) {
    List<String> items = new ArrayList<>();
    if (node != null && node.isArray()) {
      node.forEach(item -> items.add(item.asText("")));
    }
    return items;
  }

  private List<List<String>> tableRows(JsonNode node) {
    List<List<String>> rows = new ArrayList<>();
    if (node != null && node.isArray()) {
      for (JsonNode row : node) {
        rows.add(textItems(row));
      }
    }
    return rows;
  }

  private CourseNode copyNode(
      AuthUser actor,
      CourseNode source,
      CourseNode parent,
      Course course,
      boolean includeChildren) {
    CourseNode copy = blank(actor, course, parent, source.getTitle(), source.getSummary());
    copy.setNumberMode(source.getNumberMode());
    copy.setCustomNumber(source.getCustomNumber());
    copy.setEstimatedMinutes(source.getEstimatedMinutes());
    copy.setCoverImageUrl(source.getCoverImageUrl());
    copy.setCoverAlt(source.getCoverAlt());
    Long parentId = parent == null ? null : parent.getId();
    copy.setSlug(
        slugs.unique(
            source.getTitle(), slug -> taken(course.getId(), parentId, slug, -1L)));
    copy.setSortOrder(source.getSortOrder() + 1);
    nodes.save(copy);
    ModuleMedia from = media.findByModuleId(source.getId()).orElse(null);
    ModuleMedia row = blankMedia(copy);
    if (from != null) {
      row.setMediaType(from.getMediaType());
      row.setSourceUrl(from.getSourceUrl());
      row.setProvider(from.getProvider());
      row.setVideoId(from.getVideoId());
      row.setVideoTitle(from.getVideoTitle());
      row.setDurationSeconds(from.getDurationSeconds());
      row.setStartSeconds(from.getStartSeconds());
      row.setThumbnailUrl(from.getThumbnailUrl());
      row.setCaptionsUrl(from.getCaptionsUrl());
      row.setTranscriptNote(from.getTranscriptNote());
      row.setTextStatus(from.getTextStatus());
      row.setVideoStatus(from.getVideoStatus());
      row.setQuizStatus(from.getQuizStatus());
    }
    media.save(row);
    int imageOrder = 1;
    for (ModuleImage image : images.findByModuleIdOrderBySortOrderAscIdAsc(source.getId())) {
      ModuleImage clone = new ModuleImage();
      clone.setModule(copy);
      clone.setAssetId(image.getAssetId());
      clone.setImageUrl(image.getImageUrl());
      clone.setAltText(image.getAltText());
      clone.setCaption(image.getCaption());
      clone.setSortOrder(imageOrder++);
      images.save(clone);
    }
    ModuleNoteVersion live = latest(source.getId());
    if (live != null && live.getBlocks() != null) {
      ModuleNoteVersion draft = new ModuleNoteVersion();
      draft.setModule(copy);
      draft.setVersion(1);
      draft.setBlocks(live.getBlocks());
      draft.setPublished(false);
      draft.setCreatedBy(actor.id());
      draft.setCreatedAt(Time.now());
      notes.save(draft);
    }
    if (includeChildren) {
      int childOrder = 1;
      for (CourseNode child : nodes.findByParentIdOrderBySortOrderAscIdAsc(source.getId())) {
        if (child.getDeletedAt() != null) {
          continue;
        }
        CourseNode copied = copyNode(actor, child, copy, course, true);
        copied.setSortOrder(childOrder++);
        nodes.save(copied);
      }
    }
    if (parent == null) {
      quizzes.ensureModuleQuiz(course.getId(), copy.getId());
    }
    return copy;
  }

  private Map<String, Object> page(
      Index index, CourseNode node, boolean preview, boolean hasAccess, AuthUser viewer) {
    List<CourseNode> order = new ArrayList<>();
    walkVisible(index, index.roots(), order);
    Map<String, Object> previous = null;
    Map<String, Object> next = null;
    for (int i = 0; i < order.size(); i++) {
      if (order.get(i).getId().equals(node.getId())) {
        if (i > 0) {
          previous = link(index, order.get(i - 1));
        }
        if (i + 1 < order.size()) {
          next = link(index, order.get(i + 1));
        }
      }
    }
    List<Map<String, Object>> crumbs = new ArrayList<>();
    for (CourseNode crumb : chain(node)) {
      crumbs.add(link(index, crumb));
    }
    ModuleMedia row = media.findByModuleId(node.getId()).orElse(null);
    List<Map<String, Object>> content =
        preview ? currentBlocks(node.getId()) : publishedBlocks(node.getId());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("breadcrumb", crumbs);
    body.put("module", moduleBody(index, node, row, content, preview));
    Course course = node.getCourse();
    body.put("courseId", course.getId());
    body.put("children", publicNodes(course, index, index.children(node.getId()), hasAccess, viewer));
    body.put("previous", previous);
    body.put("next", next);
    body.put("outline", publicNodes(course, index, index.roots(), hasAccess, viewer));
    return body;
  }

  private Map<String, Object> lockedPage(
      Index index, CourseNode node, Course course, boolean hasAccess, String lockReason) {
    ModuleMedia row = media.findByModuleId(node.getId()).orElse(null);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("breadcrumb", List.of());
    body.put("module", lockedModuleBody(index, node, row, lockReason));
    body.put("courseId", course.getId());
    body.put("children", List.of());
    body.put("previous", null);
    body.put("next", null);
    body.put("outline", publicNodes(course, index, index.roots(), hasAccess, null));
    return body;
  }

  private Map<String, Object> lockedModuleBody(
      Index index, CourseNode node, ModuleMedia row, String lockReason) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", node.getId());
    body.put("number", index.publishedNumber(node.getId()));
    body.put("title", node.getTitle());
    body.put("slug", node.getSlug());
    body.put("summary", node.getSummary());
    body.put("estimatedMinutes", node.getEstimatedMinutes());
    body.put("path", pathOf(node));
    body.put("coverImageUrl", node.getCoverImageUrl());
    body.put("coverAlt", node.getCoverAlt());
    body.put("locked", true);
    if (lockReason != null) {
      body.put("lockReason", lockReason);
    }
    body.put("blocks", List.of());
    body.put("media", Map.of("type", "NONE"));
    return body;
  }

  private Map<String, Object> moduleBody(
      Index index,
      CourseNode node,
      ModuleMedia row,
      List<Map<String, Object>> content,
      boolean preview) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", node.getId());
    body.put("number", index.publishedNumber(node.getId()));
    body.put("title", node.getTitle());
    body.put("slug", node.getSlug());
    body.put("summary", node.getSummary());
    body.put("estimatedMinutes", node.getEstimatedMinutes());
    body.put("path", pathOf(node));
    body.put("coverImageUrl", node.getCoverImageUrl());
    body.put("coverAlt", node.getCoverAlt());
    body.put("blocks", content);
    // Deprecated: prefer blocks. Kept empty for old clients until media tables are dropped.
    body.put("media", Map.of("type", "NONE"));
    return body;
  }

  private List<Map<String, Object>> publicNodes(
      Course course, Index index, List<CourseNode> level, boolean hasAccess, AuthUser viewer) {
    List<Map<String, Object>> rows = new ArrayList<>();
    for (CourseNode node : level) {
      if (!visible(node)) {
        continue;
      }
      boolean freePreview = CourseAccessService.isFreePreview(course, node);
      String gateReason =
          hasAccess || freePreview ? progress.contentLockReason(viewer, course, node) : null;
      boolean locked = (!hasAccess && !freePreview) || gateReason != null;
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("id", node.getId());
      row.put("number", index.publishedNumber(node.getId()));
      row.put("title", node.getTitle());
      row.put("slug", node.getSlug());
      row.put("summary", node.getSummary());
      row.put("estimatedMinutes", node.getEstimatedMinutes());
      row.put("path", pathOf(node));
      row.put("freePreview", freePreview);
      row.put("locked", locked);
      if (gateReason != null) {
        row.put("lockReason", gateReason);
      }
      List<Map<String, Object>> children =
          publicNodes(course, index, index.children(node.getId()), hasAccess, viewer);
      row.put("childCount", children.size());
      row.put("children", children);
      rows.add(row);
    }
    return rows;
  }

  private Map<String, Object> link(Index index, CourseNode node) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", node.getId());
    row.put("title", node.getTitle());
    row.put("number", index.publishedNumber(node.getId()));
    row.put("path", pathOf(node));
    return row;
  }

  private Map<String, Object> detail(Index index, CourseNode node) {
    ModuleMedia row = media.findByModuleId(node.getId()).orElse(null);
    ModuleNoteVersion draft = latest(node.getId());
    ModuleNoteVersion live = publishedNote(node.getId());
    ModuleNoteVersion shown = draft != null && !draft.isPublished() ? draft : live;
    Map<String, Object> body = treeNode(index, node);
    body.put("summary", node.getSummary());
    body.put("estimatedMinutes", node.getEstimatedMinutes());
    body.put("coverImageUrl", node.getCoverImageUrl());
    body.put("coverAlt", node.getCoverAlt());
    body.put("updatedAt", node.getUpdatedAt());
    body.put("path", pathOf(node));
    body.put("createdAt", node.getCreatedAt());
    body.put("createdByName", personName(node.getCreatedBy()));
    body.put("updatedByName", personName(node.getUpdatedBy()));
    body.put("rowVersion", node.getRowVersion());
    body.put("descendantCount", descendants(index, node.getId()).size());
    List<Map<String, Object>> crumbs = new ArrayList<>();
    for (CourseNode crumb : chain(node)) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("id", crumb.getId());
      item.put("title", crumb.getTitle());
      item.put("number", index.label(crumb.getId()));
      item.put("publicNumber", index.publishedNumber(crumb.getId()));
      crumbs.add(item);
    }
    body.put("breadcrumb", crumbs);
    Map<String, Object> mediaBody = new LinkedHashMap<>();
    mediaBody.put("type", row == null ? "NONE" : row.getMediaType());
    mediaBody.put("videoUrl", row == null ? null : row.getSourceUrl());
    mediaBody.put("provider", row == null ? null : row.getProvider());
    mediaBody.put("videoId", row == null ? null : row.getVideoId());
    mediaBody.put("videoTitle", row == null ? null : row.getVideoTitle());
    mediaBody.put("durationSeconds", row == null ? null : row.getDurationSeconds());
    mediaBody.put("startSeconds", row == null ? null : row.getStartSeconds());
    mediaBody.put("transcriptNote", row == null ? null : row.getTranscriptNote());
    mediaBody.put("thumbnailUrl", row == null ? null : row.getThumbnailUrl());
    mediaBody.put("captionsUrl", row == null ? null : row.getCaptionsUrl());
    List<Map<String, Object>> gallery = new ArrayList<>();
    for (ModuleImage image : images.findByModuleIdOrderBySortOrderAscIdAsc(node.getId())) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("assetId", image.getAssetId());
      item.put("url", image.getImageUrl());
      item.put("alt", image.getAltText());
      item.put("caption", image.getCaption());
      gallery.add(item);
    }
    mediaBody.put("images", gallery);
    body.put("media", mediaBody);
    body.put("blocks", shown == null || shown.getBlocks() == null ? List.of() : shown.getBlocks());
    body.put("draftVersion", draft != null && !draft.isPublished() ? draft.getVersion() : null);
    body.put("liveVersion", live == null ? null : live.getVersion());
    body.put(
        "children",
        index.children(node.getId()).stream().map(child -> treeNode(index, child)).toList());
    return body;
  }

  private Map<String, Object> treeNode(Index index, CourseNode node) {
    ModuleMedia row = media.findByModuleId(node.getId()).orElse(null);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", node.getId());
    body.put("parentId", node.getParent() == null ? null : node.getParent().getId());
    body.put("title", node.getTitle());
    body.put("slug", node.getSlug());
    body.put("status", node.getStatus());
    body.put("numberMode", node.getNumberMode());
    body.put("customNumber", node.getCustomNumber());
    body.put("number", index.label(node.getId()));
    body.put("publicNumber", index.publishedNumber(node.getId()));
    body.put("rowVersion", node.getRowVersion());
    body.put("mediaType", row == null ? "NONE" : row.getMediaType());
    body.put("hasNotes", publishedNote(node.getId()) != null || latest(node.getId()) != null);
    body.put("childCount", index.children(node.getId()).size());
    body.put(
        "children",
        index.children(node.getId()).stream().map(child -> treeNode(index, child)).toList());
    return body;
  }

  private Map<String, Object> deletedRow(Index index, CourseNode node) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", node.getId());
    row.put("title", node.getTitle());
    row.put("deletedAt", node.getDeletedAt());
    row.put("childCount", deletedDescendants(node).size());
    return row;
  }

  private List<CourseNode> deletedDescendants(CourseNode node) {
    List<CourseNode> into = new ArrayList<>();
    for (CourseNode child : nodes.findByParentIdOrderBySortOrderAscIdAsc(node.getId())) {
      into.add(child);
      into.addAll(deletedDescendants(child));
    }
    return into;
  }

  private void applyNumber(CourseNode node, String numberMode, String customNumber) {
    if ("CUSTOM".equals(numberMode)) {
      String label = customNumber == null ? "" : customNumber.trim();
      if (!CUSTOM_NUMBER.matcher(label).matches()) {
        throw new ApiException(
            400, "Custom number must be a short label such as 1.2, A, or Intro", "VALIDATION");
      }
      node.setNumberMode("CUSTOM");
      node.setCustomNumber(label);
      return;
    }
    node.setNumberMode("AUTO");
    node.setCustomNumber(null);
  }

  private List<Map<String, Object>> currentBlocks(Long id) {
    ModuleNoteVersion draft = latest(id);
    if (draft != null && !draft.isPublished()) {
      return draft.getBlocks() == null ? List.of() : draft.getBlocks();
    }
    return publishedBlocks(id);
  }

  private List<Map<String, Object>> publishedBlocks(Long id) {
    ModuleNoteVersion live = publishedNote(id);
    if (live == null || live.getBlocks() == null) {
      return List.of();
    }
    return publicBlocks(live.getBlocks());
  }

  /** Hidden blocks stay admin-only; coming soon never leaks internal notes. */
  private List<Map<String, Object>> publicBlocks(List<Map<String, Object>> blocks) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (Map<String, Object> block : blocks) {
      if (Boolean.TRUE.equals(block.get("hidden"))) {
        continue;
      }
      String type = String.valueOf(block.get("type"));
      if ("comingSoon".equals(type) || "pending".equals(type)) {
        Map<String, Object> soon = new LinkedHashMap<>();
        soon.put("id", block.get("id"));
        soon.put("type", "comingSoon");
        soon.put("title", block.getOrDefault("title", ""));
        out.add(soon);
        continue;
      }
      if ("image".equals(type)) {
        out.add(resolveImageBlock(block));
        continue;
      }
      if ("videoUpload".equals(type)) {
        out.add(resolveVideoUpload(block));
        continue;
      }
      if ("file".equals(type)) {
        out.add(resolveFileBlock(block));
        continue;
      }
      if ("text".equals(type)) {
        Map<String, Object> text = new LinkedHashMap<>(block);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sub = (List<Map<String, Object>>) block.get("blocks");
        if (sub != null) {
          List<Map<String, Object>> cleaned = new ArrayList<>();
          for (Map<String, Object> child : sub) {
            if ("pending".equals(child.get("type"))) {
              cleaned.add(Map.of("type", "comingSoon"));
            } else {
              cleaned.add(child);
            }
          }
          text.put("blocks", cleaned);
        }
        out.add(text);
        continue;
      }
      out.add(block);
    }
    return out;
  }

  private Map<String, Object> resolveImageBlock(Map<String, Object> block) {
    Map<String, Object> out = new LinkedHashMap<>(block);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> images = (List<Map<String, Object>>) block.get("images");
    if (images == null) {
      return out;
    }
    List<Map<String, Object>> resolved = new ArrayList<>();
    for (Map<String, Object> image : images) {
      Map<String, Object> row = new LinkedHashMap<>(image);
      Object key = image.get("key");
      if (key instanceof String publicKey && !publicKey.isBlank()) {
        row.put("url", "/api/media/" + publicKey);
        mediaAssets
            .findByPublicKey(publicKey)
            .ifPresent(
                asset -> {
                  List<Map<String, String>> srcset = new ArrayList<>();
                  for (var variant : mediaAssets.findByParentId(asset.getId())) {
                    srcset.add(
                        Map.of(
                            "url",
                            "/api/media/" + variant.getPublicKey(),
                            "width",
                            String.valueOf(variant.getWidth() == null ? 0 : variant.getWidth())));
                  }
                  if (!srcset.isEmpty()) {
                    row.put("srcset", srcset);
                  }
                });
      }
      resolved.add(row);
    }
    out.put("images", resolved);
    return out;
  }

  private Map<String, Object> resolveVideoUpload(Map<String, Object> block) {
    Map<String, Object> out = new LinkedHashMap<>(block);
    Object key = block.get("mediaKey");
    if (key instanceof String mediaKey) {
      out.put("playbackUrl", "/api/media/" + mediaKey + "/stream");
      out.put("playback", "/api/media/" + mediaKey + "/playback");
    }
    Object poster = block.get("posterKey");
    if (poster instanceof String posterKey && !posterKey.isBlank()) {
      out.put("posterUrl", "/api/media/" + posterKey);
    }
    Object captions = block.get("captionsKey");
    if (captions instanceof String captionsKey && !captionsKey.isBlank()) {
      out.put("captionsUrl", "/api/media/" + captionsKey);
    }
    return out;
  }

  private Map<String, Object> resolveFileBlock(Map<String, Object> block) {
    Map<String, Object> out = new LinkedHashMap<>(block);
    Object key = block.get("mediaKey");
    if (key instanceof String mediaKey) {
      out.put("downloadUrl", "/api/media/" + mediaKey);
      mediaAssets
          .findByPublicKey(mediaKey)
          .ifPresent(
              asset -> {
                out.put("sizeBytes", asset.getSizeBytes());
                out.put("contentType", asset.getContentType());
                if (out.get("displayName") == null || String.valueOf(out.get("displayName")).isBlank()) {
                  out.put("displayName", asset.getDisplayName());
                }
              });
    }
    return out;
  }

  private ModuleNoteVersion latest(Long id) {
    return notes.findByModuleIdOrderByVersionDesc(id).stream().findFirst().orElse(null);
  }

  private ModuleNoteVersion publishedNote(Long id) {
    return notes.findByModuleIdOrderByVersionDesc(id).stream()
        .filter(ModuleNoteVersion::isPublished)
        .findFirst()
        .orElse(null);
  }

  private void softDelete(CourseNode node, LocalDateTime when, Long actorId) {
    node.setDeletedAt(when);
    bump(node, actorId);
    nodes.save(node);
    for (CourseNode child : nodes.findByParentIdOrderBySortOrderAscIdAsc(node.getId())) {
      if (child.getDeletedAt() == null) {
        softDelete(child, when, actorId);
      }
    }
  }

  private void restoreTree(CourseNode node, Long actorId) {
    node.setDeletedAt(null);
    bump(node, actorId);
    nodes.save(node);
    for (CourseNode child : nodes.findByParentIdOrderBySortOrderAscIdAsc(node.getId())) {
      if (child.getDeletedAt() != null) {
        restoreTree(child, actorId);
      }
    }
  }

  private void purge(CourseNode node) {
    for (CourseNode child : nodes.findByParentIdOrderBySortOrderAscIdAsc(node.getId())) {
      purge(child);
    }
    images.deleteByModuleId(node.getId());
    media.deleteByModuleId(node.getId());
    notes.deleteByModuleId(node.getId());
    nodes.delete(node);
  }

  private void setStatus(CourseNode node, String status, Long actorId) {
    node.setStatus(status);
    bump(node, actorId);
    nodes.save(node);
  }

  private CourseNode blank(
      AuthUser actor, Course course, CourseNode parent, String title, String summary) {
    LocalDateTime now = Time.now();
    CourseNode node = new CourseNode();
    node.setCourse(course);
    node.setParent(parent);
    node.setNumberMode("AUTO");
    node.setTitle(title.trim());
    node.setSummary(summary == null ? "" : summary.trim());
    node.setStatus("DRAFT");
    node.setRowVersion(0);
    node.setCreatedBy(actor.id());
    node.setUpdatedBy(actor.id());
    node.setCreatedAt(now);
    node.setUpdatedAt(now);
    return node;
  }

  private String personName(Long userId) {
    return userId == null ? null : users.findById(userId).map(User::getName).orElse(null);
  }

  private ModuleMedia blankMedia(CourseNode node) {
    ModuleMedia row = new ModuleMedia();
    row.setModule(node);
    row.setMediaType("NONE");
    row.setTextStatus("DRAFT");
    row.setVideoStatus("PENDING");
    row.setQuizStatus("PENDING");
    return row;
  }

  private void bump(CourseNode node, Long actorId) {
    node.setUpdatedBy(actorId);
    node.setUpdatedAt(Time.now());
    node.setRowVersion(node.getRowVersion() + 1);
  }

  private void checkVersion(CourseNode node, Integer version) {
    if (version == null || version != node.getRowVersion()) {
      throw new ApiException(409, "This was changed by someone else, reload?", "CONFLICT");
    }
  }

  private boolean taken(Long courseId, Long parentId, String slug, Long excludeId) {
    return nodes.slugTaken(courseId, parentId, slug, excludeId);
  }

  private List<CourseNode> siblingsOf(Long courseId, CourseNode parent) {
    Index index = index(courseId);
    return parent == null ? index.roots() : index.children(parent.getId());
  }

  private List<CourseNode> descendants(Index index, Long id) {
    List<CourseNode> into = new ArrayList<>();
    for (CourseNode child : index.children(id)) {
      into.add(child);
      into.addAll(descendants(index, child.getId()));
    }
    return into;
  }

  private boolean contains(Index index, Long ancestorId, Long id) {
    CourseNode cursor = index.byId(id);
    while (cursor != null) {
      if (cursor.getId().equals(ancestorId)) {
        return true;
      }
      cursor = cursor.getParent();
    }
    return false;
  }

  private boolean visible(CourseNode node) {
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

  private void walkVisible(Index index, List<CourseNode> level, List<CourseNode> into) {
    for (CourseNode node : level) {
      if (!visible(node)) {
        continue;
      }
      into.add(node);
      walkVisible(index, index.children(node.getId()), into);
    }
  }

  private List<String> pathOf(CourseNode node) {
    List<String> path = new ArrayList<>();
    for (CourseNode crumb : chain(node)) {
      path.add(crumb.getSlug());
    }
    return path;
  }

  private List<CourseNode> chain(CourseNode node) {
    List<CourseNode> chain = new ArrayList<>();
    CourseNode cursor = node;
    while (cursor != null) {
      chain.add(0, cursor);
      cursor = cursor.getParent();
    }
    return chain;
  }

  private Index index(Long courseId) {
    return Index.of(nodes.findByCourseIdOrderBySortOrderAscIdAsc(courseId));
  }

  private CourseNode alive(Index index, Long courseId, Long id) {
    CourseNode node = index.byId(id);
    if (node == null) {
      throw missing();
    }
    ensureCourseScope(node, courseId);
    return node;
  }

  private Course requireCourse(Long courseId) {
    return courses
        .findById(courseId)
        .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
  }

  private Course requirePublishedCourse(String slug) {
    return courses
        .findBySlugAndDeletedAtIsNull(slug)
        .filter(course -> "PUBLISHED".equals(course.getStatus()))
        .orElseThrow(this::missing);
  }

  private void ensureCourseScope(CourseNode node, Long courseId) {
    if (!node.getCourse().getId().equals(courseId)) {
      throw missing();
    }
  }

  private Map<String, Object> publicCourse(Course course) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", course.getId());
    body.put("slug", course.getSlug());
    body.put("title", course.getTitle());
    body.put("subtitle", course.getSubtitle());
    body.put("description", course.getDescription());
    body.put("level", course.getLevel());
    body.put("estimatedHours", course.getEstimatedHours());
    body.put("productTag", course.getProductTag());
    body.put(
        "moduleCount",
        nodes.countByCourseIdAndStatusAndDeletedAtIsNull(course.getId(), "PUBLISHED"));
    if (course.getCoverMediaId() != null) {
      mediaAssets
          .findById(course.getCoverMediaId())
          .ifPresent(
              asset -> body.put("coverImageUrl", "/api/media/" + asset.getPublicKey()));
    }
    putMediaUrl(body, "heroImageUrl", course.getHeroMediaId());
    putMediaUrl(body, "heroVideoUrl", course.getHeroVideoMediaId());
    putMediaUrl(body, "overviewMediaUrl", course.getOverviewMediaId());
    body.put("introVideo", introVideoPublic(course));
    pageFields.putOnMap(body, course, courses);
    return body;
  }

  private void putMediaUrl(Map<String, Object> body, String key, Long mediaId) {
    if (mediaId == null) {
      return;
    }
    mediaAssets
        .findById(mediaId)
        .ifPresent(asset -> body.put(key, "/api/media/" + asset.getPublicKey()));
  }

  private Map<String, Object> introVideoPublic(Course course) {
    String type =
        course.getIntroVideoType() == null ? "NONE" : course.getIntroVideoType();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("type", type);
    if ("NONE".equals(type)) {
      return body;
    }
    body.put("title", course.getIntroVideoTitle());
    body.put("durationSeconds", course.getIntroVideoDurationSeconds());
    if (course.getIntroVideoPosterMediaId() != null) {
      mediaAssets
          .findById(course.getIntroVideoPosterMediaId())
          .ifPresent(
              asset -> {
                body.put("posterUrl", "/api/media/" + asset.getPublicKey());
                body.put("posterKey", asset.getPublicKey());
              });
    }
    if ("LINK".equals(type) && course.getIntroVideoUrl() != null) {
      VideoUrls.Parsed parsed = VideoUrls.parse(course.getIntroVideoUrl());
      body.put("provider", parsed.provider());
      body.put("videoId", parsed.videoId());
      body.put("url", parsed.url());
    } else if ("UPLOAD".equals(type) && course.getIntroVideoMediaId() != null) {
      mediaAssets
          .findById(course.getIntroVideoMediaId())
          .ifPresent(
              asset -> {
                body.put("provider", "MP4");
                body.put("mediaKey", asset.getPublicKey());
                body.put("url", "/api/media/" + asset.getPublicKey() + "/stream");
              });
    }
    return body;
  }

  private Map<String, Object> snap(CourseNode node) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("title", node.getTitle());
    row.put("slug", node.getSlug());
    row.put("status", node.getStatus());
    row.put("numberMode", node.getNumberMode());
    row.put("customNumber", node.getCustomNumber());
    return row;
  }

  private ApiException missing() {
    return new ApiException(404, "That page does not exist", null);
  }

  private void evict() {
    Cache cache = cacheManager.getCache(CACHE);
    if (cache != null) {
      cache.clear();
    }
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static final class Index {
    private final Map<Long, CourseNode> byId = new LinkedHashMap<>();
    private final Map<Long, List<CourseNode>> children = new LinkedHashMap<>();
    private final List<CourseNode> roots = new ArrayList<>();
    private final List<CourseNode> deletedRoots = new ArrayList<>();
    private final Map<Long, String> published = new LinkedHashMap<>();
    private final Map<Long, String> labels = new LinkedHashMap<>();
    private final List<Map<String, Object>> warnings = new ArrayList<>();

    static Index of(List<CourseNode> rows) {
      Index index = new Index();
      for (CourseNode node : rows) {
        index.byId.put(node.getId(), node);
      }
      for (CourseNode node : rows) {
        if (node.getDeletedAt() != null) {
          CourseNode parent = node.getParent();
          if (parent == null || parent.getDeletedAt() == null) {
            index.deletedRoots.add(node);
          }
          continue;
        }
        if (node.getParent() == null) {
          index.roots.add(node);
        } else {
          index
              .children
              .computeIfAbsent(node.getParent().getId(), key -> new ArrayList<>())
              .add(node);
        }
      }
      index.number(index.roots, null, null, true);
      index.warn();
      return index;
    }

    /** Admin numbers follow sort order. Public numbers count only visible siblings. */
    private void number(
        List<CourseNode> siblings, String adminParent, String publicParent, boolean parentVisible) {
      int adminSequence = 0;
      int publicSequence = 0;
      for (CourseNode node : siblings) {
        adminSequence++;
        String place = positional(adminParent, adminSequence);
        labels.put(node.getId(), display(node, place));
        boolean visible = parentVisible && "PUBLISHED".equals(node.getStatus());
        String publicPlace = null;
        if (visible) {
          publicSequence++;
          publicPlace = positional(publicParent, publicSequence);
          published.put(node.getId(), display(node, publicPlace));
        }
        number(children(node.getId()), place, publicPlace, visible);
      }
    }

    private static String positional(String parentNumber, int sequence) {
      String own = String.valueOf(sequence);
      return parentNumber == null ? own : parentNumber + "." + own;
    }

    private static String display(CourseNode node, String place) {
      if ("CUSTOM".equals(node.getNumberMode())
          && node.getCustomNumber() != null
          && !node.getCustomNumber().isBlank()) {
        return node.getCustomNumber().trim();
      }
      return place;
    }

    private void warn() {
      Map<String, List<String>> seen = new LinkedHashMap<>();
      for (CourseNode node : byId.values()) {
        if (node.getDeletedAt() != null) {
          continue;
        }
        String value = labels.get(node.getId());
        if (value == null) {
          continue;
        }
        seen.computeIfAbsent(value, key -> new ArrayList<>()).add(node.getTitle());
      }
      seen.forEach(
          (number, titles) -> {
            if (titles.size() > 1) {
              warnings.add(Map.of("number", number, "titles", titles));
            }
          });
    }

    CourseNode byId(Long id) {
      CourseNode node = byId.get(id);
      return node == null || node.getDeletedAt() != null ? null : node;
    }

    List<CourseNode> roots() {
      return roots;
    }

    List<CourseNode> children(Long id) {
      return children.getOrDefault(id, List.of());
    }

    List<CourseNode> all() {
      List<CourseNode> all = new ArrayList<>(roots);
      for (List<CourseNode> nested : children.values()) {
        all.addAll(nested);
      }
      return all;
    }

    List<CourseNode> deletedRoots() {
      return deletedRoots;
    }

    String publishedNumber(Long id) {
      return published.get(id);
    }

    String label(Long id) {
      return labels.getOrDefault(id, "");
    }

    List<Map<String, Object>> warnings() {
      return warnings;
    }
  }
}
