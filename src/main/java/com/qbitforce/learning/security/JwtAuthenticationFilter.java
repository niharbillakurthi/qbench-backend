package com.qbitforce.learning.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.auth.AuthService;
import com.qbitforce.learning.config.ApiExceptionHandler;
import com.qbitforce.learning.users.RefreshTokenRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

  private final JwtService jwtService;
  private final UserRepository users;
  private final RefreshTokenRepository refreshTokens;
  private final ObjectMapper objectMapper;

  public JwtAuthenticationFilter(
      JwtService jwtService,
      UserRepository users,
      RefreshTokenRepository refreshTokens,
      ObjectMapper objectMapper) {
    this.jwtService = jwtService;
    this.users = users;
    this.refreshTokens = refreshTokens;
    this.objectMapper = objectMapper;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String header = request.getHeader("Authorization");
    if (header != null && header.startsWith("Bearer ")) {
      String token = header.substring(7).trim();
      try {
        Claims claims = jwtService.parse(token);
        Long userId = Long.valueOf(claims.getSubject());
        String sid = String.valueOf(claims.get("sid"));
        User user = users.findById(userId).orElse(null);
        if (user != null && user.getDisabledAt() == null) {
          boolean familyActive = refreshTokens.existsByFamilyIdAndRevokedAtIsNull(sid);
          if (!familyActive) {
            if (!AuthService.adminSession(user)
                && refreshTokens.existsByUser_IdAndRevokedAtIsNull(user.getId())) {
              writeSessionReplaced(response);
              return;
            }
            SecurityContextHolder.clearContext();
          } else {
            AuthUser principal = AuthUser.from(user);
            var authentication =
                new UsernamePasswordAuthenticationToken(
                    principal, null, principal.getAuthorities());
            SecurityContextHolder.getContext().setAuthentication(authentication);
          }
        }
      } catch (RuntimeException ignored) {
        SecurityContextHolder.clearContext();
      }
    }
    filterChain.doFilter(request, response);
  }

  private void writeSessionReplaced(HttpServletResponse response) throws IOException {
    if (response.isCommitted()) {
      return;
    }
    response.setStatus(401);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    objectMapper.writeValue(
        response.getWriter(),
        ApiExceptionHandler.body(
                401,
                "Signed out because you logged in on another device",
                "SESSION_REPLACED")
            .getBody());
  }
}
