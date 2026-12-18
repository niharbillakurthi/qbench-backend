package com.qbitforce.learning.media;

import java.io.InputStream;

public interface VirusScanner {
  /** Returns true when the stream is considered clean. */
  boolean isClean(InputStream data, String fileName);
}
