package com.qbitforce.learning.security;

import com.qbitforce.learning.config.ApiException;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class CommonPasswords {

  private final Set<String> banned = new HashSet<>();

  public CommonPasswords() {
    try (BufferedReader reader =
        new BufferedReader(
            new InputStreamReader(
                new ClassPathResource("common-passwords.txt").getInputStream(),
                StandardCharsets.UTF_8))) {
      reader
          .lines()
          .map(String::trim)
          .map(line -> line.toLowerCase(Locale.ROOT))
          .filter(line -> !line.isBlank())
          .forEach(banned::add);
    } catch (Exception exception) {
      throw new IllegalStateException("The common-password list could not be loaded", exception);
    }
  }

  public void check(String password, String email) {
    if (password == null || password.length() < 10 || password.length() > 200) {
      throw new ApiException(400, "Password must be 10 to 200 characters", "PASSWORD");
    }
    String lower = password.toLowerCase(Locale.ROOT);
    if (banned.contains(lower)) {
      throw new ApiException(400, "Choose a password that is not a common password", "PASSWORD");
    }
    if (email != null) {
      String local = email.toLowerCase(Locale.ROOT).split("@")[0];
      if (!local.isBlank() && lower.contains(local)) {
        throw new ApiException(400, "Password must not contain your email name", "PASSWORD");
      }
    }
  }
}
