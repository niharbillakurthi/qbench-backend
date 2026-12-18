package com.qbitforce.learning.feedback;

import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.Course;
import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.progress.ProgressService;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.RateLimiterService;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Student side: one editable answer per lesson and one editable rating per module. */
@Service
public class FeedbackService {

  public static final List<String> REASONS =
      List.of("TOO_FAST", "VIDEO_UNCLEAR", "NOTES_CONFUSING", "TOO_DIFFICULT", "OTHER");
  public static final int MAX_COMMENT = 500;

  // shortcut: catches plain links (scheme, www., common TLDs); disguised ones such as "a dot com"
  // pass, which is fine because comments are only ever rendered as text.
  private static final Pattern LINK =
      Pattern.compile(
          "(?i)(?:\\b(?:https?|ftp|mailto|javascript|data|vbscript):|://|\\bwww\\."
              + "|\\b[a-z0-9-]+\\.(?:com|net|org|io|info|biz|xyz|app|dev|edu|gov)\\b)");
  private static final Pattern TAGS = Pattern.compile("<[^>]*>");
  private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\n]]");

  private final LessonFeedbackRepository lessonFeedback;
  private final ModuleRatingRepository ratings;
  private final CourseNodeRepository nodes;
  private final CourseAccessService access;
  private final ProgressService progress;
  private final RateLimiterService rateLimiter;

  public FeedbackService(
      LessonFeedbackRepository lessonFeedback,
      ModuleRatingRepository ratings,
      CourseNodeRepository nodes,
      CourseAccessService access,
      ProgressService progress,
      RateLimiterService rateLimiter) {
    this.lessonFeedback = lessonFeedback;
    this.ratings = ratings;
    this.nodes = nodes;
    this.access = access;
    this.progress = progress;
    this.rateLimiter = rateLimiter;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> getLessonFeedback(AuthUser user, Long moduleId) {
    requireStudent(user);
    CourseNode node = requireLesson(user, moduleId, false);
    return lessonFeedback
        .findByUserIdAndModuleId(user.id(), node.getId())
        .map(this::lessonBody)
        .orElseGet(FeedbackService::notSubmitted);
  }

  // shortcut: two first-time writes racing on one (student, lesson) hit the unique key and the
  // loser gets a 500; the student's retry then updates the winner's row.
  @Transactional
  public Map<String, Object> putLessonFeedback(
      AuthUser user, Long moduleId, boolean understood, List<String> reasons, String comment) {
    requireStudent(user);
    CourseNode node = requireLesson(user, moduleId, true);
    List<String> cleanReasons = cleanReasons(reasons, understood);
    String cleanComment = cleanComment(comment);
    LocalDateTime now = Time.now();
    LessonFeedback row =
        lessonFeedback
            .findByUserIdAndModuleId(user.id(), node.getId())
            .orElseGet(
                () -> {
                  LessonFeedback created = new LessonFeedback();
                  created.setUserId(user.id());
                  created.setCourseId(node.getCourse().getId());
                  created.setModuleId(node.getId());
                  created.setCreatedAt(now);
                  return created;
                });
    row.setUnderstood(understood);
    row.setReasons(cleanReasons);
    row.setComment(cleanComment);
    row.setUpdatedAt(now);
    return lessonBody(lessonFeedback.save(row));
  }

  @Transactional(readOnly = true)
  public Map<String, Object> getModuleRating(AuthUser user, Long topModuleId) {
    requireStudent(user);
    CourseNode node = requireTopModule(user, topModuleId, false);
    return ratings
        .findByUserIdAndTopModuleId(user.id(), node.getId())
        .map(this::ratingBody)
        .orElseGet(FeedbackService::notSubmitted);
  }

  @Transactional
  public Map<String, Object> putModuleRating(
      AuthUser user, Long topModuleId, int stars, String comment) {
    requireStudent(user);
    CourseNode node = requireTopModule(user, topModuleId, true);
    if (stars < 1 || stars > 5) {
      throw new ApiException(400, "Choose between 1 and 5 stars", "VALIDATION");
    }
    String cleanComment = cleanComment(comment);
    LocalDateTime now = Time.now();
    ModuleRating row =
        ratings
            .findByUserIdAndTopModuleId(user.id(), node.getId())
            .orElseGet(
                () -> {
                  ModuleRating created = new ModuleRating();
                  created.setUserId(user.id());
                  created.setCourseId(node.getCourse().getId());
                  created.setTopModuleId(node.getId());
                  created.setCreatedAt(now);
                  return created;
                });
    row.setStars(stars);
    row.setComment(cleanComment);
    row.setUpdatedAt(now);
    return ratingBody(ratings.save(row));
  }

  /** Plain text only: links are rejected, HTML tags and control characters are removed. */
  public static String cleanComment(String raw) {
    if (raw == null) {
      return null;
    }
    if (raw.length() > MAX_COMMENT) {
      throw new ApiException(400, "Comments can be up to 500 characters", "VALIDATION");
    }
    if (LINK.matcher(raw).find()) {
      throw new ApiException(400, "Comments cannot contain links", "VALIDATION");
    }
    String text = TAGS.matcher(raw).replaceAll(" ");
    text = CONTROL.matcher(text).replaceAll(" ").replace("<", "").replace(">", "");
    text = text.replaceAll("[ \\t]+", " ").replaceAll("\\s*\\n\\s*", "\n").trim();
    return text.isEmpty() ? null : text;
  }

  /** Keeps known reasons in a fixed order. A "yes" answer carries no reasons. */
  public static List<String> cleanReasons(List<String> raw, boolean understood) {
    List<String> given = raw == null ? List.of() : raw;
    for (String reason : given) {
      if (!REASONS.contains(reason)) {
        throw new ApiException(400, "Unknown reason", "VALIDATION");
      }
    }
    return understood ? List.of() : REASONS.stream().filter(given::contains).toList();
  }

  private CourseNode requireLesson(AuthUser user, Long moduleId, boolean write) {
    CourseNode node = publishedNode(moduleId);
    Course course = node.getCourse();
    requireAccess(user, course, write);
    if (!progress.isUnderUnlockedRoot(user, course, node)) {
      throw new ApiException(
          403, "Complete the previous module quiz to unlock this lesson", ProgressService.LOCK_PREVIOUS_QUIZ);
    }
    return node;
  }

  private CourseNode requireTopModule(AuthUser user, Long topModuleId, boolean write) {
    CourseNode node = publishedNode(topModuleId);
    if (node.getParent() != null) {
      throw new ApiException(404, "That module does not exist", null);
    }
    requireAccess(user, node.getCourse(), write);
    return node;
  }

  private CourseNode publishedNode(Long id) {
    CourseNode node =
        nodes
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new ApiException(404, "That module does not exist", null));
    if (!"PUBLISHED".equals(node.getStatus()) || node.getCourse().getDeletedAt() != null) {
      throw new ApiException(404, "That module does not exist", null);
    }
    return node;
  }

  /** No active grant looks the same as no such lesson, so ids cannot be probed. */
  private void requireAccess(AuthUser user, Course course, boolean write) {
    if (!access.hasActiveAccess(user.id(), course.getId())) {
      throw new ApiException(404, "That module does not exist", null);
    }
    if (write) {
      rateLimiter.checkFeedbackWrite(user.id());
    }
  }

  private static void requireStudent(AuthUser user) {
    if (user == null) {
      throw new ApiException(401, "Sign in required", null);
    }
    if (user.hasRole("SUPER_ADMIN") || user.hasRole("ADMIN")) {
      throw new ApiException(403, "Admin preview cannot submit feedback", null);
    }
  }

  private static Map<String, Object> notSubmitted() {
    return Map.of("submitted", false);
  }

  private Map<String, Object> lessonBody(LessonFeedback row) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("submitted", true);
    body.put("understood", row.isUnderstood());
    body.put("reasons", row.getReasons());
    body.put("comment", row.getComment());
    body.put("updatedAt", row.getUpdatedAt());
    return body;
  }

  private Map<String, Object> ratingBody(ModuleRating row) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("submitted", true);
    body.put("stars", row.getStars());
    body.put("comment", row.getComment());
    body.put("updatedAt", row.getUpdatedAt());
    return body;
  }
}
