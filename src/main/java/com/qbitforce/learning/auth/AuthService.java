package com.qbitforce.learning.auth;

import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.AppProperties;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.CommonPasswords;
import com.qbitforce.learning.security.JwtService;
import com.qbitforce.learning.security.TemporaryPasswords;
import com.qbitforce.learning.security.Tokens;
import com.qbitforce.learning.security.TotpCipher;
import com.qbitforce.learning.settings.SettingsService;
import com.qbitforce.learning.mail.MailService;
import com.qbitforce.learning.users.AuthToken;
import com.qbitforce.learning.users.AuthTokenRepository;
import com.qbitforce.learning.users.LoginAttempt;
import com.qbitforce.learning.users.LoginAttemptRepository;
import com.qbitforce.learning.users.LoginChallenge;
import com.qbitforce.learning.users.LoginChallengeRepository;
import com.qbitforce.learning.users.RecoveryCode;
import com.qbitforce.learning.users.RecoveryCodeRepository;
import com.qbitforce.learning.users.RefreshToken;
import com.qbitforce.learning.users.RefreshTokenRepository;
import com.qbitforce.learning.users.TotpSecret;
import com.qbitforce.learning.users.TotpSecretRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import dev.samstevens.totp.code.DefaultCodeGenerator;
import dev.samstevens.totp.code.DefaultCodeVerifier;
import dev.samstevens.totp.code.HashingAlgorithm;
import dev.samstevens.totp.qr.QrData;
import dev.samstevens.totp.qr.ZxingPngQrGenerator;
import dev.samstevens.totp.secret.DefaultSecretGenerator;
import dev.samstevens.totp.time.SystemTimeProvider;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

  static final String BAD_LOGIN = "Email or password is incorrect";
  public static final String GENERIC_ACCOUNT_MESSAGE =
      "If that email is registered, you will receive instructions shortly.";
  public static final String SUPERADMIN_RECOVERY_MESSAGE =
      "If recovery is set up, a link has been sent to the recovery email.";
  private static final String SUPERADMIN_RECOVERY_PURPOSE = "SUPERADMIN_RECOVERY";

  private final UserRepository users;
  private final RefreshTokenRepository refreshTokens;
  private final AuthTokenRepository authTokens;
  private final LoginChallengeRepository challenges;
  private final TotpSecretRepository totpSecrets;
  private final RecoveryCodeRepository recoveryCodes;
  private final LoginAttemptRepository attempts;
  private final PasswordEncoder passwordEncoder;
  private final JwtService jwtService;
  private final TotpCipher totpCipher;
  private final CommonPasswords commonPasswords;
  private final AuditService audit;
  private final CookieService cookies;
  private final MailService mail;
  private final AppProperties properties;
  private final SettingsService settings;
  private final DefaultCodeVerifier verifier;
  private final String dummyHash;

  public AuthService(
      UserRepository users,
      RefreshTokenRepository refreshTokens,
      LoginChallengeRepository challenges,
      TotpSecretRepository totpSecrets,
      RecoveryCodeRepository recoveryCodes,
      LoginAttemptRepository attempts,
      PasswordEncoder passwordEncoder,
      JwtService jwtService,
      TotpCipher totpCipher,
      CommonPasswords commonPasswords,
      AuditService audit,
      CookieService cookies,
      MailService mail,
      AuthTokenRepository authTokens,
      AppProperties properties,
      SettingsService settings) {
    this.users = users;
    this.refreshTokens = refreshTokens;
    this.authTokens = authTokens;
    this.challenges = challenges;
    this.totpSecrets = totpSecrets;
    this.recoveryCodes = recoveryCodes;
    this.attempts = attempts;
    this.passwordEncoder = passwordEncoder;
    this.jwtService = jwtService;
    this.totpCipher = totpCipher;
    this.commonPasswords = commonPasswords;
    this.audit = audit;
    this.cookies = cookies;
    this.mail = mail;
    this.settings = settings;
    this.properties = properties;
    this.verifier =
        new DefaultCodeVerifier(
            new DefaultCodeGenerator(HashingAlgorithm.SHA1), new SystemTimeProvider());
    this.dummyHash = passwordEncoder.encode("dummy-password-not-used");
  }

  @Transactional
  public Map<String, Object> login(
      String email, String password, String ip, HttpServletResponse response) {
    String normalized = com.qbitforce.learning.users.Emails.normalize(email);
    User user = users.findByEmail(normalized).orElse(null);
    if (user == null) {
      passwordEncoder.matches(password, dummyHash);
      recordAttempt(normalized, ip, false);
      throw new ApiException(401, BAD_LOGIN, null);
    }
    LocalDateTime now = Time.now();
    if (user.getDisabledAt() != null || user.getDeletedAt() != null) {
      recordAttempt(normalized, ip, false);
      throw new ApiException(401, BAD_LOGIN, null);
    }
    if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
      recordAttempt(normalized, ip, false);
      throw new ApiException(401, BAD_LOGIN, null);
    }
    if (!passwordEncoder.matches(password, user.getPasswordHash())) {
      int count = user.getFailedLoginCount() + 1;
      if (count >= properties.lockout().maxFailures()) {
        user.setFailedLoginCount(0);
        user.setLockedUntil(now.plusMinutes(properties.lockout().minutes()));
      } else {
        user.setFailedLoginCount(count);
      }
      users.save(user);
      recordAttempt(normalized, ip, false);
      throw new ApiException(401, BAD_LOGIN, null);
    }
    if (user.isMustChangePassword()
        && user.getTempPasswordExpiresAt() != null
        && user.getTempPasswordExpiresAt().isBefore(now)) {
      recordAttempt(normalized, ip, false);
      throw new ApiException(
          401, "Temporary password expired. Ask the admin for a new one.", "TEMP_PASSWORD_EXPIRED");
    }
    user.setFailedLoginCount(0);
    user.setLockedUntil(null);
    users.save(user);
    recordAttempt(normalized, ip, true);
    if (user.isTotpEnabled()) {
      LoginChallenge challenge = new LoginChallenge();
      challenge.setId(UUID.randomUUID().toString());
      challenge.setUser(user);
      challenge.setExpiresAt(now.plusMinutes(5));
      challenge.setAttempts(0);
      challenges.save(challenge);
      return Map.of("twoFactorRequired", true, "challengeId", challenge.getId());
    }
    audit.record(
        user.getId(),
        user.getEmail(),
        "LOGIN",
        "user",
        String.valueOf(user.getId()),
        null,
        Map.of("roles", roleNames(user)),
        ip);
    return issueSession(user.getId(), response);
  }

  @Transactional
  public Map<String, Object> completeTwoFactor(
      String challengeId, String code, String ip, HttpServletResponse response) {
    LoginChallenge challenge =
        challenges.findFetched(challengeId == null ? "" : challengeId).orElse(null);
    LocalDateTime now = Time.now();
    if (challenge == null
        || challenge.getConsumedAt() != null
        || challenge.getExpiresAt().isBefore(now)) {
      throw new ApiException(401, "The code is incorrect", "TWO_FACTOR");
    }
    User user = challenge.getUser();
    if (challenge.getAttempts() >= 5) {
      challenge.setConsumedAt(now);
      challenges.save(challenge);
      throw new ApiException(401, "The code is incorrect", "TWO_FACTOR");
    }
    boolean valid = isTotp(user, code) || useRecoveryCode(user, code);
    if (!valid) {
      challenge.setAttempts(challenge.getAttempts() + 1);
      challenges.save(challenge);
      throw new ApiException(401, "The code is incorrect", "TWO_FACTOR");
    }
    challenge.setConsumedAt(now);
    challenges.save(challenge);
    audit.record(
        user.getId(),
        user.getEmail(),
        "LOGIN",
        "user",
        String.valueOf(user.getId()),
        null,
        Map.of("roles", roleNames(user), "twoFactor", true),
        ip);
    return issueSession(user.getId(), response);
  }

  @Transactional
  public Map<String, Object> refresh(String rawToken, String ip, HttpServletResponse response) {
    if (rawToken == null || rawToken.isBlank()) {
      throw new ApiException(401, "Authentication is required", null);
    }
    RefreshToken current = refreshTokens.findByTokenHash(Tokens.sha256(rawToken)).orElse(null);
    if (current == null) {
      throw new ApiException(401, "Authentication is required", null);
    }
    if (current.getRevokedAt() != null) {
      // Load user before revokeFamily — that update clears the persistence context.
      User revokedUser = current.getUser();
      Long revokedUserId = revokedUser.getId();
      boolean admin = adminSession(revokedUser);
      String familyId = current.getFamilyId();
      refreshTokens.revokeFamily(familyId, Time.now());
      if (!admin && refreshTokens.existsByUser_IdAndRevokedAtIsNull(revokedUserId)) {
        throw new ApiException(
            401,
            "Signed out because you logged in on another device",
            "SESSION_REPLACED");
      }
      throw new ApiException(401, "Authentication is required", null);
    }
    LocalDateTime now = Time.now();
    if (current.getExpiresAt().isBefore(now)) {
      throw new ApiException(401, "Authentication is required", null);
    }
    User user = current.getUser();
    if (user.getDisabledAt() != null) {
      throw new ApiException(401, "Authentication is required", null);
    }
    if (adminSession(user)) {
      if (current.getAbsoluteExpiresAt() != null && current.getAbsoluteExpiresAt().isBefore(now)) {
        throw new ApiException(401, "Authentication is required", null);
      }
      LocalDateTime lastUsed =
          current.getLastUsedAt() == null ? current.getCreatedAt() : current.getLastUsedAt();
      if (lastUsed.plusMinutes(properties.session().adminIdleMinutes()).isBefore(now)) {
        throw new ApiException(401, "Authentication is required", null);
      }
    }
    String nextRaw = Tokens.randomUrlToken();
    RefreshToken next = rotateToken(user, current, nextRaw, now);
    refreshTokens.save(next);
    current.setRevokedAt(now);
    current.setReplacedBy(next);
    refreshTokens.save(current);
    cookies.setSessionCookies(response, nextRaw);
    return Map.of(
        "accessToken",
        jwtService.issue(user.getId(), roleNames(user), current.getFamilyId()),
        "user",
        sessionView(user));
  }

  @Transactional
  public void logout(String rawToken) {
    if (rawToken == null || rawToken.isBlank()) {
      return;
    }
    refreshTokens
        .findByTokenHash(Tokens.sha256(rawToken))
        .ifPresent(token -> refreshTokens.revokeFamily(token.getFamilyId(), Time.now()));
  }

  public Map<String, Object> me(AuthUser principal) {
    User user =
        users
            .findById(principal.id())
            .orElseThrow(() -> new ApiException(401, "Authentication is required", null));
    return sessionView(user);
  }

  private Map<String, Object> sessionView(User user) {
    Map<String, Object> view = userView(user);
    if (adminSession(user)) {
      boolean superAdmin =
          user.getRoles().stream().anyMatch(role -> "SUPER_ADMIN".equals(role.getName()));
      Map<String, String> site = settings.adminSettings();
      Map<String, Object> caps = new LinkedHashMap<>();
      caps.put("canViewEnquiries", superAdmin || flag(site, "adminCanViewEnquiries"));
      caps.put("canViewStudentProgress", superAdmin || flag(site, "adminCanViewStudentProgress"));
      view.put("capabilities", caps);
    }
    return view;
  }

  private static boolean flag(Map<String, String> site, String key) {
    return Boolean.parseBoolean(site.getOrDefault(key, "false"));
  }

  @Transactional
  public Map<String, Object> changePassword(
      AuthUser principal,
      String currentPassword,
      String newPassword,
      String ip,
      HttpServletResponse response) {
    User user =
        users
            .findById(principal.id())
            .orElseThrow(() -> new ApiException(401, "Authentication is required", null));
    // Invite / admin reset already authenticated the user; do not re-require the temp password.
    if (!user.isMustChangePassword()) {
      if (currentPassword == null
          || currentPassword.isBlank()
          || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
        throw new ApiException(400, "Current password is incorrect", "PASSWORD");
      }
    }
    if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
      throw new ApiException(400, "Choose a different password", "PASSWORD");
    }
    commonPasswords.check(newPassword, user.getEmail());
    user.setPasswordHash(passwordEncoder.encode(newPassword));
    user.setMustChangePassword(false);
    user.setTempPasswordExpiresAt(null);
    if (user.getActivatedAt() == null) {
      user.setActivatedAt(Time.now());
    }
    users.save(user);
    refreshTokens.revokeForUser(user.getId(), Time.now());
    audit.record(
        user.getId(),
        user.getEmail(),
        "PASSWORD_CHANGE",
        "user",
        String.valueOf(user.getId()),
        null,
        Map.of("mustChangePassword", false),
        ip);
    return issueSession(user.getId(), response);
  }

  public Map<String, Object> setupTwoFactor(AuthUser principal) {
    User user =
        users
            .findById(principal.id())
            .orElseThrow(() -> new ApiException(401, "Authentication is required", null));
    if (user.isTotpEnabled()) {
      throw new ApiException(409, "Two-factor authentication is already enabled", null);
    }
    String secret = new DefaultSecretGenerator().generate();
    TotpCipher.Encrypted encrypted = totpCipher.encrypt(secret);
    TotpSecret row = totpSecrets.findById(user.getId()).orElseGet(TotpSecret::new);
    row.setUserId(user.getId());
    row.setIv(encrypted.iv());
    row.setCiphertext(encrypted.ciphertext());
    row.setEnabledAt(null);
    totpSecrets.save(row);
    QrData data =
        new QrData.Builder()
            .label(user.getEmail())
            .secret(secret)
            .issuer("QbitForce Learning")
            .algorithm(HashingAlgorithm.SHA1)
            .digits(6)
            .period(30)
            .build();
    try {
      ZxingPngQrGenerator generator = new ZxingPngQrGenerator();
      byte[] png = generator.generate(data);
      String dataUrl =
          "data:"
              + generator.getImageMimeType()
              + ";base64,"
              + Base64.getEncoder().encodeToString(png);
      return Map.of("otpauthUri", data.getUri(), "qrDataUrl", dataUrl);
    } catch (Exception exception) {
      throw new ApiException(500, "The two-factor setup image could not be created", null);
    }
  }

  @Transactional
  public Map<String, Object> enableTwoFactor(
      AuthUser principal, String code, String ip, HttpServletResponse response) {
    User user =
        users
            .findById(principal.id())
            .orElseThrow(() -> new ApiException(401, "Authentication is required", null));
    if (user.isTotpEnabled()) {
      throw new ApiException(409, "Two-factor authentication is already enabled", null);
    }
    TotpSecret row =
        totpSecrets
            .findById(user.getId())
            .orElseThrow(() -> new ApiException(400, "Start two-factor setup first", "TWO_FACTOR"));
    String secret = totpCipher.decrypt(row.getIv(), row.getCiphertext());
    if (!verifier.isValidCode(secret, code == null ? "" : code.trim())) {
      throw new ApiException(400, "The code is incorrect", "TWO_FACTOR");
    }
    user.setTotpEnabled(true);
    users.save(user);
    row.setEnabledAt(Time.now());
    totpSecrets.save(row);
    recoveryCodes.deleteForUser(user.getId());
    List<String> plain = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      String recovery = Tokens.recoveryCode();
      plain.add(recovery);
      RecoveryCode saved = new RecoveryCode();
      saved.setUser(user);
      saved.setCodeHash(Tokens.sha256(Tokens.normalizeRecoveryCode(recovery)));
      recoveryCodes.save(saved);
    }
    audit.record(
        user.getId(),
        user.getEmail(),
        "ENABLE_2FA",
        "user",
        String.valueOf(user.getId()),
        null,
        Map.of("totpEnabled", true),
        ip);
    Map<String, Object> body = new LinkedHashMap<>(issueSession(user.getId(), response));
    body.put("recoveryCodes", plain);
    return body;
  }

  @Transactional
  public Map<String, Object> issueSession(Long userId, HttpServletResponse response) {
    User user =
        users
            .findById(userId)
            .orElseThrow(() -> new ApiException(401, "Authentication is required", null));
    LocalDateTime now = Time.now();
    user.setLastLoginAt(now);
    users.save(user);
    // Students: one active device. Admins may keep multiple sessions.
    if (!adminSession(user)) {
      refreshTokens.revokeForUser(user.getId(), now);
    }
    String familyId = UUID.randomUUID().toString();
    String raw = Tokens.randomUrlToken();
    RefreshToken token = newSessionToken(user, familyId, raw, now);
    refreshTokens.save(token);
    cookies.setSessionCookies(response, raw);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("accessToken", jwtService.issue(user.getId(), roleNames(user), familyId));
    body.put("user", sessionView(user));
    return body;
  }

  private boolean isTotp(User user, String code) {
    if (code == null || !code.trim().matches("\\d{6}")) {
      return false;
    }
    return totpSecrets
        .findById(user.getId())
        .map(
            row ->
                verifier.isValidCode(
                    totpCipher.decrypt(row.getIv(), row.getCiphertext()), code.trim()))
        .orElse(false);
  }

  private boolean useRecoveryCode(User user, String code) {
    if (code == null) {
      return false;
    }
    String hash = Tokens.sha256(Tokens.normalizeRecoveryCode(code));
    for (RecoveryCode recovery : recoveryCodes.findByUserIdAndUsedAtIsNull(user.getId())) {
      if (recovery.getCodeHash().equals(hash)) {
        recovery.setUsedAt(Time.now());
        recoveryCodes.save(recovery);
        return true;
      }
    }
    return false;
  }

  @Transactional
  public Map<String, String> forgotPassword(String email, String ip) {
    String normalized = com.qbitforce.learning.users.Emails.normalize(email);
    users
        .findByEmail(normalized)
        .filter(user -> user.getDisabledAt() == null && user.getDeletedAt() == null)
        .ifPresent(user -> issueAuthToken(user, "RESET", 30, "reset-password"));
    return Map.of("message", GENERIC_ACCOUNT_MESSAGE);
  }

  @Transactional
  public Map<String, String> requestNewInvite(String email, String ip) {
    String normalized = com.qbitforce.learning.users.Emails.normalize(email);
    users
        .findByEmail(normalized)
        .filter(
            user ->
                user.getDisabledAt() == null
                    && user.getDeletedAt() == null
                    && user.getActivatedAt() == null)
        .ifPresent(user -> sendInvite(user, "system", ip));
    return Map.of("message", GENERIC_ACCOUNT_MESSAGE);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> tokenStatus(String rawToken) {
    AuthToken row = lookupValidToken(rawToken);
    User user = row.getUser();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("valid", true);
    body.put("purpose", row.getPurpose());
    body.put("email", user.getEmail());
    body.put("expiresAt", row.getExpiresAt());
    return body;
  }

  @Transactional
  public void setPasswordFromToken(String rawToken, String newPassword, String ip) {
    AuthToken row = lookupValidToken(rawToken);
    User user = row.getUser();
    if (user.getDisabledAt() != null) {
      throw new ApiException(400, "This link is not valid", "TOKEN");
    }
    commonPasswords.check(newPassword, user.getEmail());
    LocalDateTime now = Time.now();
    user.setPasswordHash(passwordEncoder.encode(newPassword));
    user.setMustChangePassword(false);
    if (user.getActivatedAt() == null) {
      user.setActivatedAt(now);
    }
    users.save(user);
    row.setUsedAt(now);
    authTokens.save(row);
    refreshTokens.revokeForUser(user.getId(), now);
    audit.record(
        user.getId(),
        user.getEmail(),
        "SET_PASSWORD",
        "user",
        String.valueOf(user.getId()),
        null,
        Map.of("purpose", row.getPurpose()),
        ip);
  }

  @Transactional
  public void sendInvite(User user, String actorEmail, String ip) {
    issueTemporaryPassword(user, null, actorEmail, ip, "INVITE");
  }

  /**
   * Sets a temporary password (generated or admin-supplied), stores only the Argon2id hash, and
   * returns the plaintext once for the admin dialog. Invite links stay behind inviteLinksEnabled.
   */
  @Transactional
  public Map<String, Object> inviteForAdminShare(User user, String actorEmail, String ip) {
    return issueTemporaryPassword(user, null, actorEmail, ip, "INVITE");
  }

  /**
   * Admin password reset for any account (including already activated). Stores only the Argon2id
   * hash, forces change at next login, revokes refresh tokens, leaves 2FA/activation/progress
   * untouched. Never emails the temporary password — admin sees it once in the share panel.
   */
  @Transactional
  public Map<String, Object> resetPasswordByAdministrator(
      User user, String requestedPassword, AuthUser actor, String ip, String auditAction) {
    if (actor.id().equals(user.getId())) {
      throw new ApiException(
          403, "Use Profile or super-admin recovery to change your own password", null);
    }
    Map<String, Object> share = new LinkedHashMap<>();
    share.put("email", user.getEmail());
    share.put("username", user.getEmail());
    share.put("loginUrl", properties.mail().baseUrl().replaceAll("/$", "") + "/login");
    String temporaryPassword;
    if (requestedPassword != null && !requestedPassword.isBlank()) {
      TemporaryPasswords.validate(requestedPassword);
      temporaryPassword = requestedPassword;
    } else {
      temporaryPassword = TemporaryPasswords.generate();
    }
    user.setPasswordHash(passwordEncoder.encode(temporaryPassword));
    user.setMustChangePassword(true);
    user.setTempPasswordExpiresAt(Time.now().plusDays(7));
    users.save(user);
    refreshTokens.revokeForUser(user.getId(), Time.now());
    audit.record(
        actor.id(),
        actor.email(),
        auditAction,
        "user",
        String.valueOf(user.getId()),
        null,
        Map.of("targetEmail", user.getEmail()),
        ip);
    mail.send(
        user.getEmail(),
        "Your password was reset by an administrator",
        "Your password was reset by an administrator.\n\n"
            + "Sign in at "
            + share.get("loginUrl")
            + " with the temporary password your administrator shared with you. "
            + "You must change it at first login. Valid for 7 days.");
    share.put("alreadyActivated", false);
    share.put("temporaryPassword", temporaryPassword);
    share.put("inviteLink", null);
    share.put("userId", user.getId());
    share.put(
        "message", "Valid for 7 days. They must change it at first login.");
    return share;
  }

  @Transactional
  public Map<String, Object> issueTemporaryPassword(
      User user, String requestedPassword, String actorEmail, String ip, String auditAction) {
    Map<String, Object> share = new LinkedHashMap<>();
    share.put("email", user.getEmail());
    share.put("username", user.getEmail());
    share.put("loginUrl", properties.mail().baseUrl().replaceAll("/$", "") + "/login");
    boolean forceTemp =
        "TEMP_PASSWORD_RESET".equals(auditAction) || "ADMIN_TEMP_PASSWORD_RESET".equals(auditAction);
    if (user.getActivatedAt() != null && !forceTemp && !"ADMIN_CREATE".equals(auditAction)) {
      share.put("alreadyActivated", true);
      share.put("temporaryPassword", null);
      share.put("inviteLink", null);
      share.put("userId", user.getId());
      share.put("canResetPassword", true);
      share.put(
          "message",
          "Account already activated. Access was granted; share the login email only.");
      return share;
    }
    String temporaryPassword;
    if (requestedPassword != null && !requestedPassword.isBlank()) {
      TemporaryPasswords.validate(requestedPassword);
      temporaryPassword = requestedPassword;
    } else {
      temporaryPassword = TemporaryPasswords.generate();
    }
    user.setPasswordHash(passwordEncoder.encode(temporaryPassword));
    user.setMustChangePassword(true);
    user.setTempPasswordExpiresAt(Time.now().plusDays(7));
    if (forceTemp) {
      user.setActivatedAt(null);
    }
    users.save(user);
    refreshTokens.revokeForUser(user.getId(), Time.now());
    boolean inviteLinks =
        Boolean.parseBoolean(
            settings.adminSettings().getOrDefault("inviteLinksEnabled", "false"));
    String link = null;
    if (inviteLinks) {
      link = issueAuthToken(user, "INVITE", 48 * 60, "set-password");
    }
    audit.record(
        user.getId(),
        actorEmail,
        auditAction,
        "user",
        String.valueOf(user.getId()),
        null,
        Map.of("shareCredentials", true, "inviteLink", inviteLinks),
        ip);
    StringBuilder mailBody = new StringBuilder();
    mailBody
        .append("Your course access is ready.\n\n")
        .append("Login email: ")
        .append(user.getEmail())
        .append("\nTemporary password: ")
        .append(temporaryPassword)
        .append("\nSign in: ")
        .append(share.get("loginUrl"))
        .append("\n\nShare this securely. You must change the password at first login. Valid for 7 days.");
    if (link != null) {
      mailBody
          .append("\n\nOr set a new password with this link (expires in 48 hours):\n")
          .append(link);
    }
    mail.send(user.getEmail(), "Your QbitForce course access", mailBody.toString());
    share.put("alreadyActivated", false);
    share.put("temporaryPassword", temporaryPassword);
    share.put("inviteLink", link);
    share.put(
        "message",
        "Share this securely. The student must change it at first login. Valid for 7 days.");
    return share;
  }

  private String issueAuthToken(User user, String purpose, int minutes, String path) {
    LocalDateTime now = Time.now();
    String raw = Tokens.randomUrlToken();
    AuthToken row = new AuthToken();
    row.setUser(user);
    row.setPurpose(purpose);
    row.setTokenHash(Tokens.sha256(raw));
    row.setExpiresAt(now.plusMinutes(minutes));
    authTokens.save(row);
    String link = properties.mail().baseUrl().replaceAll("/$", "") + "/" + path + "?token=" + raw;
    if (!"INVITE".equals(purpose)) {
      String subject = "Reset your password";
      mail.send(
          user.getEmail(),
          subject,
          subject + "\n\n" + link + "\n\nThis link expires in " + minutes + " minutes.");
    }
    return link;
  }

  private AuthToken lookupValidToken(String rawToken) {
    if (rawToken == null || rawToken.isBlank()) {
      throw new ApiException(400, "This link is not valid", "TOKEN");
    }
    AuthToken row =
        authTokens
            .findByTokenHash(Tokens.sha256(rawToken))
            .orElseThrow(() -> new ApiException(400, "This link is not valid", "TOKEN"));
    LocalDateTime now = Time.now();
    if (row.getUsedAt() != null || row.getExpiresAt().isBefore(now)) {
      throw new ApiException(400, "This link is not valid", "TOKEN");
    }
    return row;
  }

  private RefreshToken newSessionToken(User user, String familyId, String raw, LocalDateTime now) {
    RefreshToken token = new RefreshToken();
    token.setUser(user);
    token.setFamilyId(familyId);
    token.setTokenHash(Tokens.sha256(raw));
    token.setCreatedAt(now);
    token.setLastUsedAt(now);
    if (adminSession(user)) {
      token.setExpiresAt(now.plusMinutes(properties.session().adminIdleMinutes()));
      token.setAbsoluteExpiresAt(now.plusHours(properties.session().adminMaxHours()));
    } else {
      token.setExpiresAt(now.plusDays(properties.session().studentRefreshDays()));
      token.setAbsoluteExpiresAt(null);
    }
    return token;
  }

  private RefreshToken rotateToken(
      User user, RefreshToken current, String raw, LocalDateTime now) {
    RefreshToken token = new RefreshToken();
    token.setUser(user);
    token.setFamilyId(current.getFamilyId());
    token.setTokenHash(Tokens.sha256(raw));
    token.setCreatedAt(now);
    token.setLastUsedAt(now);
    if (adminSession(user)) {
      token.setExpiresAt(now.plusMinutes(properties.session().adminIdleMinutes()));
      token.setAbsoluteExpiresAt(
          current.getAbsoluteExpiresAt() == null
              ? now.plusHours(properties.session().adminMaxHours())
              : current.getAbsoluteExpiresAt());
    } else {
      token.setExpiresAt(now.plusDays(properties.session().studentRefreshDays()));
      token.setAbsoluteExpiresAt(null);
    }
    return token;
  }

  public static boolean adminSession(User user) {
    return user.getRoles().stream()
        .anyMatch(
            role ->
                "SUPER_ADMIN".equals(role.getName())
                    || "ADMIN".equals(role.getName())
                    || "COLLEGE_ADMIN".equals(role.getName()));
  }

  private void recordAttempt(String email, String ip, boolean success) {
    LoginAttempt attempt = new LoginAttempt();
    attempt.setEmail(email);
    attempt.setIp(ip);
    attempt.setSuccess(success);
    attempt.setCreatedAt(Time.now());
    attempts.save(attempt);
  }

  static List<String> roleNames(User user) {
    return user.getRoles().stream().map(role -> role.getName()).sorted().toList();
  }

  public static Map<String, Object> userView(User user) {
    Map<String, Object> view = new LinkedHashMap<>();
    view.put("id", user.getId());
    view.put("name", user.getName());
    view.put("email", user.getEmail());
    view.put("roles", roleNames(user));
    view.put("mustChangePassword", user.isMustChangePassword());
    view.put("twoFactorRequired", user.isTwoFactorRequired());
    view.put("totpEnabled", user.isTotpEnabled());
    view.put("activatedAt", user.getActivatedAt());
    return view;
  }

  public boolean superAdminRecoveryAvailable() {
    return properties.superadmin().recoveryEnabled();
  }

  @Transactional
  public Map<String, String> requestSuperAdminRecovery(String accountEmail, String ip) {
    if (!properties.superadmin().recoveryEnabled()) {
      audit.record(
          null,
          null,
          "SUPERADMIN_RECOVERY_REQUEST",
          "auth",
          "disabled",
          null,
          Map.of("enabled", false),
          ip);
      return Map.of("message", SUPERADMIN_RECOVERY_MESSAGE);
    }
    User target = resolveSuperAdminForRecovery(accountEmail);
    if (target != null) {
      LocalDateTime now = Time.now();
      authTokens.invalidateUnused(target.getId(), SUPERADMIN_RECOVERY_PURPOSE, now);
      String raw = Tokens.randomUrlToken();
      AuthToken row = new AuthToken();
      row.setUser(target);
      row.setPurpose(SUPERADMIN_RECOVERY_PURPOSE);
      row.setTokenHash(Tokens.sha256(raw));
      row.setExpiresAt(now.plusMinutes(15));
      authTokens.save(row);
      String link =
          properties.mail().baseUrl().replaceAll("/$", "")
              + "/superadmin-recovery?token="
              + raw;
      mail.send(
          properties.superadmin().recoveryEmailNormalized(), "SUPERADMIN_RECOVERY", link);
      audit.record(
          null,
          null,
          "SUPERADMIN_RECOVERY_REQUEST",
          "user",
          String.valueOf(target.getId()),
          null,
          Map.of("ip", ip == null ? "" : ip),
          ip);
    } else {
      audit.record(
          null,
          null,
          "SUPERADMIN_RECOVERY_REQUEST",
          "auth",
          "none",
          null,
          Map.of("ip", ip == null ? "" : ip),
          ip);
    }
    return Map.of("message", SUPERADMIN_RECOVERY_MESSAGE);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> superAdminRecoveryStatus(String rawToken) {
    try {
      AuthToken row = lookupValidRecoveryToken(rawToken);
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("valid", true);
      body.put("email", row.getUser().getEmail());
      body.put("expiresAt", row.getExpiresAt());
      return body;
    } catch (ApiException exception) {
      return Map.of("valid", false);
    }
  }

  @Transactional
  public Map<String, Object> completeSuperAdminRecovery(
      String rawToken, String newPassword, String ip, HttpServletResponse response) {
    AuthToken row = lookupValidRecoveryToken(rawToken);
    User user = row.getUser();
    commonPasswords.check(newPassword, user.getEmail());
    LocalDateTime now = Time.now();
    user.setPasswordHash(passwordEncoder.encode(newPassword));
    user.setMustChangePassword(false);
    user.setTempPasswordExpiresAt(null);
    user.setTwoFactorRequired(true);
    user.setTotpEnabled(false);
    user.setFailedLoginCount(0);
    user.setLockedUntil(null);
    users.save(user);
    recoveryCodes.deleteForUser(user.getId());
    totpSecrets.findById(user.getId()).ifPresent(totpSecrets::delete);
    refreshTokens.revokeForUser(user.getId(), now);
    row.setUsedAt(now);
    authTokens.save(row);
    audit.record(
        user.getId(),
        user.getEmail(),
        "SUPERADMIN_RECOVERY_COMPLETE",
        "user",
        String.valueOf(user.getId()),
        null,
        Map.of("twoFactorReset", true),
        ip);
    if (properties.superadmin().recoveryEnabled()) {
      mail.send(
          properties.superadmin().recoveryEmailNormalized(),
          "Super admin account recovered",
          "A super admin account was recovered at " + now);
    }
    Map<String, Object> body = new LinkedHashMap<>(issueSession(user.getId(), response));
    body.put("needsTwoFactorSetup", true);
    return body;
  }

  private User resolveSuperAdminForRecovery(String accountEmail) {
    List<User> active = users.findActiveSuperAdmins();
    if (active.isEmpty()) {
      return null;
    }
    if (accountEmail != null && !accountEmail.isBlank()) {
      String normalized = com.qbitforce.learning.users.Emails.normalize(accountEmail);
      return active.stream()
          .filter(user -> user.getEmail().equals(normalized))
          .findFirst()
          .orElse(active.getFirst());
    }
    return active.getFirst();
  }

  private AuthToken lookupValidRecoveryToken(String rawToken) {
    if (rawToken == null || rawToken.isBlank()) {
      throw new ApiException(400, "This link is not valid", "TOKEN");
    }
    AuthToken row =
        authTokens
            .findByTokenHash(Tokens.sha256(rawToken))
            .orElseThrow(() -> new ApiException(400, "This link is not valid", "TOKEN"));
    if (!SUPERADMIN_RECOVERY_PURPOSE.equals(row.getPurpose())) {
      throw new ApiException(400, "This link is not valid", "TOKEN");
    }
    LocalDateTime now = Time.now();
    if (row.getUsedAt() != null || row.getExpiresAt().isBefore(now)) {
      throw new ApiException(400, "This link is not valid", "TOKEN");
    }
    User user = row.getUser();
    if (user.getDeletedAt() != null
        || user.getDisabledAt() != null
        || user.getRoles().stream().noneMatch(role -> "SUPER_ADMIN".equals(role.getName()))) {
      throw new ApiException(400, "This link is not valid", "TOKEN");
    }
    return row;
  }
}
