package com.qbitforce.learning.admins;

import com.qbitforce.learning.auth.AuthService;
import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.RateLimiterService;
import com.qbitforce.learning.students.StudentAccessEvents;
import com.qbitforce.learning.users.RefreshTokenRepository;
import com.qbitforce.learning.users.Role;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.TotpSecretRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminAccountsService {

  private static final Set<String> ADMIN_ROLES = Set.of("SUPER_ADMIN", "ADMIN");

  private final UserRepository users;
  private final RoleRepository roles;
  private final AuthService auth;
  private final PasswordEncoder passwordEncoder;
  private final RefreshTokenRepository refreshTokens;
  private final TotpSecretRepository totpSecrets;
  private final StudentAccessEvents events;
  private final AuditService audit;
  private final RateLimiterService rateLimiter;

  public AdminAccountsService(
      UserRepository users,
      RoleRepository roles,
      AuthService auth,
      PasswordEncoder passwordEncoder,
      RefreshTokenRepository refreshTokens,
      TotpSecretRepository totpSecrets,
      StudentAccessEvents events,
      AuditService audit,
      RateLimiterService rateLimiter) {
    this.users = users;
    this.roles = roles;
    this.auth = auth;
    this.passwordEncoder = passwordEncoder;
    this.refreshTokens = refreshTokens;
    this.totpSecrets = totpSecrets;
    this.events = events;
    this.audit = audit;
    this.rateLimiter = rateLimiter;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> list() {
    return users.findAll().stream()
        .filter(this::isAdminAccount)
        .sorted((a, b) -> a.getEmail().compareToIgnoreCase(b.getEmail()))
        .map(this::summary)
        .toList();
  }

  @Transactional(readOnly = true)
  public Map<String, Object> listWithMeta() {
    List<Map<String, Object>> admins = list();
    long activeSuperAdmins =
        users.findActiveSuperAdmins().stream()
            .filter(user -> user.getDeletedAt() == null && user.getDisabledAt() == null)
            .count();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("admins", admins);
    body.put("activeSuperAdminCount", activeSuperAdmins);
    body.put("warnSingleSuperAdmin", activeSuperAdmins <= 1);
    return body;
  }

  @Transactional
  public Map<String, Object> create(AuthUser actor, String email, String name, String ip) {
    String normalized = email == null ? "" : email.trim().toLowerCase();
    if (normalized.isBlank()) {
      throw new ApiException(400, "Email is required", "VALIDATION");
    }
    if (name == null || name.isBlank()) {
      throw new ApiException(400, "Name is required", "VALIDATION");
    }
    Role role = requireAdminRole("ADMIN");
    if (users.findByEmail(normalized).isPresent()) {
      throw new ApiException(409, "A user with that email already exists", null);
    }
    User user = new User();
    user.setEmail(normalized);
    user.setName(name.trim());
    // Placeholder until issueTemporaryPassword replaces it with a real temp password.
    user.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));
    user.setMustChangePassword(true);
    user.setTwoFactorRequired(true);
    user.setTotpEnabled(false);
    user.setFailedLoginCount(0);
    user.getRoles().add(role);
    users.save(user);
    Map<String, Object> share =
        auth.issueTemporaryPassword(user, null, actor.email(), ip, "ADMIN_CREATE");
    audit.record(
        actor.id(),
        actor.email(),
        "ADMIN_CREATE",
        "user",
        String.valueOf(user.getId()),
        null,
        Map.of("email", normalized, "role", role.getName()),
        ip);
    Map<String, Object> body = new LinkedHashMap<>(summary(user));
    body.put("shareCredentials", share);
    return body;
  }

  @Transactional
  public Map<String, Object> setDisabled(AuthUser actor, Long id, boolean disabled, String ip) {
    User user = requireAdmin(id);
    if (actor.id().equals(id)) {
      throw new ApiException(400, "You cannot disable your own account", "VALIDATION");
    }
    if (disabled && isSuper(user)) {
      assertNotLastActiveSuper(user);
    }
    boolean wasDisabled = user.getDisabledAt() != null;
    if (wasDisabled == disabled) {
      return summary(user);
    }
    user.setDisabledAt(disabled ? Time.now() : null);
    users.save(user);
    if (disabled) {
      refreshTokens.revokeForUser(id, Time.now());
      events.publishSessionRevoked(id);
    }
    audit.record(
        actor.id(),
        actor.email(),
        disabled ? "ADMIN_DISABLE" : "ADMIN_ENABLE",
        "user",
        String.valueOf(id),
        Map.of("disabled", wasDisabled),
        Map.of("disabled", disabled),
        ip);
    return summary(user);
  }

  @Transactional
  public Map<String, Object> resetTemporaryPassword(
      AuthUser actor, Long id, String temporaryPassword, String ip) {
    rateLimiter.checkAdminPasswordReset(actor.id());
    User user = requireAdmin(id);
    Map<String, Object> share =
        auth.resetPasswordByAdministrator(
            user, temporaryPassword, actor, ip, "ADMIN_PASSWORD_RESET");
    events.publishSessionRevoked(id);
    Map<String, Object> body = new LinkedHashMap<>(summary(user));
    body.put("shareCredentials", share);
    return body;
  }

  @Transactional
  public void resetTwoFactor(AuthUser actor, Long id, String ip) {
    User user = requireAdmin(id);
    user.setTotpEnabled(false);
    user.setTwoFactorRequired(true);
    users.save(user);
    totpSecrets.findById(id).ifPresent(totpSecrets::delete);
    refreshTokens.revokeForUser(id, Time.now());
    events.publishSessionRevoked(id);
    audit.record(
        actor.id(),
        actor.email(),
        "ADMIN_RESET_2FA",
        "user",
        String.valueOf(id),
        null,
        Map.of(),
        ip);
  }

  @Transactional
  public void revokeSessions(AuthUser actor, Long id, String ip) {
    requireAdmin(id);
    refreshTokens.revokeForUser(id, Time.now());
    events.publishSessionRevoked(id);
    audit.record(
        actor.id(),
        actor.email(),
        "ADMIN_REVOKE_SESSIONS",
        "user",
        String.valueOf(id),
        null,
        Map.of(),
        ip);
  }

  private void assertNotLastActiveSuper(User target) {
    long activeSupers =
        users.findAll().stream()
            .filter(this::isSuper)
            .filter(user -> user.getDisabledAt() == null)
            .filter(user -> !user.getId().equals(target.getId()))
            .count();
    if (activeSupers == 0) {
      throw new ApiException(
          400, "There must always be at least one active super admin", "VALIDATION");
    }
  }

  private Role requireAdminRole(String roleName) {
    String name = roleName == null ? "" : roleName.trim().toUpperCase();
    if (!ADMIN_ROLES.contains(name)) {
      throw new ApiException(400, "Role must be ADMIN or SUPER_ADMIN", "VALIDATION");
    }
    return roles
        .findByName(name)
        .orElseThrow(() -> new ApiException(500, "Role " + name + " is missing", null));
  }

  private User requireAdmin(Long id) {
    User user =
        users
            .findById(id)
            .orElseThrow(() -> new ApiException(404, "That admin does not exist", null));
    if (!isAdminAccount(user)) {
      throw new ApiException(404, "That admin does not exist", null);
    }
    return user;
  }

  private boolean isAdminAccount(User user) {
    return user.getRoles().stream().anyMatch(role -> ADMIN_ROLES.contains(role.getName()));
  }

  private boolean isSuper(User user) {
    return user.getRoles().stream().anyMatch(role -> "SUPER_ADMIN".equals(role.getName()));
  }

  private String adminRoleName(User user) {
    if (isSuper(user)) {
      return "SUPER_ADMIN";
    }
    return user.getRoles().stream()
        .map(Role::getName)
        .filter(ADMIN_ROLES::contains)
        .findFirst()
        .orElse("ADMIN");
  }

  private Map<String, Object> summary(User user) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", user.getId());
    row.put("email", user.getEmail());
    row.put("name", user.getName());
    row.put("role", adminRoleName(user));
    row.put("status", statusOf(user));
    row.put("twoFactor", twoFactorOf(user));
    row.put("totpEnabled", user.isTotpEnabled());
    row.put("mustChangePassword", user.isMustChangePassword());
    row.put("lastLoginAt", user.getLastLoginAt());
    row.put("createdAt", user.getCreatedAt());
    row.put("disabled", user.getDisabledAt() != null);
    row.put("disabledAt", user.getDisabledAt());
    row.put("activatedAt", user.getActivatedAt());
    return row;
  }

  private static String statusOf(User user) {
    if (user.getDisabledAt() != null) {
      return "Disabled";
    }
    if (user.getActivatedAt() == null || user.isMustChangePassword()) {
      return "Invited";
    }
    return "Active";
  }

  private static String twoFactorOf(User user) {
    if (user.isTotpEnabled()) {
      return "On";
    }
    if (user.isTwoFactorRequired()) {
      return "Setup pending";
    }
    return "Off";
  }
}
