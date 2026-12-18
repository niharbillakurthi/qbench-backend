package com.qbitforce.learning.security;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

public final class Tokens {

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final char[] RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();

  private Tokens() {}

  public static String randomUrlToken() {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  public static String sha256(String value) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256")
              .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (Exception exception) {
      throw new IllegalStateException("SHA-256 is not available", exception);
    }
  }

  public static String recoveryCode() {
    StringBuilder builder = new StringBuilder(9);
    for (int i = 0; i < 8; i++) {
      if (i == 4) {
        builder.append('-');
      }
      builder.append(RECOVERY_ALPHABET[RANDOM.nextInt(RECOVERY_ALPHABET.length)]);
    }
    return builder.toString();
  }

  public static String normalizeRecoveryCode(String code) {
    return code.toUpperCase().replace("-", "").replace(" ", "");
  }
}
