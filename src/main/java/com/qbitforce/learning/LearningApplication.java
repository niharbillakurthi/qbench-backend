package com.qbitforce.learning;

import com.qbitforce.learning.config.AppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan(basePackageClasses = AppProperties.class)
@EnableCaching
@EnableScheduling
public class LearningApplication {

  public static void main(String[] args) {
    SpringApplication.run(LearningApplication.class, args);
  }
}
