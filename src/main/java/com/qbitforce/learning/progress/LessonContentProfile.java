package com.qbitforce.learning.progress;

import com.qbitforce.learning.content.tiptap.PlainTextExtractor;
import java.util.List;
import java.util.Map;

public record LessonContentProfile(boolean hasVideo, boolean hasReading, int expectedReadingSeconds) {

  public static LessonContentProfile fromBlocks(List<Map<String, Object>> blocks, int readingWpm) {
    boolean hasVideo = false;
    boolean hasReading = false;
    if (blocks != null) {
      for (Map<String, Object> block : blocks) {
        if (Boolean.TRUE.equals(block.get("hidden"))) {
          continue;
        }
        String type = String.valueOf(block.get("type"));
        if ("videoLink".equals(type) || "videoUpload".equals(type)) {
          hasVideo = true;
        }
        if ("text".equals(type)) {
          hasReading = true;
        }
      }
    }
    int wpm = readingWpm <= 0 ? 200 : readingWpm;
    String text = PlainTextExtractor.fromBlocks(blocks);
    int words = wordCount(text);
    int expected = words == 0 ? 0 : Math.max(1, (int) Math.ceil(words * 60.0 / wpm));
    return new LessonContentProfile(hasVideo, hasReading, expected);
  }

  public boolean emptyLesson() {
    return !hasVideo && !hasReading;
  }

  private static int wordCount(String text) {
    if (text == null || text.isBlank()) {
      return 0;
    }
    return text.trim().split("\\s+").length;
  }
}