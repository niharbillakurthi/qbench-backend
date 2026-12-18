package com.qbitforce.learning.config;

import com.qbitforce.learning.settings.SiteSetting;
import com.qbitforce.learning.settings.SiteSettingRepository;
import com.qbitforce.learning.users.Role;
import com.qbitforce.learning.users.RoleRepository;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Ensures roles and default settings exist. Course rows come from Flyway. */
@Component
@Order(1)
public class BootstrapData implements ApplicationRunner {

  private static final List<String> ROLES =
      List.of("SUPER_ADMIN", "ADMIN", "COLLEGE_ADMIN", "STUDENT");

  private static final Map<String, String> SETTINGS =
      Map.ofEntries(
          Map.entry("siteName", "QbitForce"),
          Map.entry("productName", "Q-Bench Learning"),
          Map.entry("contactEmail", "contact@qbitforce.example"),
          Map.entry("footerText", "Qbit Force Quantum"),
          Map.entry("defaultAccessDays", "365"),
          Map.entry("salesEmail", "sales@qbitforce.example"),
          Map.entry(
              "enquiryAutoReply",
              "Thanks, our team will contact you within 2 working days."),
          Map.entry("adminMayGrantAccess", "true"),
          Map.entry("adminCanViewEnquiries", "false"),
          Map.entry("adminCanViewStudentProgress", "false"),
          Map.entry("consentVersion", "2026-03-01"),
          Map.entry("inviteLinksEnabled", "false"));

  private final RoleRepository roles;
  private final SiteSettingRepository settings;

  public BootstrapData(RoleRepository roles, SiteSettingRepository settings) {
    this.roles = roles;
    this.settings = settings;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    for (String name : ROLES) {
      if (roles.findByName(name).isEmpty()) {
        Role role = new Role();
        role.setName(name);
        roles.save(role);
      }
    }
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    SETTINGS.forEach(
        (key, value) -> {
          if (!settings.existsById(key)) {
            SiteSetting setting = new SiteSetting();
            setting.setKey(key);
            setting.setValue(value);
            setting.setUpdatedAt(now);
            settings.save(setting);
          }
        });
  }
}
