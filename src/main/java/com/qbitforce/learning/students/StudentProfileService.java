package com.qbitforce.learning.students;

import com.qbitforce.learning.auth.AuthService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.users.RefreshTokenRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import com.qbitforce.learning.config.Time;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StudentProfileService {

  private final UserRepository users;
  private final RefreshTokenRepository refreshTokens;
  private final AuthService auth;

  public StudentProfileService(
      UserRepository users, RefreshTokenRepository refreshTokens, AuthService auth) {
    this.users = users;
    this.refreshTokens = refreshTokens;
    this.auth = auth;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> profile(AuthUser principal) {
    User user = requireStudent(principal);
    return AuthService.userView(user);
  }

  @Transactional
  public Map<String, Object> updateName(AuthUser principal, String name) {
    User user = requireStudent(principal);
    user.setName(name.trim());
    users.save(user);
    return AuthService.userView(user);
  }

  @Transactional
  public void revokeAllSessions(AuthUser principal) {
    refreshTokens.revokeForUser(principal.id(), Time.now());
  }

  @Transactional
  public Map<String, Object> changePassword(
      AuthUser principal,
      String currentPassword,
      String newPassword,
      String ip,
      HttpServletResponse response) {
    User user = requireStudent(principal);
    if (!user.getId().equals(principal.id())) {
      throw new ApiException(403, "You do not have access to this resource", null);
    }
    return auth.changePassword(principal, currentPassword, newPassword, ip, response);
  }

  private User requireStudent(AuthUser principal) {
    User user =
        users
            .findById(principal.id())
            .orElseThrow(() -> new ApiException(401, "Authentication is required", null));
    if (!principal.hasRole("STUDENT")) {
      throw new ApiException(403, "You do not have access to this resource", null);
    }
    return user;
  }
}