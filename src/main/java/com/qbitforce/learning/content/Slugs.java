package com.qbitforce.learning.content;

import java.text.Normalizer;
import java.util.Locale;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;

@Component
public class Slugs {

  public String unique(String title, Predicate<String> taken) {
    String base = slugify(title);
    String slug = base;
    int suffix = 2;
    while (taken.test(slug)) {
      slug = base + "-" + suffix++;
    }
    return slug;
  }

  public String slugify(String title) {
    String normalized =
        Normalizer.normalize(title == null ? "" : title, Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-+|-+$", "");
    if (normalized.isBlank()) {
      normalized = "item";
    }
    if (normalized.length() > 140) {
      normalized = normalized.substring(0, 140).replaceAll("-+$", "");
    }
    return normalized;
  }
}
