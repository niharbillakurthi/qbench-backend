package com.qbitforce.learning.media;

import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.AppProperties;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "app.storage.driver", havingValue = "local", matchIfMissing = true)
public class LocalStorageService implements StorageService {

  private final Path root;

  public LocalStorageService(AppProperties properties) {
    String dir =
        properties.storage() != null && properties.storage().root() != null
            ? properties.storage().root()
            : properties.uploadDir();
    this.root = Path.of(dir).toAbsolutePath().normalize();
  }

  @Override
  public String driver() {
    return "local";
  }

  @Override
  public void write(String key, byte[] body) {
    try {
      Path target = resolve(key);
      Files.createDirectories(target.getParent() == null ? root : target.getParent());
      Files.write(target, body);
    } catch (IOException exception) {
      throw new ApiException(500, "The file could not be stored", null);
    }
  }

  @Override
  public void write(String key, InputStream in, long size) {
    try {
      Path target = resolve(key);
      Files.createDirectories(target.getParent() == null ? root : target.getParent());
      try (OutputStream out = Files.newOutputStream(target)) {
        in.transferTo(out);
      }
    } catch (IOException exception) {
      throw new ApiException(500, "The file could not be stored", null);
    }
  }

  @Override
  public byte[] read(String key) {
    try {
      Path target = resolve(key);
      if (!Files.isRegularFile(target)) {
        throw new ApiException(404, "That file does not exist", null);
      }
      return Files.readAllBytes(target);
    } catch (ApiException exception) {
      throw exception;
    } catch (IOException exception) {
      throw new ApiException(500, "The file could not be read", null);
    }
  }

  @Override
  public InputStream open(String key) {
    try {
      Path target = resolve(key);
      if (!Files.isRegularFile(target)) {
        throw new ApiException(404, "That file does not exist", null);
      }
      return Files.newInputStream(target);
    } catch (ApiException exception) {
      throw exception;
    } catch (IOException exception) {
      throw new ApiException(500, "The file could not be read", null);
    }
  }

  @Override
  public long size(String key) {
    try {
      Path target = resolve(key);
      if (!Files.isRegularFile(target)) {
        throw new ApiException(404, "That file does not exist", null);
      }
      return Files.size(target);
    } catch (ApiException exception) {
      throw exception;
    } catch (IOException exception) {
      throw new ApiException(500, "The file could not be read", null);
    }
  }

  @Override
  public void delete(String key) {
    try {
      Files.deleteIfExists(resolve(key));
    } catch (IOException exception) {
      throw new ApiException(500, "The file could not be deleted", null);
    }
  }

  @Override
  public boolean exists(String key) {
    return Files.isRegularFile(resolve(key));
  }

  @Override
  public UploadTarget uploadTarget(MediaAsset asset, String contentType, long maxBytes) {
    return new UploadTarget(
        "local",
        "/api/admin/media/uploads/" + asset.getId() + "/bytes",
        Map.of("Content-Type", contentType == null ? "application/octet-stream" : contentType),
        Map.of());
  }

  @Override
  public String signedGetUrl(String key, Duration ttl) {
    return null;
  }

  private Path resolve(String key) {
    if (key == null
        || key.isBlank()
        || key.contains("..")
        || key.startsWith("/")
        || key.contains("\\")) {
      throw new ApiException(400, "File name is invalid", null);
    }
    Path target = root.resolve(key).normalize();
    if (!target.startsWith(root)) {
      throw new ApiException(400, "File name is invalid", null);
    }
    return target;
  }
}
