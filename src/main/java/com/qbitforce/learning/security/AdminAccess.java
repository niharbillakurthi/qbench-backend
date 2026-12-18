package com.qbitforce.learning.security;

import com.qbitforce.learning.settings.SettingsService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** SpEL-friendly checks for content ADMIN vs SUPER_ADMIN. */
@Component("adminAccess")
public class AdminAccess {

  private final SettingsService settings;

  public AdminAccess(SettingsService settings) {
    this.settings = settings;
  }

  public boolean canViewEnquiries() {
    AuthUser user = current();
    if (user == null) {
      return false;
    }
    if (user.hasRole("SUPER_ADMIN")) {
      return true;
    }
    return user.hasRole("ADMIN") && flag("adminCanViewEnquiries");
  }

  public boolean canViewStudentProgress() {
    AuthUser user = current();
    if (user == null) {
      return false;
    }
    if (user.hasRole("SUPER_ADMIN")) {
      return true;
    }
    return user.hasRole("ADMIN") && flag("adminCanViewStudentProgress");
  }

  /** Feedback comments show names only when student-progress access is on (or super admin). */
  public boolean canSeeStudentNames() {
    return canViewStudentProgress();
  }

  private boolean flag(String key) {
    return Boolean.parseBoolean(settings.adminSettings().getOrDefault(key, "false"));
  }

  private static AuthUser current() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getPrincipal() instanceof AuthUser user) {
      return user;
    }
    return null;
  }
}
