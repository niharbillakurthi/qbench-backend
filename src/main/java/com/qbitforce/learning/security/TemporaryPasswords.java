package com.qbitforce.learning.security;

import com.qbitforce.learning.config.ApiException;
import java.security.SecureRandom;

/** Strong temporary passwords: 12+ chars, mixed classes, no look-alike characters. */
public final class TemporaryPasswords {

  private static final SecureRandom RANDOM = new SecureRandom();
  // No 0/O, 1/l/I
  private static final char[] UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
  private static final char[] LOWER = "abcdefghijkmnopqrstuvwxyz".toCharArray();
  private static final char[] DIGIT = "23456789".toCharArray();
  private static final char[] SYMBOL = "!@#$%^&*-_=+".toCharArray();
  private static final char[] ALL;

  static {
    ALL = new char[UPPER.length + LOWER.length + DIGIT.length + SYMBOL.length];
    int i = 0;
    for (char c : UPPER) ALL[i++] = c;
    for (char c : LOWER) ALL[i++] = c;
    for (char c : DIGIT) ALL[i++] = c;
    for (char c : SYMBOL) ALL[i++] = c;
  }

  private TemporaryPasswords() {}

  public static String generate() {
    char[] chars = new char[14];
    chars[0] = UPPER[RANDOM.nextInt(UPPER.length)];
    chars[1] = LOWER[RANDOM.nextInt(LOWER.length)];
    chars[2] = DIGIT[RANDOM.nextInt(DIGIT.length)];
    chars[3] = SYMBOL[RANDOM.nextInt(SYMBOL.length)];
    for (int i = 4; i < chars.length; i++) {
      chars[i] = ALL[RANDOM.nextInt(ALL.length)];
    }
    for (int i = chars.length - 1; i > 0; i--) {
      int j = RANDOM.nextInt(i + 1);
      char tmp = chars[i];
      chars[i] = chars[j];
      chars[j] = tmp;
    }
    return new String(chars);
  }

  public static void validate(String password) {
    if (password == null || password.length() < 12 || password.length() > 200) {
      throw new ApiException(400, "Temporary password must be 12 to 200 characters", "PASSWORD");
    }
    boolean upper = false;
    boolean lower = false;
    boolean digit = false;
    boolean symbol = false;
    for (int i = 0; i < password.length(); i++) {
      char c = password.charAt(i);
      if (c == '0' || c == 'O' || c == 'o' || c == '1' || c == 'l' || c == 'I') {
        throw new ApiException(
            400, "Temporary password must not use look-alike characters (0 O 1 l I)", "PASSWORD");
      }
      if (contains(UPPER, c)) upper = true;
      else if (contains(LOWER, c)) lower = true;
      else if (contains(DIGIT, c)) digit = true;
      else if (contains(SYMBOL, c)) symbol = true;
      else {
        throw new ApiException(400, "Temporary password uses an allowed character set only", "PASSWORD");
      }
    }
    if (!(upper && lower && digit && symbol)) {
      throw new ApiException(
          400,
          "Temporary password needs upper, lower, digit, and symbol characters",
          "PASSWORD");
    }
  }

  private static boolean contains(char[] alphabet, char c) {
    for (char item : alphabet) {
      if (item == c) {
        return true;
      }
    }
    return false;
  }
}
