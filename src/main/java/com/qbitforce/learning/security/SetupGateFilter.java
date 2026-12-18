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

@Component
public class SetupGateFilter extends OncePerRequestFilter {

  private final ObjectMapper objectMapper;

  public SetupGateFilter(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String path = request.getRequestURI();
    if ((path.startsWith("/api/admin") || path.startsWith("/api/college"))
        && SecurityContextHolder.getContext().getAuthentication() != null
        && SecurityContextHolder.getContext().getAuthentication().getPrincipal()
            instanceof AuthUser user
        && user.setupRequired()) {
      response.setStatus(403);
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("message", "Finish password and two-factor setup before using the admin panel");
      body.put("reason", "SETUP_REQUIRED");
      body.put("requestId", MDC.get(RequestIdFilter.MDC_KEY));
      objectMapper.writeValue(response.getWriter(), body);
      return;
    }
    filterChain.doFilter(request, response);
  }
}
