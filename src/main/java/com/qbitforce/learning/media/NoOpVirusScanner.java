package com.qbitforce.learning.media;

import java.io.InputStream;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
public class NoOpVirusScanner implements VirusScanner {
  @Override
  public boolean isClean(InputStream data, String fileName) {
    return true;
  }
}
