package com.qbitforce.learning.site;

import com.fasterxml.jackson.databind.JsonNode;
import com.qbitforce.learning.security.AuthUser;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SiteAdminController {

  private final SiteService site;

  public SiteAdminController(SiteService site) {
    this.site = site;
  }

  @GetMapping("/api/admin/site/pages")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public List<Map<String, Object>> listPages() {
    return site.listPages();
  }

  @GetMapping("/api/admin/site/pages/{slug}")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> getPage(@PathVariable String slug) {
    return site.getPage(slug);
  }

  @PutMapping("/api/admin/site/pages/{slug}")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> savePage(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable String slug,
      @RequestBody Map<String, JsonNode> body) {
    return site.savePage(actor, slug, body.get("content"));
  }

  @GetMapping("/api/admin/site/resources")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public List<Map<String, Object>> listResources() {
    return site.listResourcesAdmin();
  }

  @PostMapping("/api/admin/site/resources")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> createResource(@RequestBody Map<String, Object> body) {
    return site.createResource(body);
  }

  @PutMapping("/api/admin/site/resources/{id}")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> updateResource(
      @PathVariable Long id, @RequestBody Map<String, Object> body) {
    return site.updateResource(id, body);
  }

  @DeleteMapping("/api/admin/site/resources/{id}")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> deleteResource(@PathVariable Long id) {
    site.deleteResource(id);
    return Map.of("ok", true);
  }
}
