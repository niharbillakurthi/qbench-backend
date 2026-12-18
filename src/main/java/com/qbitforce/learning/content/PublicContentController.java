package com.qbitforce.learning.content;

import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.settings.SettingsService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@RequestMapping("/api/public")
public class PublicContentController {

  private final ContentService content;
  private final CourseService courses;
  private final SettingsService settings;

  public PublicContentController(
      ContentService content, CourseService courses, SettingsService settings) {
    this.content = content;
    this.courses = courses;
    this.settings = settings;
  }

  @GetMapping("/settings")
  public ResponseEntity<Map<String, String>> settings() {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.maxAge(5, TimeUnit.MINUTES).cachePublic())
        .body(settings.publicSettings());
  }

  @GetMapping("/courses")
  public ResponseEntity<List<Map<String, Object>>> courses() {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.maxAge(1, TimeUnit.MINUTES).cachePublic())
        .body(courses.publicList());
  }

  @GetMapping("/courses/{slug}")
  public ResponseEntity<Map<String, Object>> course(
      @PathVariable String slug,
      HttpServletRequest request,
      @AuthenticationPrincipal AuthUser viewer) {
    return withSlugRedirect(
        slug,
        request,
        resolved ->
            viewerPrivate(ResponseEntity.ok(content.publicTree(resolved, viewer))));
  }

  @GetMapping("/courses/{slug}/modules/by-path/**")
  public ResponseEntity<Map<String, Object>> byPath(
      @PathVariable String slug,
      HttpServletRequest request,
      @AuthenticationPrincipal AuthUser viewer) {
    String marker = "/modules/by-path/";
    String uri = request.getRequestURI();
    int at = uri.indexOf(marker);
    String path = at < 0 ? "" : uri.substring(at + marker.length());
    return withSlugRedirect(
        slug,
        request,
        resolved -> viewerPrivate(ResponseEntity.ok(content.byPath(resolved, path, viewer))));
  }

  private static ResponseEntity<Map<String, Object>> viewerPrivate(
      ResponseEntity<Map<String, Object>> response) {
    return ResponseEntity.status(response.getStatusCode())
        .headers(response.getHeaders())
        .cacheControl(CacheControl.noStore().cachePrivate())
        .header(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION)
        .body(response.getBody());
  }

  private ResponseEntity<Map<String, Object>> withSlugRedirect(
      String slug,
      HttpServletRequest request,
      Function<String, ResponseEntity<Map<String, Object>>> action) {
    Optional<String> redirect = courses.redirectSlug(slug);
    if (redirect.isPresent()) {
      String target = publicLocation(request, redirect.get());
      return ResponseEntity.status(HttpStatus.MOVED_PERMANENTLY)
          .header(HttpHeaders.LOCATION, target)
          .build();
    }
    return action.apply(slug);
  }

  private static String publicLocation(HttpServletRequest request, String slug) {
    String uri = request.getRequestURI();
    int coursesAt = uri.indexOf("/courses/");
    String prefix = coursesAt >= 0 ? uri.substring(0, coursesAt + "/courses/".length()) : uri;
    String suffix = "";
    int slugEnd = uri.indexOf("/", coursesAt + "/courses/".length());
    if (slugEnd >= 0) {
      suffix = uri.substring(slugEnd);
    }
    return prefix + slug + suffix;
  }
}
