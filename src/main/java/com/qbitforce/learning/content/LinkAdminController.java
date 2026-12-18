package com.qbitforce.learning.content;

import com.qbitforce.learning.pages.PageService;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.RateLimiterService;
import jakarta.servlet.http.HttpServletRequest;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
public class LinkAdminController {

  private final CourseRepository courses;
  private final CourseNodeRepository nodes;
  private final PageService pages;
  private final ContentService content;
  private final RateLimiterService rateLimiter;

  public LinkAdminController(
      CourseRepository courses,
      CourseNodeRepository nodes,
      PageService pages,
      ContentService content,
      RateLimiterService rateLimiter) {
    this.courses = courses;
    this.nodes = nodes;
    this.pages = pages;
    this.content = content;
    this.rateLimiter = rateLimiter;
  }

  @GetMapping("/api/admin/links/modules")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public List<Map<String, Object>> modules(@RequestParam(required = false) String q) {
    String query = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
    List<Map<String, Object>> rows = new ArrayList<>();
    for (CourseNode node : nodes.findAll()) {
      if (node.getDeletedAt() != null) {
        continue;
      }
      String label = node.getCourse().getTitle() + " › " + node.getTitle();
      if (!query.isBlank() && !label.toLowerCase(Locale.ROOT).contains(query)) {
        continue;
      }
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("id", node.getId());
      row.put("kind", "module");
      row.put("title", label);
      row.put("courseId", node.getCourse().getId());
      rows.add(row);
      if (rows.size() >= 40) {
        break;
      }
    }
    return rows;
  }

  @GetMapping("/api/admin/links/courses")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public List<Map<String, Object>> courseLinks(@RequestParam(required = false) String q) {
    String query = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
    return courses.findAll().stream()
        .filter(c -> c.getDeletedAt() == null)
        .filter(
            c -> query.isBlank() || c.getTitle().toLowerCase(Locale.ROOT).contains(query))
        .limit(40)
        .map(
            c -> {
              Map<String, Object> row = new LinkedHashMap<>();
              row.put("id", c.getId());
              row.put("kind", "course");
              row.put("title", c.getTitle());
              return row;
            })
        .toList();
  }

  @GetMapping("/api/admin/links/pages")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public List<Map<String, Object>> pageLinks(@RequestParam(required = false) String q) {
    String query = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
    return pages.list().stream()
        .filter(
            p ->
                query.isBlank()
                    || String.valueOf(p.get("title")).toLowerCase(Locale.ROOT).contains(query))
        .limit(40)
        .map(
            p -> {
              Map<String, Object> row = new LinkedHashMap<>();
              row.put("id", p.get("id"));
              row.put("kind", "page");
              row.put("title", p.get("title"));
              return row;
            })
        .toList();
  }

  @GetMapping("/api/admin/courses/{courseId}/modules/{moduleId}/link-check")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> linkCheck(
      @PathVariable Long courseId, @PathVariable Long moduleId) {
    return content.linkCheck(courseId, moduleId);
  }

  @PostMapping("/api/admin/links/probe")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> probe(
      @AuthenticationPrincipal AuthUser actor,
      @RequestBody Map<String, String> body,
      HttpServletRequest http) {
    rateLimiter.checkLinkProbe(actor.id());
    String href = body.getOrDefault("href", "");
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("href", href);
    try {
      URI uri = URI.create(href);
      String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
      if (!scheme.equals("http") && !scheme.equals("https")) {
        result.put("ok", false);
        result.put("error", "Only http/https");
        return result;
      }
      InetAddress address = InetAddress.getByName(uri.getHost());
      if (address.isAnyLocalAddress()
          || address.isLoopbackAddress()
          || address.isLinkLocalAddress()
          || address.isSiteLocalAddress()) {
        result.put("ok", false);
        result.put("error", "Private IP blocked");
        return result;
      }
      HttpURLConnection connection = (HttpURLConnection) new URL(href).openConnection();
      connection.setInstanceFollowRedirects(false);
      connection.setConnectTimeout(5000);
      connection.setReadTimeout(5000);
      connection.setRequestMethod("HEAD");
      int code = connection.getResponseCode();
      result.put("ok", code >= 200 && code < 400);
      result.put("status", code);
    } catch (Exception exception) {
      result.put("ok", false);
      result.put("error", exception.getMessage());
    }
    return result;
  }
}
