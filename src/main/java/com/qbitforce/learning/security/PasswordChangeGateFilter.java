package com.qbitforce.learning.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.config.RequestIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Students with must_change_password may only hit change-password / logout / me / refresh until
 * they set a real password (mirrors admin SETUP_REQUIRED).
 */
@Component
public class PasswordChangeGateFilter extends OncePerRequestFilter {

  private final ObjectMapper objectMapper;

  public PasswordChangeGateFilter(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null
        && authentication.getPrincipal() instanceof AuthUser user
        && user.mustChangePassword()
        && user.hasRole("STUDENT")
        && !user.hasRole("SUPER_ADMIN")
        && !user.hasRole("ADMIN")
        && !allowed(request.getRequestURI(), request.getMethod())) {
      response.setStatus(403);
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("message", "Create your new password before continuing");
      body.put("reason", "PASSWORD_CHANGE_REQUIRED");
      body.put("requestId", MDC.get(RequestIdFilter.MDC_KEY));
      objectMapper.writeValue(response.getWriter(), body);
      return;
    }
    filterChain.doFilter(request, response);
  }

  private static boolean allowed(String path, String method) {
    if ("/api/auth/change-password".equals(path) && "POST".equalsIgnoreCase(method)) {
      return true;
    }
    if ("/api/auth/logout".equals(path) && "POST".equalsIgnoreCase(method)) {
      return true;
    }
    if ("/api/auth/refresh".equals(path) && "POST".equalsIgnoreCase(method)) {
      return true;
    }
    if ("/api/auth/me".equals(path) && "GET".equalsIgnoreCase(method)) {
      return true;
    }
    return false;
  }
}
