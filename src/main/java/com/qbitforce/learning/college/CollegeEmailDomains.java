package com.qbitforce.learning.college;

import java.util.List;

public final class CollegeEmailDomains {

  private CollegeEmailDomains() {}

  public static boolean isAllowed(String email, List<String> domains) {
    if (domains == null || domains.isEmpty()) {
      return true;
    }
    int at = email.lastIndexOf('@');
    if (at < 0) {
      return false;
    }
    String domain = email.substring(at + 1).trim().toLowerCase();
  return domains.stream()
        .map(String::trim)
        .filter(d -> !d.isBlank())
        .map(String::toLowerCase)
        .anyMatch(domain::equals);
  }
}