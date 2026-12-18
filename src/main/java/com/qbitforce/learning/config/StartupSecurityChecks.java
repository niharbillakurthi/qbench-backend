package com.qbitforce.learning.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Fails fast on unsafe cookie or database settings outside local development. */
@Component
@Order(0)
public class StartupSecurityChecks implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(StartupSecurityChecks.class);

  private final Environment environment;
  private final AppProperties properties;

  public StartupSecurityChecks(Environment environment, AppProperties properties) {
    this.environment = environment;
    this.properties = properties;
  }

  @Override
  public void run(ApplicationArguments args) {
    boolean strict = environment.matchesProfiles("staging", "prod");
    if (!properties.cookieSecure() && strict) {
      throw new IllegalStateException(
          "app.cookie-secure must be true when profile staging or prod is active");
    }
    String username = environment.getProperty("spring.datasource.username", "");
    if ("root".equalsIgnoreCase(username.trim())) {
      String message =
          "DB_USERNAME is root. Use the least-privilege MySQL user qbench_app; never run the app as root.";
      if (strict) {
        throw new IllegalStateException(message);
      }
      log.warn(message);
    }
  }
}
