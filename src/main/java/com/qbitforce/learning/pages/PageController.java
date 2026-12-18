package com.qbitforce.learning.pages;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
public class PageController {

  private final PageService pages;
  private final ObjectMapper json;

  public PageController(PageService pages, ObjectMapper json) {
    this.pages = pages;
    this.json = json;
  }

  @GetMapping("/api/admin/pages")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public List<Map<String, Object>> list() {
    return pages.list();
  }

  @GetMapping("/api/admin/pages/{id}")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> get(@PathVariable Long id) {
    return pages.get(id);
  }

  @PostMapping("/api/admin/pages")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> create(
      @AuthenticationPrincipal AuthUser actor,
      @RequestBody Map<String, String> body,
      HttpServletRequest http) {
    return pages.create(actor, body.get("title"), ClientIp.from(http));
  }

  @PutMapping("/api/admin/pages/{id}")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> update(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @RequestBody Map<String, Object> body,
      HttpServletRequest http) {
    return pages.update(actor, id, body, ClientIp.from(http));
  }

  @PutMapping("/api/admin/pages/{id}/content/draft")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> draft(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @RequestBody Map<String, Object> body,
      HttpServletRequest http) {
    Integer rowVersion = body.get("rowVersion") instanceof Number n ? n.intValue() : null;
    Object raw = body.getOrDefault("blocks", List.of());
    List<JsonNode> nodes = new ArrayList<>();
    if (raw instanceof List<?> list) {
      for (Object item : list) {
        nodes.add(json.valueToTree(item));
      }
    }
    return pages.saveDraft(actor, id, rowVersion, nodes, ClientIp.from(http));
  }

  @PostMapping("/api/admin/pages/{id}/content/publish")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> publish(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    return pages.publish(actor, id, ClientIp.from(http));
  }

  @PostMapping("/api/admin/pages/reorder")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public void reorder(
      @AuthenticationPrincipal AuthUser actor,
      @RequestBody Map<String, List<Long>> body,
      HttpServletRequest http) {
    pages.reorder(actor, body.getOrDefault("ids", List.of()), ClientIp.from(http));
  }

  @GetMapping("/api/public/pages/{slug}")
  public Map<String, Object> publicPage(@PathVariable String slug) {
    return pages.publicBySlug(slug);
  }

  @GetMapping("/api/public/nav-pages")
  public Map<String, Object> nav() {
    return pages.nav();
  }
}
