package com.qbitforce.learning.users;

import com.qbitforce.learning.config.AppProperties;
import com.qbitforce.learning.security.CommonPasswords;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(2)
public class SuperAdminInitializer implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(SuperAdminInitializer.class);

  private final UserRepository users;
  private final RoleRepository roles;
  private final PasswordEncoder passwordEncoder;
  private final CommonPasswords commonPasswords;
  private final AppProperties properties;

  public SuperAdminInitializer(
      UserRepository users,
      RoleRepository roles,
      PasswordEncoder passwordEncoder,
      CommonPasswords commonPasswords,
      AppProperties properties) {
    this.users = users;
    this.roles = roles;
    this.passwordEncoder = passwordEncoder;
    this.commonPasswords = commonPasswords;
    this.properties = properties;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    if (users.existsByRoles_Name("SUPER_ADMIN")) {
      return;
    }
    AppProperties.SuperAdmin config = properties.superadmin();
    if (config.email() == null
        || config.email().isBlank()
        || config.initialPassword() == null
        || config.initialPassword().isBlank()) {
      throw new IllegalStateException(
          "No super admin exists. Set SUPERADMIN_EMAIL and SUPERADMIN_INITIAL_PASSWORD");
    }
    String email = config.email().trim().toLowerCase();
    commonPasswords.check(config.initialPassword(), email);
    Role role =
        roles
            .findByName("SUPER_ADMIN")
            .orElseThrow(() -> new IllegalStateException("SUPER_ADMIN role is missing"));
    User user = new User();
    user.setEmail(email);
    user.setName(
        config.name() == null || config.name().isBlank() ? "Super Admin" : config.name().trim());
    user.setPasswordHash(passwordEncoder.encode(config.initialPassword()));
    user.setMustChangePassword(true);
    user.setTwoFactorRequired(true);
    user.setTotpEnabled(false);
    user.setFailedLoginCount(0);
    user.getRoles().add(role);
    users.save(user);
    log.info("Super admin created for {}", email);
  }
}
