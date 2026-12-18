package com.qbitforce.learning.site;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SitePublicController {

  private final SiteService site;

  public SitePublicController(SiteService site) {
    this.site = site;
  }

  @GetMapping("/api/public/site/pages/{slug}")
  public Map<String, Object> page(@PathVariable String slug) {
    return site.publicPage(slug);
  }

  @GetMapping("/api/public/site/resources")
  public List<Map<String, Object>> resources() {
    return site.listResourcesPublic();
  }
}
