package com.qbitforce.learning.students;

import com.qbitforce.learning.access.AccessGrantCache;
import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.auth.AuthService;
import com.qbitforce.learning.college.College;
import com.qbitforce.learning.college.Licence;
import com.qbitforce.learning.college.LicenceRepository;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.RateLimiterService;
import com.qbitforce.learning.users.Emails;
import com.qbitforce.learning.users.RefreshTokenRepository;
import com.qbitforce.learning.users.TotpSecretRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StudentAdminService {

  private final UserRepository users;
  private final CourseAccessService access;
  private final AuthService auth;
  private final RefreshTokenRepository refreshTokens;
  private final TotpSecretRepository totpSecrets;
  private final AccountLifecycleService lifecycle;
  private final LicenceRepository licences;
  private final StudentAccessEvents events;
  private final AccessGrantCache grantCache;
  private final AuditService audit;
  private final RateLimiterService rateLimiter;

  public StudentAdminService(
      UserRepository users,
      CourseAccessService access,
      AuthService auth,
      RefreshTokenRepository refreshTokens,
      TotpSecretRepository totpSecrets,
      AccountLifecycleService lifecycle,
      LicenceRepository licences,
      StudentAccessEvents events,
      AccessGrantCache grantCache,
      AuditService audit,
      RateLimiterService rateLimiter) {
    this.users = users;
    this.access = access;
    this.auth = auth;
    this.refreshTokens = refreshTokens;
    this.totpSecrets = totpSecrets;
    this.lifecycle = lifecycle;
    this.licences = licences;
    this.events = events;
    this.grantCache = grantCache;
    this.audit = audit;
    this.rateLimiter = rateLimiter;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> list(String query, Boolean disabled) {
    return users.findAll().stream()
        .filter(user -> user.getDeletedAt() == null)
        .filter(user -> user.getRoles().stream().anyMatch(role -> "STUDENT".equals(role.getName())))
        .filter(
            user -> {
              if (disabled == null) {
                return true;
              }
              boolean isDisabled = user.getDisabledAt() != null;
              return disabled ? isDisabled : !isDisabled;
            })
        .filter(
            user -> {
              if (query == null || query.isBlank()) {
                return true;
              }
              String q = query.trim().toLowerCase();
              return user.getEmail().toLowerCase().contains(q)
                  || user.getName().toLowerCase().contains(q);
            })
        .sorted((a, b) -> a.getEmail().compareToIgnoreCase(b.getEmail()))
        .map(this::summary)
        .toList();
  }

  @Transactional(readOnly = true)
  public Map<String, Object> detail(Long id) {
    User user = requireStudent(id);
    Map<String, Object> body = new LinkedHashMap<>(summary(user));
    body.put("grants", access.grantsForUser(id));
    body.put("activatedAt", user.getActivatedAt());
    body.put("lastLoginAt", user.getLastLoginAt());
    body.put("mustChangePassword", user.isMustChangePassword());
    body.put("tempPasswordExpiresAt", user.getTempPasswordExpiresAt());
    return body;
  }

  @Transactional
  public Map<String, Object> create(
      AuthUser actor,
      String email,
      String name,
      String temporaryPassword,
      Boolean keepProgress,
      String ip) {
    String normalized = Emails.normalize(email);
    if (normalized.isBlank()) {
      throw new ApiException(400, "Email is required", "VALIDATION");
    }
    Optional<User> existing = users.findByEmail(normalized);
    if (existing.isPresent()) {
      User user = existing.get();
      if (lifecycle.isRestorable(user)) {
        if (keepProgress == null) {
          Map<String, Object> body = new LinkedHashMap<>();
          body.put("needsProgressChoice", true);
          body.put("userId", user.getId());
          body.put("email", normalized);
          body.put(
              "message", "This person had an account before. Keep their previous progress?");
          return body;
        }
        lifecycle.restoreStudent(user, user.getCollege(), name, null, keepProgress);
        Map<String, Object> share =
            auth.issueTemporaryPassword(
                user, temporaryPassword, actor.email(), ip, "STUDENT_RESTORE");
        Map<String, Object> body = new LinkedHashMap<>(detail(user.getId()));
        body.put("shareCredentials", share);
        body.put("restored", true);
        return body;
      }
      if (lifecycle.isActiveStudent(user) || lifecycle.hasLiveAccess(user.getId())) {
        String reason =
            user.getCollege() != null
                ? "Active in another college"
                : "Active individual student account";
        throw new ApiException(
            409,
            reason,
            "EMAIL_IN_USE",
            Map.of(
                "userId",
                user.getId(),
                "collegeId",
                user.getCollege() == null ? "" : user.getCollege().getId(),
                "canMove",
                true));
      }
      throw new ApiException(409, "A user with that email already exists", null);
    }
    User user = lifecycle.createStudent(normalized, name, null, null);
    Map<String, Object> share =
        auth.issueTemporaryPassword(user, temporaryPassword, actor.email(), ip, "STUDENT_CREATE");
    Map<String, Object> body = new LinkedHashMap<>(detail(user.getId()));
    body.put("shareCredentials", share);
    body.put("restored", false);
    return body;
  }

  @Transactional
  public Map<String, Object> moveToCollege(
      AuthUser actor, Long userId, Long licenceId, String ip) {
    Licence licence =
        licences
            .findById(licenceId)
            .orElseThrow(() -> new ApiException(404, "That licence does not exist", null));
    College college = licence.getCollege();
    Map<String, Object> moved = lifecycle.moveToCollege(actor, userId, college, licence, ip);
    // Seat assignment left to college admin after move; access ends at source.
    return moved;
  }

  @Transactional
  public Map<String, Object> resetTemporaryPassword(
      AuthUser actor, Long id, String temporaryPassword, String ip) {
    rateLimiter.checkAdminPasswordReset(actor.id());
    User user = requireStudent(id);
    Map<String, Object> share =
        auth.resetPasswordByAdministrator(
            user, temporaryPassword, actor, ip, "ADMIN_PASSWORD_RESET");
    events.publishSessionRevoked(id);
    Map<String, Object> body = new LinkedHashMap<>(detail(id));
    body.put("shareCredentials", share);
    return body;
  }

  @Transactional
  public Map<String, Object> grantAccess(
      AuthUser actor,
      Long id,
      Long courseId,
      Integer days,
      String note,
      String temporaryPassword,
      String ip) {
    User user = requireStudent(id);
    Map<String, Object> grant = access.grant(actor, id, courseId, "MANUAL", days, note, ip);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("grant", grant);
    if (user.getActivatedAt() == null || user.isMustChangePassword()) {
      body.put(
          "shareCredentials",
          auth.issueTemporaryPassword(
              user, temporaryPassword, actor.email(), ip, "TEMP_PASSWORD_RESET"));
    }
    return body;
  }

  @Transactional
  public void resendInvite(AuthUser actor, Long id, String ip) {
    User user = requireStudent(id);
    auth.issueTemporaryPassword(user, null, actor.email(), ip, "TEMP_PASSWORD_RESET");
    events.publishSessionRevoked(id);
  }

  @Transactional
  public Map<String, Object> setDisabled(AuthUser actor, Long id, boolean disabled, String ip) {
    User user = requireStudent(id);
    user.setDisabledAt(disabled ? Time.now() : null);
    users.save(user);
    if (disabled) {
      refreshTokens.revokeForUser(id, Time.now());
      grantCache.clearUser(id);
      events.publishSessionRevoked(id);
      audit.record(
          actor.id(),
          actor.email(),
          "STUDENT_DISABLE",
          "user",
          String.valueOf(id),
          null,
          Map.of("disabled", true),
          ip);
    }
    return detail(id);
  }

  @Transactional
  public void revokeSessions(AuthUser actor, Long id, String ip) {
    requireStudent(id);
    refreshTokens.revokeForUser(id, Time.now());
    events.publishSessionRevoked(id);
    audit.record(
        actor.id(),
        actor.email(),
        "STUDENT_REVOKE_SESSIONS",
        "user",
        String.valueOf(id),
        null,
        Map.of(),
        ip);
  }

  @Transactional
  public void resetTwoFactor(Long id) {
    User user = requireStudent(id);
    user.setTotpEnabled(false);
    users.save(user);
    totpSecrets.findById(id).ifPresent(totpSecrets::delete);
  }

  /** Soft-deletes the student; email can be restored later. */
  @Transactional
  public void delete(AuthUser actor, Long id, String ip) {
    User user = requireStudent(id);
    if (user.getRoles().stream()
        .anyMatch(
            role ->
                "SUPER_ADMIN".equals(role.getName())
                    || "ADMIN".equals(role.getName())
                    || "COLLEGE_ADMIN".equals(role.getName()))) {
      throw new ApiException(400, "Admin accounts cannot be deleted here", null);
    }
    lifecycle.softDelete(actor, user, "STUDENT_DELETE", ip);
  }

  @Transactional
  public Map<String, Object> permanentlyDelete(
      AuthUser actor, Long id, String confirmEmail, String ip) {
    User user = requireStudentIncludingDeleted(id);
    if (user.getRoles().stream()
        .anyMatch(
            role ->
                "SUPER_ADMIN".equals(role.getName())
                    || "ADMIN".equals(role.getName())
                    || "COLLEGE_ADMIN".equals(role.getName()))) {
      throw new ApiException(400, "Admin accounts cannot be permanently deleted here", null);
    }
    return lifecycle.permanentlyDelete(actor, user, confirmEmail, ip);
  }

  private User requireStudent(Long id) {
    User user =
        users
            .findById(id)
            .orElseThrow(() -> new ApiException(404, "That student does not exist", null));
    if (user.getDeletedAt() != null
        || user.getRoles().stream().noneMatch(role -> "STUDENT".equals(role.getName()))) {
      throw new ApiException(404, "That student does not exist", null);
    }
    return user;
  }

  private User requireStudentIncludingDeleted(Long id) {
    User user =
        users
            .findById(id)
            .orElseThrow(() -> new ApiException(404, "That student does not exist", null));
    if (user.getRoles().stream().noneMatch(role -> "STUDENT".equals(role.getName()))
        && !user.getEmail().startsWith("deleted-")) {
      throw new ApiException(404, "That student does not exist", null);
    }
    return user;
  }

  private Map<String, Object> summary(User user) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", user.getId());
    row.put("email", user.getEmail());
    row.put("name", user.getName());
    row.put("disabled", user.getDisabledAt() != null);
    row.put("disabledAt", user.getDisabledAt());
    row.put("activatedAt", user.getActivatedAt());
    row.put("totpEnabled", user.isTotpEnabled());
    row.put("mustChangePassword", user.isMustChangePassword());
    row.put("collegeId", user.getCollege() == null ? null : user.getCollege().getId());
    row.put("collegeName", user.getCollege() == null ? null : user.getCollege().getName());
    row.put("kind", user.getCollege() == null ? "individual" : "college");
    return row;
  }
}
