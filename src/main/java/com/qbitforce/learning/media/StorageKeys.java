package com.qbitforce.learning.media;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

final class StorageKeys {

  private StorageKeys() {}

  static String create(String extension) {
    LocalDate day = LocalDate.now(ZoneOffset.UTC);
    String ext = extension == null || extension.isBlank() ? "bin" : extension.replace(".", "");
    return UUID.randomUUID()
        + "/"
        + day.getYear()
        + "/"
        + String.format("%02d", day.getMonthValue())
        + "/"
        + UUID.randomUUID()
        + "."
        + ext.toLowerCase();
  }
}
