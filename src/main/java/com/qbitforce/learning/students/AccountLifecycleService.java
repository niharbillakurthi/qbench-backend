package com.qbitforce.learning.students;

import com.qbitforce.learning.access.AccessGrantCache;
import com.qbitforce.learning.access.CourseAccessRepository;
import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.auth.AuthService;
import com.qbitforce.learning.college.College;
import com.qbitforce.learning.college.Licence;
import com.qbitforce.learning.college.LicenceSeat;
import com.qbitforce.learning.college.LicenceSeatRepository;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.Tokens;
import com.qbitforce.learning.users.AuthTokenRepository;
import com.qbitforce.learning.users.Emails;
import com.qbitforce.learning.users.LoginChallengeRepository;
import com.qbitforce.learning.users.RecoveryCodeRepository;
import com.qbitforce.learning.users.RefreshTokenRepository;
import com.qbitforce.learning.users.Role;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.TotpSecretRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountLifecycleService {

  public enum EmailDisposition {
    NEW,
    WILL_RESTORE,
    ALREADY_IN_COLLEGE,
    BLOCKED
  }

  private final UserRepository users;
  private final RoleRepository roles;
  private final PasswordEncoder passwordEncoder;
  private final CourseAccessRepository courseAccess;
  private final CourseAccessService access;
  private final LicenceSeatRepository seats;
  private final AuthService auth;
  private final RefreshTokenRepository refreshTokens;
  private final AuthTokenRepository authTokens;
  private final LoginChallengeRepository challenges;
  private final RecoveryCodeRepository recoveryCodes;
  private final TotpSecretRepository totpSecrets;
  private final AccessGrantCache grantCache;
  private final StudentAccessEvents events;
  private final AuditService audit;
  private final EntityManager entityManager;

  public AccountLifecycleService(
      UserRepository users,
      RoleRepository roles,
      PasswordEncoder passwordEncoder,
      CourseAccessRepository courseAccess,
      CourseAccessService access,
      LicenceSeatRepository seats,
      AuthService auth,
      RefreshTokenRepository refreshTokens,
      AuthTokenRepository authTokens,
      LoginChallengeRepository challenges,
      RecoveryCodeRepository recoveryCodes,
      TotpSecretRepository totpSecrets,
      AccessGrantCache grantCache,
      StudentAccessEvents events,
      AuditService audit,
      EntityManager entityManager) {
    this.users = users;
    this.roles = roles;
    this.passwordEncoder = passwordEncoder;
    this.courseAccess = courseAccess;
    this.access = access;
    this.seats = seats;
    this.auth = auth;
    this.refreshTokens = refreshTokens;
    this.authTokens = authTokens;
    this.challenges = challenges;
    this.recoveryCodes = recoveryCodes;
    this.totpSecrets = totpSecrets;
    this.grantCache = grantCache;
    this.events = events;
    this.audit = audit;
    this.entityManager = entityManager;
  }

  public EmailDisposition classifyForCollege(String email, College college) {
    String normalized = Emails.normalize(email);
    Optional<User> existing = users.findByEmail(normalized);
    if (existing.isEmpty()) {
      return EmailDisposition.NEW;
    }
    User user = existing.get();
    if (isRestorable(user)) {
      return EmailDisposition.WILL_RESTORE;
    }
    if (sameCollege(user, college.getId()) && isActiveStudent(user)) {
      return EmailDisposition.ALREADY_IN_COLLEGE;
    }
    return EmailDisposition.BLOCKED;
  }

  public boolean isRestorable(User user) {
    if (user.getDeletedAt() != null) {
      return true;
    }
    if (user.getDisabledAt() != null) {
      return !hasLiveAccess(user.getId());
    }
    return !hasLiveAccess(user.getId()) && isStudentOnly(user);
  }

  public boolean hasLiveAccess(Long userId) {
    LocalDateTime now = Time.now();
    return courseAccess.hasAnyActiveAccess(userId, now) || seats.hasActiveSeat(userId);
  }

  public boolean isActiveStudent(User user) {
    return user.getDeletedAt() == null
        && user.getDisabledAt() == null
        && isStudentOnly(user)
        && hasLiveAccess(user.getId());
  }

  public boolean sameCollege(User user, Long collegeId) {
    return user.getCollege() != null && collegeId.equals(user.getCollege().getId());
  }

  public boolean isStudentOnly(User user) {
    return user.getRoles().stream().anyMatch(r -> "STUDENT".equals(r.getName()))
        && user.getRoles().stream()
            .noneMatch(
                r ->
                    "SUPER_ADMIN".equals(r.getName())
                        || "ADMIN".equals(r.getName())
                        || "COLLEGE_ADMIN".equals(r.getName()));
  }

  @Transactional
  public void softDelete(AuthUser actor, User user, String auditAction, String ip) {
    LocalDateTime now = Time.now();
    events.publishSessionRevoked(user.getId());
    grantCache.clearUser(user.getId());
    refreshTokens.clearReplacedByForUser(user.getId());
    refreshTokens.deleteByUserId(user.getId());
    authTokens.deleteByUserId(user.getId());
    challenges.deleteByUserId(user.getId());
    courseAccess.revokeAllActiveForUser(user.getId(), now);
    seats.releaseAllForUser(user.getId(), now);
    user.setDeletedAt(now);
    user.setDisabledAt(now);
    users.save(user);
    audit.record(
        actor.id(),
        actor.email(),
        auditAction,
        "user",
        String.valueOf(user.getId()),
        Map.of("emailHash", Integer.toHexString(Emails.normalize(user.getEmail()).hashCode())),
        Map.of("deletedAt", now.toString()),
        ip);
  }

  @Transactional
  public Map<String, Object> permanentlyDelete(
      AuthUser actor, User user, String confirmEmail, String ip) {
    String normalized = Emails.normalize(confirmEmail);
    if (!normalized.equals(Emails.normalize(user.getEmail()))) {
      throw new ApiException(400, "Type the account email to confirm permanent delete", "VALIDATION");
    }
    if (user.getRoles().stream()
        .anyMatch(
            r ->
                "SUPER_ADMIN".equals(r.getName())
                    || "ADMIN".equals(r.getName())
                    || "COLLEGE_ADMIN".equals(r.getName()))) {
      throw new ApiException(400, "Admin accounts cannot be permanently deleted here", null);
    }
    LocalDateTime now = Time.now();
    String emailHash = Integer.toHexString(normalized.hashCode());
    softDelete(actor, user, "STUDENT_SOFT_DELETE", ip);
    recoveryCodes.deleteForUser(user.getId());
    totpSecrets.findById(user.getId()).ifPresent(totpSecrets::delete);
    seats.clearAssignedBy(user.getId());
    user.setEmail("deleted-" + user.getId() + "@invalid.local");
    user.setName("Deleted user");
    user.setRollNumber(null);
    user.setCollege(null);
    user.setDeletedAt(now);
    user.setDisabledAt(now);
    user.setMustChangePassword(true);
    user.setActivatedAt(null);
    user.setTotpEnabled(false);
    user.setPasswordHash(passwordEncoder.encode(Tokens.randomUrlToken()));
    users.save(user);
    audit.record(
        actor.id(),
        actor.email(),
        "STUDENT_PERMANENT_DELETE",
        "user",
        String.valueOf(user.getId()),
        Map.of("emailHash", emailHash),
        Map.of("anonymised", true),
        ip);
    return Map.of("id", user.getId(), "anonymised", true);
  }

  /**
   * Creates or restores a student for a college licence. Returns body including optional
   * shareCredentials and restored flag. Throws 409 with NEUTRAL message for blocked emails when
   * {@code revealReason} is false.
   */
  @Transactional
  public Map<String, Object> addOrRestoreForCollege(
      AuthUser actor,
      College college,
      Licence licence,
      String name,
      String email,
      String rollNumber,
      Boolean keepProgress,
      boolean revealReason,
      String ip) {
    String normalized = Emails.normalize(email);
    if (normalized.isBlank()) {
      throw new ApiException(400, "Email is required", "VALIDATION");
    }
    Optional<User> existing = users.findByEmail(normalized);
    if (existing.isEmpty()) {
      User created = createStudent(normalized, name, rollNumber, college);
      return Map.of("user", created, "restored", false, "needsProgressChoice", false);
    }
    User user = existing.get();
    EmailDisposition disposition = classifyForCollege(normalized, college);
    if (disposition == EmailDisposition.ALREADY_IN_COLLEGE) {
      throw new ApiException(409, "Already in your college", "ALREADY_IN_COLLEGE");
    }
    if (disposition == EmailDisposition.BLOCKED) {
      if (revealReason) {
        String reason =
            user.getCollege() != null
                ? "Active in another college"
                : "Active individual student account";
        throw new ApiException(409, reason, "EMAIL_IN_USE");
      }
      throw new ApiException(
          409, "This email can't be added here. Contact QbitForce support.", "EMAIL_BLOCKED");
    }
    if (disposition == EmailDisposition.WILL_RESTORE) {
      if (keepProgress == null) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("needsProgressChoice", true);
        body.put("restored", false);
        body.put("userId", user.getId());
        body.put("email", normalized);
        body.put("message", "This person had an account before. Keep their previous progress?");
        return body;
      }
      restoreStudent(user, college, name, rollNumber, keepProgress);
      return Map.of("user", user, "restored", true, "needsProgressChoice", false);
    }
    User created = createStudent(normalized, name, rollNumber, college);
    return Map.of("user", created, "restored", false, "needsProgressChoice", false);
  }

  @Transactional
  public User restoreStudent(
      User user, College college, String name, String rollNumber, boolean keepProgress) {
    if (!isRestorable(user)) {
      throw new ApiException(409, "This email can't be added here. Contact QbitForce support.", null);
    }
    if (!keepProgress) {
      archiveProgress(user.getId());
    }
    ensureStudentRole(user);
    user.setDeletedAt(null);
    user.setDisabledAt(null);
    user.setCollege(college);
    if (name != null && !name.isBlank()) {
      user.setName(name.trim());
    }
    if (rollNumber != null && !rollNumber.isBlank()) {
      user.setRollNumber(rollNumber.trim());
    }
    user.setMustChangePassword(true);
    user.setTwoFactorRequired(false);
    user.setTotpEnabled(false);
    user.setActivatedAt(null);
    users.save(user);
    return user;
  }

  @Transactional
  public Map<String, Object> moveToCollege(
      AuthUser actor, Long userId, College college, Licence licence, String ip) {
    User user =
        users
            .findById(userId)
            .orElseThrow(() -> new ApiException(404, "That student does not exist", null));
    if (!isStudentOnly(user) || user.getDeletedAt() != null) {
      throw new ApiException(400, "Only active students can be moved", null);
    }
    Long fromCollege = user.getCollege() == null ? null : user.getCollege().getId();
    LocalDateTime now = Time.now();
    for (LicenceSeat seat : seats.findActiveByUserId(user.getId())) {
      seat.setReleasedAt(now);
      seats.save(seat);
    }
    courseAccess.revokeAllActiveForUser(user.getId(), now);
    grantCache.clearUser(user.getId());
    events.publishSessionRevoked(user.getId());
    user.setCollege(college);
    users.save(user);
    long used = seats.countActiveSeats(licence.getId());
    if (used >= licence.getSeatsTotal()) {
      throw new ApiException(400, "No seats left on this licence", "VALIDATION");
    }
    LicenceSeat seat = new LicenceSeat();
    seat.setLicence(licence);
    seat.setUser(user);
    seat.setAssignedAt(now);
    seats.save(seat);
    access.grant(
        actor,
        user.getId(),
        licence.getCourse().getId(),
        "COLLEGE",
        null,
        null,
        licence.getId(),
        ip);
    audit.record(
        actor.id(),
        actor.email(),
        "STUDENT_MOVE_COLLEGE",
        "user",
        String.valueOf(userId),
        Map.of("fromCollegeId", fromCollege == null ? "" : fromCollege),
        Map.of("toCollegeId", college.getId(), "licenceId", licence.getId()),
        ip);
    return Map.of("id", user.getId(), "collegeId", college.getId(), "licenceId", licence.getId());
  }

  public User createStudent(String email, String name, String rollNumber, College college) {
    Role student =
        roles
            .findByName("STUDENT")
            .orElseThrow(() -> new IllegalStateException("STUDENT role is missing"));
    User user = new User();
    user.setEmail(Emails.normalize(email));
    user.setName(name == null || name.isBlank() ? email : name.trim());
    user.setPasswordHash(passwordEncoder.encode(Tokens.randomUrlToken()));
    user.setMustChangePassword(true);
    user.setTwoFactorRequired(false);
    user.setTotpEnabled(false);
    user.setCollege(college);
    if (rollNumber != null && !rollNumber.isBlank()) {
      user.setRollNumber(rollNumber.trim());
    }
    user.getRoles().add(student);
    return users.save(user);
  }

  private void ensureStudentRole(User user) {
    Role student =
        roles
            .findByName("STUDENT")
            .orElseThrow(() -> new IllegalStateException("STUDENT role is missing"));
    user.getRoles().removeIf(
        r ->
            "SUPER_ADMIN".equals(r.getName())
                || "ADMIN".equals(r.getName())
                || "COLLEGE_ADMIN".equals(r.getName()));
    if (user.getRoles().stream().noneMatch(r -> "STUDENT".equals(r.getName()))) {
      user.getRoles().add(student);
    }
  }

  private void archiveProgress(Long userId) {
    LocalDateTime now = Time.now();
    entityManager
        .createNativeQuery(
            """
            insert into course_progress_archive (
              archived_at, user_id, course_id, lessons_completed, lessons_total,
              quizzes_passed, quizzes_total, final_passed, percent, active_seconds_total,
              last_module_id, last_activity_at, completed_at)
            select ?1, user_id, course_id, lessons_completed, lessons_total,
              quizzes_passed, quizzes_total, final_passed, percent, active_seconds_total,
              last_module_id, last_activity_at, completed_at
            from course_progress where user_id = ?2
            """)
        .setParameter(1, now)
        .setParameter(2, userId)
        .executeUpdate();
    entityManager
        .createNativeQuery("delete from course_progress where user_id = ?1")
        .setParameter(1, userId)
        .executeUpdate();
    entityManager
        .createNativeQuery(
            """
            insert into lesson_progress_archive (
              archived_at, user_id, module_id, video_duration_seconds, watched_ranges,
              video_percent, reading_active_seconds, expected_reading_seconds, scrolled_to_end,
              first_opened_at, last_seen_at, completed_at, completion_source)
            select ?1, user_id, module_id, video_duration_seconds, watched_ranges,
              video_percent, reading_active_seconds, expected_reading_seconds, scrolled_to_end,
              first_opened_at, last_seen_at, completed_at, completion_source
            from lesson_progress where user_id = ?2
            """)
        .setParameter(1, now)
        .setParameter(2, userId)
        .executeUpdate();
    entityManager
        .createNativeQuery("delete from lesson_progress where user_id = ?1")
        .setParameter(1, userId)
        .executeUpdate();
    entityManager
        .createNativeQuery("delete from module_unlocks where user_id = ?1")
        .setParameter(1, userId)
        .executeUpdate();
    entityManager
        .createNativeQuery("delete from module_completions where user_id = ?1")
        .setParameter(1, userId)
        .executeUpdate();
  }

  public Map<String, Object> issueTempPassword(
      AuthUser actor, User student, String ip, String auditAction) {
    return auth.issueTemporaryPassword(student, null, actor.email(), ip, auditAction);
  }
}
