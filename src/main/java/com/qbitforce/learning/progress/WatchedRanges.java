package com.qbitforce.learning.progress;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class WatchedRanges {

  private WatchedRanges() {}

  public static List<List<Integer>> merge(List<List<Integer>> left, List<List<Integer>> right) {
    List<int[]> merged = new ArrayList<>();
    collectPairs(merged, left);
    collectPairs(merged, right);
    if (merged.isEmpty()) {
      return List.of();
    }
    merged.sort(Comparator.comparingInt(a -> a[0]));
    List<int[]> out = new ArrayList<>();
    int[] current = merged.get(0);
    for (int i = 1; i < merged.size(); i++) {
      int[] next = merged.get(i);
      if (next[0] <= current[1]) {
        current[1] = Math.max(current[1], next[1]);
      } else {
        out.add(current);
        current = next;
      }
    }
    out.add(current);
    List<List<Integer>> pairs = new ArrayList<>();
    for (int[] range : out) {
      pairs.add(List.of(range[0], range[1]));
    }
    return pairs;
  }

  public static int uniqueWatchedSeconds(List<List<Integer>> ranges, int durationSeconds) {
    if (ranges == null || ranges.isEmpty() || durationSeconds <= 0) {
      return 0;
    }
    int total = 0;
    for (List<Integer> pair : merge(ranges, List.of())) {
      if (pair.size() < 2) {
        continue;
      }
      int start = Math.max(0, pair.get(0));
      int end = Math.min(durationSeconds, pair.get(1));
      if (end > start) {
        total += end - start;
      }
    }
    return total;
  }

  public static BigDecimal percent(List<List<Integer>> ranges, int durationSeconds) {
    if (durationSeconds <= 0) {
      return BigDecimal.ZERO;
    }
    int watched = uniqueWatchedSeconds(ranges, durationSeconds);
    return BigDecimal.valueOf(watched * 100.0 / durationSeconds).setScale(2, RoundingMode.HALF_UP);
  }

  public static List<List<Integer>> parseIncoming(Object raw, int durationSeconds) {
    if (!(raw instanceof List<?> list)) {
      return List.of();
    }
    List<List<Integer>> pairs = new ArrayList<>();
    for (Object item : list) {
      if (item instanceof List<?> pair) {
        int[] normalized = normalizePair(castPair(pair));
        if (normalized != null) {
          if (durationSeconds > 0) {
            normalized[1] = Math.min(normalized[1], durationSeconds);
          }
          pairs.add(List.of(normalized[0], normalized[1]));
        }
      }
    }
    return pairs;
  }

  private static List<Integer> castPair(List<?> pair) {
    List<Integer> out = new ArrayList<>();
    for (Object value : pair) {
      if (value instanceof Number number) {
        out.add(number.intValue());
      }
    }
    return out;
  }

  private static void collectPairs(List<int[]> merged, List<List<Integer>> source) {
    if (source == null) {
      return;
    }
    for (List<Integer> pair : source) {
      int[] normalized = normalizePair(pair);
      if (normalized != null) {
        merged.add(normalized);
      }
    }
  }

  private static int[] normalizePair(List<Integer> pair) {
    if (pair == null || pair.size() < 2) {
      return null;
    }
    int start = Math.max(0, pair.get(0));
    int end = Math.max(start, pair.get(1));
    if (end == start) {
      return null;
    }
    return new int[] {start, end};
  }
}