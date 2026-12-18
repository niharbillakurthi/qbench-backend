package com.qbitforce.learning.access;

import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.college.Licence;
import com.qbitforce.learning.college.LicenceRepository;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.Course;
import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.media.MediaAssetRepository;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.students.StudentAccessEvents;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CourseAccessService {

  private final CourseAccessRepository access;
  private final CourseRepository courses;
  private final UserRepository users;
  private final MediaAssetRepository mediaAssets;
  private final AuditService audit;
  private final AccessGrantCache grantCache;
  private final StudentAccessEvents studentEvents;
  private final LicenceRepository licences;

  public CourseAccessService(
      CourseAccessRepository access,
      CourseRepository courses,
      UserRepository users,
      MediaAssetRepository mediaAssets,
      AuditService audit,
      AccessGrantCache grantCache,
      StudentAccessEvents studentEvents,
      LicenceRepository licences) {
    this.access = access;
    this.courses = courses;
    this.users = users;
    this.mediaAssets = mediaAssets;
    this.audit = audit;
    this.grantCache = grantCache;
    this.studentEvents = studentEvents;
    this.licences = licences;
  }

  @Transactional(readOnly = true)
  public boolean hasActiveAccess(Long userId, Long courseId) {
    if (userId == null || courseId == null) {
      return false;
    }
    Boolean cached = grantCache.get(userId, courseId);
    if (cached != null) {
      return cached;
    }
    LocalDateTime now = Time.now();
    boolean active = access.hasActiveAccess(userId, courseId, now);
    if (active) {
      active = activeConsideringLicence(userId, courseId, now);
    }
    grantCache.put(userId, courseId, active);
    return active;
  }

  private boolean activeConsideringLicence(Long userId, Long courseId, LocalDateTime now) {
    for (CourseAccess row : access.findActiveGrants(userId, courseId, now)) {
      Licence licence = row.getLicence();
      if (licence == null) {
        return true;
      }
      if (!"ACTIVE".equals(licence.getStatus())) {
        return false;
      }
      if (licence.getExpiresAt() != null && !licence.getExpiresAt().isAfter(now)) {
        if ("ACTIVE".equals(licence.getStatus())) {
          licence.setStatus("EXPIRED");
          licences.save(licence);
        }
        return false;
      }
      return true;
    }
    return false;
  }

  /** CTA state for the public course page — always computed server-side. */
  @Transactional(readOnly = true)
  public Map<String, Object> viewerFor(AuthUser viewer, Course course) {
    Map<String, Object> body = new LinkedHashMap<>();
    boolean loggedIn = viewer != null;
    boolean admin =
        viewer != null && (viewer.hasRole("SUPER_ADMIN") || viewer.hasRole("ADMIN"));
    body.put("loggedIn", loggedIn);
    body.put("isAdmin", admin);
    if (!loggedIn) {
      body.put("hasAccess", false);
      body.put("accessUntil", null);
      body.put("expired", false);
      return body;
    }
    if (admin) {
      body.put("hasAccess", true);
      body.put("accessUntil", null);
      body.put("expired", false);
      return body;
    }
    LocalDateTime now = Time.now();
    boolean active = hasActiveAccess(viewer.id(), course.getId());
    List<CourseAccess> grants =
        access.findByUser_IdAndCourse_IdOrderByCreatedAtDesc(viewer.id(), course.getId());
    CourseAccess latest =
        grants.stream().filter(row -> row.getRevokedAt() == null).findFirst().orElse(null);
    boolean expired =
        !active
            && latest != null
            && latest.getExpiresAt() != null
            && !latest.getExpiresAt().isAfter(now);
    body.put("hasAccess", active);
    body.put("accessUntil", latest == null ? null : latest.getExpiresAt());
    body.put("expired", expired);
    return body;
  }

  @Transactional(readOnly = true)
  public boolean canViewContent(AuthUser viewer, Course course, CourseNode node) {
    if (viewer != null && (viewer.hasRole("SUPER_ADMIN") || viewer.hasRole("ADMIN"))) {
      return true;
    }
    if (isFreePreview(course, node)) {
      return true;
    }
    return viewer != null && hasActiveAccess(viewer.id(), course.getId());
  }

  public static boolean isFreePreview(Course course, CourseNode node) {
    Long previewId = course.getFreePreviewModuleId();
    if (previewId == null || node == null) {
      return false;
    }
    CourseNode cursor = node;
    while (cursor != null) {
      if (cursor.getId().equals(previewId)) {
        return true;
      }
      cursor = cursor.getParent();
    }
    return false;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> listActiveForStudent(Long userId) {
    LocalDateTime now = Time.now();
  return access.findActiveForUser(userId, now).stream().map(this::studentRow).toList();
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> grantsForUser(Long userId) {
    return access.findByUser_IdOrderByCreatedAtDesc(userId).stream().map(this::adminRow).toList();
  }

  @Transactional
  public Map<String, Object> grant(
      AuthUser actor,
      Long userId,
      Long courseId,
      String source,
      Integer days,
      String note,
      String ip) {
    return grant(actor, userId, courseId, source, days, note, null, ip);
  }

  @Transactional
  public Map<String, Object> grant(
      AuthUser actor,
      Long userId,
      Long courseId,
      String source,
      Integer days,
      String note,
      Long licenceId,
      String ip) {
    User user =
        users
            .findById(userId)
            .orElseThrow(() -> new ApiException(404, "That student does not exist", null));
    Course course =
        courses
            .findById(courseId)
            .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
    if (course.getDeletedAt() != null) {
      throw new ApiException(400, "That course is not available", null);
    }
    LocalDateTime now = Time.now();
    Licence licence = null;
    if (licenceId != null) {
      licence =
          licences
              .findById(licenceId)
              .orElseThrow(() -> new ApiException(404, "That licence does not exist", null));
    }
    LocalDateTime expiresAt = days == null || days <= 0 ? null : now.plusDays(days);
    if ("COLLEGE".equals(source) && licence != null) {
      expiresAt = licence.getExpiresAt();
    }
    CourseAccess row =
        access.findByUser_IdAndCourse_IdOrderByCreatedAtDesc(userId, courseId).stream()
            .filter(existing -> existing.getRevokedAt() == null)
            .findFirst()
            .orElseGet(CourseAccess::new);
    boolean created = row.getId() == null;
    row.setUser(user);
    row.setCourse(course);
    row.setSource(source == null ? "MANUAL" : source);
    row.setLicence(licence);
    if (created || row.getStartsAt() == null || row.getStartsAt().isAfter(now)) {
      row.setStartsAt(now);
    }
    row.setExpiresAt(expiresAt);
    row.setGrantedBy(users.getReferenceById(actor.id()));
    if (note != null && !note.isBlank()) {
      row.setNote(note.trim());
    }
    access.save(row);
    grantCache.clear(userId, courseId);
    studentEvents.publishAccessChanged(userId, courseId);
    audit.record(
        actor.id(),
        actor.email(),
        created ? "GRANT_ACCESS" : "EXTEND_ACCESS",
        "course_access",
        String.valueOf(row.getId()),
        null,
        Map.of("userId", userId, "courseId", courseId, "expiresAt", String.valueOf(expiresAt)),
        ip);
    return adminRow(row);
  }

  @Transactional
  public Map<String, Object> extend(
      AuthUser actor, Long accessId, int days, String ip) {
    CourseAccess row =
        access
            .findById(accessId)
            .orElseThrow(() -> new ApiException(404, "That grant does not exist", null));
    if (row.getRevokedAt() != null) {
      throw new ApiException(400, "That grant is revoked", null);
    }
    LocalDateTime now = Time.now();
    LocalDateTime base =
        row.getExpiresAt() == null || row.getExpiresAt().isBefore(now)
            ? now
            : row.getExpiresAt();
    row.setExpiresAt(base.plusDays(days));
    access.save(row);
    Long userId = row.getUser().getId();
    Long courseId = row.getCourse().getId();
    grantCache.clear(userId, courseId);
    studentEvents.publishAccessChanged(userId, courseId);
    audit.record(
        actor.id(),
        actor.email(),
        "EXTEND_ACCESS",
        "course_access",
        String.valueOf(accessId),
        null,
        Map.of("expiresAt", row.getExpiresAt().toString()),
        ip);
    return adminRow(row);
  }

  @Transactional
  public Map<String, Object> revoke(AuthUser actor, Long accessId, String ip) {
    CourseAccess row =
        access
            .findById(accessId)
            .orElseThrow(() -> new ApiException(404, "That grant does not exist", null));
    if (row.getRevokedAt() != null) {
      return adminRow(row);
    }
    Long userId = row.getUser().getId();
    Long courseId = row.getCourse().getId();
    row.setRevokedAt(Time.now());
    access.save(row);
    grantCache.clear(userId, courseId);
    studentEvents.publishAccessChanged(userId, courseId);
    audit.record(
        actor.id(),
        actor.email(),
        "REVOKE_ACCESS",
        "course_access",
        String.valueOf(accessId),
        null,
        Map.of(),
        ip);
    return adminRow(row);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> accessSnapshot(Long userId, String courseSlug) {
    Course course =
        courses
            .findBySlug(courseSlug)
            .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
    boolean active = hasActiveAccess(userId, course.getId());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("courseId", course.getId());
    body.put("slug", course.getSlug());
    body.put("hasAccess", active);
    return body;
  }

  /** Revokes every active grant for the user on the course. Returns how many were revoked. */
  @Transactional
  public int revokeActiveForUserAndCourse(AuthUser actor, Long userId, Long courseId, String ip) {
    int revoked = 0;
    for (CourseAccess row : access.findByUser_IdAndCourse_IdOrderByCreatedAtDesc(userId, courseId)) {
      if (row.getRevokedAt() == null) {
        revoke(actor, row.getId(), ip);
        revoked++;
      }
    }
    return revoked;
  }

  @Transactional(readOnly = true)
  public boolean nodeReferencesCourse(CourseNode node, Long courseId) {
    return node.getCourse() != null && node.getCourse().getId().equals(courseId);
  }

  private Map<String, Object> studentRow(CourseAccess row) {
    Course course = row.getCourse();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", course.getId());
    body.put("courseId", course.getId());
    body.put("slug", course.getSlug());
    body.put("title", course.getTitle());
    body.put("subtitle", course.getSubtitle());
    body.put("description", course.getDescription());
    body.put("level", course.getLevel());
    if (course.getCoverMediaId() != null) {
      mediaAssets
          .findById(course.getCoverMediaId())
          .ifPresent(asset -> body.put("coverImageUrl", "/api/media/" + asset.getPublicKey()));
    }
    body.put("expiresAt", row.getExpiresAt());
    body.put("startsAt", row.getStartsAt());
    return body;
  }

  private Map<String, Object> adminRow(CourseAccess row) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", row.getId());
    body.put("courseId", row.getCourse().getId());
    body.put("courseTitle", row.getCourse().getTitle());
    body.put("source", row.getSource());
    body.put("startsAt", row.getStartsAt());
    body.put("expiresAt", row.getExpiresAt());
    body.put("revokedAt", row.getRevokedAt());
    body.put("note", row.getNote());
    body.put("createdAt", row.getCreatedAt());
    body.put("active", isActive(row, Time.now()));
    return body;
  }

  private static boolean isActive(CourseAccess row, LocalDateTime now) {
    return row.getRevokedAt() == null
        && !row.getStartsAt().isAfter(now)
        && (row.getExpiresAt() == null || row.getExpiresAt().isAfter(now));
  }
}