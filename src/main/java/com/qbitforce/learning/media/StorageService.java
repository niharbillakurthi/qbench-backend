package com.qbitforce.learning.media;

import java.io.InputStream;
import java.time.Duration;
import java.util.Map;

public interface StorageService {

  String driver();

  void write(String key, byte[] body);

  void write(String key, InputStream in, long size);

  byte[] read(String key);

  InputStream open(String key);

  long size(String key);

  void delete(String key);

  boolean exists(String key);

  /** Local returns a backend relative upload path; S3 returns a presigned POST/PUT target. */
  UploadTarget uploadTarget(MediaAsset asset, String contentType, long maxBytes);

  /** Short-lived GET URL for S3; local returns null (use /api/media/{key}/stream). */
  String signedGetUrl(String key, Duration ttl);

  record UploadTarget(
      String mode, String url, Map<String, String> headers, Map<String, String> fields) {}
}
