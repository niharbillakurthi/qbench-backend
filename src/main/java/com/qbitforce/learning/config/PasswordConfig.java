package com.qbitforce.learning.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
public class PasswordConfig {

  @Bean
  public PasswordEncoder passwordEncoder(AppProperties properties) {
    AppProperties.Password password = properties.password();
    return new Argon2PasswordEncoder(16, 32, 1, password.memoryKib(), password.iterations());
  }
}
