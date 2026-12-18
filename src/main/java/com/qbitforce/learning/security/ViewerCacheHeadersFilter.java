package com.qbitforce.learning.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collection;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ensures viewer-specific API responses advertise Vary: Authorization even when CORS
 * also sets Vary: Origin (which can otherwise leave a single Vary value).
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class ViewerCacheHeadersFilter extends OncePerRequestFilter {

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    filterChain.doFilter(request, response);
    String path = request.getRequestURI();
    if (!needsAuthVary(path)) {
      return;
    }
    Collection<String> vary = response.getHeaders(HttpHeaders.VARY);
    boolean hasAuth =
        vary != null && vary.stream().anyMatch(value -> value.equalsIgnoreCase(HttpHeaders.AUTHORIZATION));
    if (!hasAuth) {
      response.addHeader(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION);
    }
  }

  private static boolean needsAuthVary(String path) {
    if (path == null) {
      return false;
    }
    if (path.startsWith("/api/student/me/") || path.startsWith("/api/student/access/")) {
      return true;
    }
    if (path.matches("/api/public/courses/[^/]+(/modules/by-path/.*)?")) {
      return true;
    }
    return path.startsWith("/api/media/");
  }
}
