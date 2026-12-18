package com.qbitforce.learning.keywords;

import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
public class KeywordController {

  private final KeywordService keywords;

  public KeywordController(KeywordService keywords) {
    this.keywords = keywords;
  }

  @GetMapping("/api/admin/keywords")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public List<Map<String, Object>> list(@RequestParam(required = false) String q) {
    return keywords.list(q);
  }

  @GetMapping("/api/admin/keywords/{id}")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> get(@PathVariable Long id) {
    return keywords.get(id);
  }

  @PostMapping("/api/admin/keywords")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> create(
      @AuthenticationPrincipal AuthUser actor,
      @RequestBody Map<String, Object> body,
      HttpServletRequest http) {
    return keywords.create(actor, body, ClientIp.from(http));
  }

  @PutMapping("/api/admin/keywords/{id}")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> update(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @RequestBody Map<String, Object> body,
      HttpServletRequest http) {
    return keywords.update(actor, id, body, ClientIp.from(http));
  }

  @PostMapping("/api/admin/keywords/import/preview")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> preview(@RequestBody List<Map<String, String>> rows) {
    return keywords.dryRunImport(rows);
  }

  @PostMapping("/api/admin/keywords/import")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> importRows(
      @AuthenticationPrincipal AuthUser actor,
      @RequestBody List<Map<String, String>> rows,
      HttpServletRequest http) {
    return keywords.importRows(actor, rows, ClientIp.from(http));
  }
}
