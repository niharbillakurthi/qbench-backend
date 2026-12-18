package com.qbitforce.learning.admins;

import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@RequestMapping("/api/admin/admins")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class AdminAccountsController {

  private final AdminAccountsService admins;

  public AdminAccountsController(AdminAccountsService admins) {
    this.admins = admins;
  }

  @GetMapping
  public Map<String, Object> list() {
    return admins.listWithMeta();
  }

  @PostMapping
  public Map<String, Object> create(
      @AuthenticationPrincipal AuthUser actor,
      @Valid @RequestBody CreateAdminRequest request,
      HttpServletRequest http) {
    return admins.create(actor, request.email(), request.name(), ClientIp.from(http));
  }

  @PutMapping("/{id}/disabled")
  public Map<String, Object> disabled(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @RequestBody DisabledRequest request,
      HttpServletRequest http) {
    return admins.setDisabled(actor, id, request.disabled(), ClientIp.from(http));
  }

  @PostMapping("/{id}/reset-temporary-password")
  public Map<String, Object> resetTemporaryPassword(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @RequestBody(required = false) TempPasswordRequest request,
      HttpServletRequest http) {
    String password = request == null ? null : request.temporaryPassword();
    return admins.resetTemporaryPassword(actor, id, password, ClientIp.from(http));
  }

  @PostMapping("/{id}/reset-2fa")
  public ResponseEntity<Void> resetTwoFactor(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    admins.resetTwoFactor(actor, id, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/{id}/revoke-sessions")
  public ResponseEntity<Void> revokeSessions(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    admins.revokeSessions(actor, id, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  public record CreateAdminRequest(
      @NotBlank @Email @Size(max = 255) String email,
      @NotBlank @Size(max = 120) String name) {}

  public record DisabledRequest(boolean disabled) {}

  public record TempPasswordRequest(@Size(max = 200) String temporaryPassword) {}
}
