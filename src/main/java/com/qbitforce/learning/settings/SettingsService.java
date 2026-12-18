package com.qbitforce.learning.settings;

import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.ContentService;
import com.qbitforce.learning.security.AuthUser;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettingsService {

  private final SiteSettingRepository repository;
  private final AuditService audit;
  private final CacheManager cacheManager;

  public SettingsService(
      SiteSettingRepository repository, AuditService audit, CacheManager cacheManager) {
    this.repository = repository;
    this.audit = audit;
    this.cacheManager = cacheManager;
  }

  @Cacheable(cacheNames = ContentService.CACHE, key = "'settings'")
  @Transactional(readOnly = true)
  public Map<String, String> publicSettings() {
    return read();
  }

  @Transactional(readOnly = true)
  public Map<String, String> adminSettings() {
    return read();
  }

  @Transactional
  public Map<String, String> update(
      AuthUser actor,
      String siteName,
      String productName,
      String contactEmail,
      String footerText,
      String defaultAccessDays,
      String salesEmail,
      String enquiryAutoReply,
      boolean adminMayGrantAccess,
      boolean adminCanViewEnquiries,
      boolean adminCanViewStudentProgress,
      String consentVersion,
      boolean inviteLinksEnabled,
      String feedbackRedBelow,
      String feedbackAmberBelow,
      String homeHeadline,
      String homeSubtext,
      String homeFaq,
      String homeInstitutionsBlurb,
      String homeCertificateBlurb,
      String ip) {
    Map<String, String> before = read();
    if (feedbackRedBelow != null && feedbackAmberBelow != null) {
      int red = Integer.parseInt(feedbackRedBelow.trim());
      int amber = Integer.parseInt(feedbackAmberBelow.trim());
      if (red < 1 || amber > 100 || red >= amber) {
        throw new ApiException(
            400, "Feedback thresholds must be 1–100 with red below amber", "VALIDATION");
      }
      write("feedbackRedBelow", feedbackRedBelow);
      write("feedbackAmberBelow", feedbackAmberBelow);
    }
    write("siteName", siteName);
    write("productName", productName);
    write("contactEmail", contactEmail);
    write("footerText", footerText);
    write("defaultAccessDays", defaultAccessDays);
    write("salesEmail", salesEmail);
    write("enquiryAutoReply", enquiryAutoReply);
    write("adminMayGrantAccess", Boolean.toString(adminMayGrantAccess));
    write("adminCanViewEnquiries", Boolean.toString(adminCanViewEnquiries));
    write("adminCanViewStudentProgress", Boolean.toString(adminCanViewStudentProgress));
    write("consentVersion", consentVersion);
    write("inviteLinksEnabled", Boolean.toString(inviteLinksEnabled));
    if (homeHeadline != null) {
      write("home_headline", homeHeadline);
    }
    if (homeSubtext != null) {
      write("home_subtext", homeSubtext);
    }
    if (homeFaq != null) {
      write("home_faq", homeFaq);
    }
    if (homeInstitutionsBlurb != null) {
      write("home_institutions_blurb", homeInstitutionsBlurb);
    }
    if (homeCertificateBlurb != null) {
      write("home_certificate_blurb", homeCertificateBlurb);
    }
    Map<String, String> after = read();
    audit.record(actor.id(), actor.email(), "UPDATE", "settings", "site", before, after, ip);
    Cache cache = cacheManager.getCache(ContentService.CACHE);
    if (cache != null) {
      cache.clear();
    }
    return after;
  }

  private Map<String, String> read() {
    Map<String, String> values = new LinkedHashMap<>();
    repository.findAll().forEach(row -> values.put(row.getKey(), row.getValue()));
    return values;
  }

  private void write(String key, String value) {
    SiteSetting row = repository.findById(key).orElseGet(SiteSetting::new);
    row.setKey(key);
    row.setValue(value.trim());
    row.setUpdatedAt(Time.now());
    repository.save(row);
  }
}
