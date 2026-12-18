package com.qbitforce.learning.pages;

import static org.junit.jupiter.api.Assertions.assertThrows;

import com.qbitforce.learning.config.ApiException;
import org.junit.jupiter.api.Test;

class PageSlugTest {
  @Test
  void rejectsReservedSlugs() {
    assertThrows(ApiException.class, () -> PageService.rejectReserved("admin"));
    assertThrows(ApiException.class, () -> PageService.rejectReserved("api"));
    assertThrows(ApiException.class, () -> PageService.rejectReserved("login"));
  }
}
