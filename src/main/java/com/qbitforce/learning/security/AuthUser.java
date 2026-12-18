package com.qbitforce.learning.security;

import com.qbitforce.learning.users.User;
import java.util.Collection;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

public record AuthUser(
    Long id,
    String email,
    String name,
    List<String> roles,
    boolean setupRequired,
    boolean mustChangePassword)
    implements UserDetails {

  public static AuthUser from(User user) {
    List<String> roles = user.getRoles().stream().map(role -> role.getName()).sorted().toList();
    boolean setupRequired =
        user.isMustChangePassword() || (user.isTwoFactorRequired() && !user.isTotpEnabled());
    return new AuthUser(
        user.getId(),
        user.getEmail(),
        user.getName(),
        roles,
        setupRequired,
        user.isMustChangePassword());
  }

  public boolean hasRole(String role) {
    return roles.contains(role);
  }

  @Override
  public Collection<? extends GrantedAuthority> getAuthorities() {
    return roles.stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
  }

  @Override
  public String getPassword() {
    return "";
  }

  @Override
  public String getUsername() {
    return email;
  }

  @Override
  public boolean isAccountNonExpired() {
    return true;
  }

  @Override
  public boolean isAccountNonLocked() {
    return true;
  }

  @Override
  public boolean isCredentialsNonExpired() {
    return true;
  }

  @Override
  public boolean isEnabled() {
    return true;
  }
}
