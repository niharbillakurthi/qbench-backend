package com.qbitforce.learning.search;

import com.qbitforce.learning.security.ClientIp;
import com.qbitforce.learning.security.RateLimiterService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SearchController {

  private final SearchIndexService search;
  private final RateLimiterService rateLimiter;

  public SearchController(SearchIndexService search, RateLimiterService rateLimiter) {
    this.search = search;
    this.rateLimiter = rateLimiter;
  }

  @GetMapping("/api/public/search")
  public Map<String, Object> search(@RequestParam("q") String q, HttpServletRequest http) {
    rateLimiter.checkSearch(ClientIp.from(http));
    return search.search(q);
  }
}
