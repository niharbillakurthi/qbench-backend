package com.qbitforce.learning.access;

import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Short-lived grant cache (max 5s). Revoke clears the entry immediately. Not shared across
 * servers — pair with Redis when scaling out.
 */
@Component
public class AccessGrantCache {

  private static final long TTL_MS = 5_000L;

  private record Entry(boolean active, long expiresAtMs) {}

  private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();

  public Boolean get(Long userId, Long courseId) {
    Entry entry = entries.get(key(userId, courseId));
    if (entry == null) {
      return null;
    }
    if (entry.expiresAtMs() < System.currentTimeMillis()) {
      entries.remove(key(userId, courseId), entry);
      return null;
    }
    return entry.active();
  }

  public void put(Long userId, Long courseId, boolean active) {
    entries.put(key(userId, courseId), new Entry(active, System.currentTimeMillis() + TTL_MS));
  }

  public void clear(Long userId, Long courseId) {
    entries.remove(key(userId, courseId));
  }

  public void clearUser(Long userId) {
    String prefix = userId + ":";
    entries.keySet().removeIf(key -> key.startsWith(prefix));
  }

  public void clearAll() {
    entries.clear();
  }

  private static String key(Long userId, Long courseId) {
    return userId + ":" + courseId;
  }
}
