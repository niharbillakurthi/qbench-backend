package com.qbitforce.learning.users;

import com.qbitforce.learning.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@Order(1)
public class SuperAdminRecoveryGuard implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(SuperAdminRecoveryGuard.class);

  private final AppProperties properties;
  private final Environment environment;

  public SuperAdminRecoveryGuard(AppProperties properties, Environment environment) {
    this.properties = properties;
    this.environment = environment;
  }

  @Override
  public void run(ApplicationArguments args) {
    if (properties.superadmin().recoveryEnabled()) {
      return;
    }
    boolean strict =
        environment.matchesProfiles("staging") || environment.matchesProfiles("prod");
    if (strict) {
      throw new IllegalStateException(
          "SUPERADMIN_RECOVERY_EMAIL is required in staging/prod");
    }
    log.warn(
        "SUPERADMIN_RECOVERY_EMAIL is not set; super admin recovery is disabled");
  }
}
