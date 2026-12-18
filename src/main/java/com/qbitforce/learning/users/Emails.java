package com.qbitforce.learning.users;

/** Shared email normalisation for storage and lookups. */
public final class Emails {

  private Emails() {}

  public static String normalize(String email) {
    return email == null ? "" : email.trim().toLowerCase();
  }

  public static boolean isBlank(String email) {
    return normalize(email).isBlank();
  }
}
