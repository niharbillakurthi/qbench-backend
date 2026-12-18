package com.qbitforce.learning.auth;

import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import com.qbitforce.learning.security.RateLimiterService;
import com.qbitforce.learning.security.TurnstileVerifier;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

  private final AuthService authService;
  private final CookieService cookies;
  private final RateLimiterService rateLimiter;
  private final TurnstileVerifier turnstile;

  public AuthController(
      AuthService authService,
      CookieService cookies,
      RateLimiterService rateLimiter,
      TurnstileVerifier turnstile) {
    this.authService = authService;
    this.cookies = cookies;
    this.rateLimiter = rateLimiter;
    this.turnstile = turnstile;
  }

  @PostMapping("/login")
  public Map<String, Object> login(
      @Valid @RequestBody LoginRequest request,
      HttpServletRequest http,
      HttpServletResponse response) {
    String email = request.email().trim().toLowerCase();
    rateLimiter.checkLogin(ClientIp.from(http), email);
    return authService.login(email, request.password(), ClientIp.from(http), response);
  }

  @PostMapping("/login/2fa")
  public Map<String, Object> twoFactor(
      @Valid @RequestBody TwoFactorRequest request,
      HttpServletRequest http,
      HttpServletResponse response) {
    rateLimiter.checkTwoFactor(ClientIp.from(http));
    return authService.completeTwoFactor(
        request.challengeId(), request.code(), ClientIp.from(http), response);
  }

  @PostMapping("/refresh")
  public Map<String, Object> refresh(HttpServletRequest http, HttpServletResponse response) {
    cookies.requireCsrf(http);
    rateLimiter.checkRefresh(ClientIp.from(http));
    return authService.refresh(
        cookies.read(http, CookieService.REFRESH), ClientIp.from(http), response);
  }

  @PostMapping("/logout")
  public ResponseEntity<Void> logout(HttpServletRequest http, HttpServletResponse response) {
    cookies.requireCsrf(http);
    authService.logout(cookies.read(http, CookieService.REFRESH));
    cookies.clearRefresh(response);
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/me")
  public Map<String, Object> me(@AuthenticationPrincipal AuthUser user) {
    return authService.me(user);
  }

  @PostMapping("/change-password")
  public Map<String, Object> changePassword(
      @AuthenticationPrincipal AuthUser user,
      @Valid @RequestBody ChangePasswordRequest request,
      HttpServletRequest http,
      HttpServletResponse response) {
    rateLimiter.checkPasswordChange(ClientIp.from(http), user.id());
    return authService.changePassword(
        user, request.currentPassword(), request.newPassword(), ClientIp.from(http), response);
  }

  @GetMapping("/2fa/setup")
  public Map<String, Object> setup(
      @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
    rateLimiter.checkTwoFactorSetup(ClientIp.from(http), user.id());
    return authService.setupTwoFactor(user);
  }

  @PostMapping("/forgot-password")
  public Map<String, String> forgotPassword(
      @Valid @RequestBody ForgotPasswordRequest request, HttpServletRequest http) {
    String email = request.email().trim().toLowerCase();
    rateLimiter.checkForgotPassword(ClientIp.from(http), email);
    return authService.forgotPassword(email, ClientIp.from(http));
  }

  @PostMapping("/reset-password")
  public ResponseEntity<Void> resetPassword(
      @Valid @RequestBody SetPasswordRequest request, HttpServletRequest http) {
    authService.setPasswordFromToken(
        request.token(), request.password(), ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/set-password")
  public ResponseEntity<Void> setPassword(
      @Valid @RequestBody SetPasswordRequest request, HttpServletRequest http) {
    authService.setPasswordFromToken(
        request.token(), request.password(), ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/invite/request-new")
  public Map<String, String> requestNewInvite(
      @Valid @RequestBody ForgotPasswordRequest request, HttpServletRequest http) {
    String email = request.email().trim().toLowerCase();
    rateLimiter.checkForgotPassword(ClientIp.from(http), email);
    return authService.requestNewInvite(email, ClientIp.from(http));
  }

  @GetMapping("/invite/status")
  public Map<String, Object> inviteStatus(@org.springframework.web.bind.annotation.RequestParam String token) {
    return authService.tokenStatus(token);
  }

  @PostMapping("/2fa/enable")
  public Map<String, Object> enable(
      @AuthenticationPrincipal AuthUser user,
      @Valid @RequestBody EnableTwoFactorRequest request,
      HttpServletRequest http,
      HttpServletResponse response) {
    rateLimiter.checkTwoFactorSetup(ClientIp.from(http), user.id());
    return authService.enableTwoFactor(user, request.code(), ClientIp.from(http), response);
  }

  @GetMapping("/superadmin-recovery/available")
  public Map<String, Boolean> superAdminRecoveryAvailable() {
    return Map.of("available", authService.superAdminRecoveryAvailable());
  }

  @PostMapping("/superadmin-recovery")
  public Map<String, String> requestSuperAdminRecovery(
      @RequestBody(required = false) SuperAdminRecoveryRequest request, HttpServletRequest http) {
    String ip = ClientIp.from(http);
    rateLimiter.checkSuperAdminRecovery(ip);
    SuperAdminRecoveryRequest body =
        request == null ? new SuperAdminRecoveryRequest(null, null) : request;
    turnstile.verify(body.turnstileToken(), ip);
    return authService.requestSuperAdminRecovery(body.accountEmail(), ip);
  }

  @GetMapping("/superadmin-recovery/status")
  public Map<String, Object> superAdminRecoveryStatus(@RequestParam String token) {
    return authService.superAdminRecoveryStatus(token);
  }

  @PostMapping("/superadmin-recovery/complete")
  public Map<String, Object> completeSuperAdminRecovery(
      @Valid @RequestBody SetPasswordRequest request,
      HttpServletRequest http,
      HttpServletResponse response) {
    return authService.completeSuperAdminRecovery(
        request.token(), request.password(), ClientIp.from(http), response);
  }

  public record LoginRequest(
      @NotBlank @Email @Size(max = 255) String email, @NotBlank @Size(max = 200) String password) {}

  public record TwoFactorRequest(
      @NotBlank @Size(max = 64) String challengeId, @NotBlank @Size(max = 32) String code) {}

  public record ChangePasswordRequest(
      @Size(max = 200) String currentPassword,
      @NotBlank @Size(min = 10, max = 200) String newPassword) {}

  public record ForgotPasswordRequest(@NotBlank @Email @Size(max = 255) String email) {}

  public record SetPasswordRequest(
      @NotBlank @Size(max = 512) String token,
      @NotBlank @Size(min = 10, max = 200) String password) {}

  public record EnableTwoFactorRequest(@NotBlank @Size(min = 6, max = 8) String code) {}

  public record SuperAdminRecoveryRequest(
      @Email @Size(max = 255) String accountEmail, @Size(max = 2048) String turnstileToken) {}
}
