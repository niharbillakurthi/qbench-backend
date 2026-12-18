package com.qbitforce.learning.media;

import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.AppProperties;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.RateLimiterService;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MediaUploadService {

  private final MediaAssetRepository assets;
  private final StorageService storage;
  private final MediaKinds kinds;
  private final VirusScanner virusScanner;
  private final RateLimiterService rateLimiter;
  private final AuditService audit;
  private final AppProperties properties;

  public MediaUploadService(
      MediaAssetRepository assets,
      StorageService storage,
      MediaKinds kinds,
      VirusScanner virusScanner,
      RateLimiterService rateLimiter,
      AuditService audit,
      AppProperties properties) {
    this.assets = assets;
    this.storage = storage;
    this.kinds = kinds;
    this.virusScanner = virusScanner;
    this.rateLimiter = rateLimiter;
    this.audit = audit;
    this.properties = properties;
  }

  @Transactional
  public Map<String, Object> init(
      AuthUser actor, String kind, String fileName, long size, String contentType, String ip) {
    rateLimiter.checkUpload(actor.id());
    kinds.validateInit(kind, fileName, size, contentType);
    String safe = MediaKinds.safeName(fileName);
    String ext = MediaKinds.extension(safe);
    LocalDateTime now = Time.now();
    MediaAsset asset = new MediaAsset();
    asset.setPublicKey(UUID.randomUUID().toString());
    asset.setKind(kind);
    asset.setStatus("UPLOADING");
    asset.setStorageKey(StorageKeys.create(ext));
    asset.setOriginalName(safe);
    asset.setDisplayName(safe);
    asset.setContentType(
        contentType == null || contentType.isBlank() ? "application/octet-stream" : contentType);
    asset.setSizeBytes(size);
    asset.setCreatedBy(actor.id());
    asset.setCreatedAt(now);
    asset.setUpdatedAt(now);
    asset.setUpdatedBy(actor.id());
    assets.save(asset);
    StorageService.UploadTarget target = storage.uploadTarget(asset, asset.getContentType(), size);
    audit.record(
        actor.id(),
        actor.email(),
        "UPLOAD_INIT",
        "media",
        String.valueOf(asset.getId()),
        null,
        Map.of("kind", kind, "name", safe, "size", size),
        ip);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", asset.getId());
    body.put("key", asset.getPublicKey());
    body.put("upload", target);
    return body;
  }

  @Transactional
  public void receiveBytes(AuthUser actor, Long id, InputStream in, long contentLength) {
    MediaAsset asset = requireUploading(id);
    if (!"local".equals(storage.driver())) {
      throw new ApiException(400, "This upload target is for local storage only", "VALIDATION");
    }
    if (contentLength > 0 && contentLength != asset.getSizeBytes()) {
      throw new ApiException(400, "Uploaded size does not match the declared size", "VALIDATION");
    }
    storage.write(asset.getStorageKey(), in, contentLength > 0 ? contentLength : asset.getSizeBytes());
  }

  @Transactional
  public Map<String, Object> complete(AuthUser actor, Long id, String ip) {
    MediaAsset asset = requireUploading(id);
    if (!storage.exists(asset.getStorageKey())) {
      reject(asset, "Upload was not received");
      throw new ApiException(400, "Upload was not received", "VALIDATION");
    }
    long actual = storage.size(asset.getStorageKey());
    if (actual <= 0 || actual > kinds.maxBytes(asset.getKind())) {
      rejectAndDelete(asset, "File size is invalid");
      throw new ApiException(400, "File size is invalid", "VALIDATION");
    }
    byte[] head;
    try (InputStream in = storage.open(asset.getStorageKey())) {
      head = in.readNBytes(64 * 1024);
    } catch (Exception exception) {
      rejectAndDelete(asset, "File could not be read");
      throw new ApiException(400, "File could not be read", "VALIDATION");
    }
    String detected = kinds.detectMime(head, asset.getOriginalName());
    try {
      kinds.assertMagic(asset.getKind(), detected, asset.getOriginalName());
    } catch (ApiException exception) {
      rejectAndDelete(asset, exception.getMessage());
      throw exception;
    }
    try (InputStream in = storage.open(asset.getStorageKey())) {
      if (!virusScanner.isClean(in, asset.getOriginalName())) {
        rejectAndDelete(asset, "File failed the virus scan");
        throw new ApiException(400, "File failed the virus scan", "VALIDATION");
      }
    } catch (ApiException exception) {
      throw exception;
    } catch (Exception exception) {
      rejectAndDelete(asset, "Virus scan failed");
      throw new ApiException(400, "Virus scan failed", "VALIDATION");
    }
    String sha;
    try (InputStream in = storage.open(asset.getStorageKey())) {
      sha = sha256(in);
    } catch (Exception exception) {
      rejectAndDelete(asset, "Checksum failed");
      throw new ApiException(400, "Checksum failed", "VALIDATION");
    }
    asset.setSha256(sha);
    asset.setSizeBytes(actual);
    asset.setContentType(detected);
    if ("IMAGE".equals(asset.getKind())) {
      processImage(asset);
    }
    asset.setStatus("READY");
    asset.setRejectedReason(null);
    asset.setUpdatedAt(Time.now());
    asset.setUpdatedBy(actor.id());
    assets.save(asset);
    audit.record(
        actor.id(),
        actor.email(),
        "UPLOAD_COMPLETE",
        "media",
        String.valueOf(asset.getId()),
        null,
        Map.of("key", asset.getPublicKey(), "kind", asset.getKind()),
        ip);
    return card(asset);
  }

  @Transactional
  public void abort(AuthUser actor, Long id, String ip) {
    MediaAsset asset = requireUploading(id);
    storage.delete(asset.getStorageKey());
    assets.delete(asset);
    audit.record(
        actor.id(),
        actor.email(),
        "UPLOAD_ABORT",
        "media",
        String.valueOf(id),
        null,
        Map.of(),
        ip);
  }

  @Transactional
  public int cleanupAbandoned() {
    LocalDateTime cutoff = Time.now().minusHours(24);
    List<MediaAsset> stale = assets.findByStatusAndCreatedAtBefore("UPLOADING", cutoff);
    for (MediaAsset asset : stale) {
      try {
        storage.delete(asset.getStorageKey());
      } catch (Exception ignored) {
        // best effort
      }
      assets.delete(asset);
    }
    return stale.size();
  }

  private void processImage(MediaAsset asset) {
    byte[] original = storage.read(asset.getStorageKey());
    BufferedImage image;
    try {
      image = ImageIO.read(new ByteArrayInputStream(original));
    } catch (Exception exception) {
      rejectAndDelete(asset, "Image could not be read");
      throw new ApiException(400, "Image could not be read", "VALIDATION");
    }
    if (image == null) {
      rejectAndDelete(asset, "Image could not be read");
      throw new ApiException(400, "Image could not be read", "VALIDATION");
    }
    int max = properties.media().imageMaxPixels();
    if (image.getWidth() > max || image.getHeight() > max) {
      rejectAndDelete(asset, "Image is larger than " + max + " px on a side");
      throw new ApiException(400, "Image is larger than " + max + " px on a side", "VALIDATION");
    }
    // Re-encode strips EXIF/GPS.
    byte[] clean = writeImage(image, "jpg");
    String key = StorageKeys.create("jpg");
    storage.delete(asset.getStorageKey());
    storage.write(key, clean);
    asset.setStorageKey(key);
    asset.setContentType("image/jpeg");
    asset.setSizeBytes(clean.length);
    asset.setWidth(image.getWidth());
    asset.setHeight(image.getHeight());
    assets.save(asset);
    createVariant(asset, image, 400, "w400");
    createVariant(asset, image, 1200, "w1200");
  }

  private void createVariant(MediaAsset parent, BufferedImage source, int maxWidth, String label) {
    if (source.getWidth() <= maxWidth) {
      return;
    }
    int height = (int) Math.round(source.getHeight() * (maxWidth / (double) source.getWidth()));
    BufferedImage scaled = new BufferedImage(maxWidth, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = scaled.createGraphics();
    g.drawImage(source.getScaledInstance(maxWidth, height, Image.SCALE_SMOOTH), 0, 0, null);
    g.dispose();
    byte[] webp = writeImage(scaled, "webp");
    if (webp.length == 0) {
      webp = writeImage(scaled, "jpg");
    }
    String ext = webp.length > 12 && webp[8] == 'W' ? "webp" : "jpg";
    MediaAsset variant = new MediaAsset();
    variant.setPublicKey(UUID.randomUUID().toString());
    variant.setKind("IMAGE");
    variant.setStatus("READY");
    variant.setStorageKey(StorageKeys.create(ext));
    variant.setOriginalName(parent.getOriginalName() + "." + label + "." + ext);
    variant.setDisplayName(parent.getDisplayName());
    variant.setContentType(ext.equals("webp") ? "image/webp" : "image/jpeg");
    variant.setSizeBytes(webp.length);
    variant.setWidth(maxWidth);
    variant.setHeight(height);
    variant.setParentId(parent.getId());
    variant.setVariant(label);
    variant.setCreatedBy(parent.getCreatedBy());
    variant.setCreatedAt(Time.now());
    variant.setUpdatedAt(Time.now());
    storage.write(variant.getStorageKey(), webp);
    assets.save(variant);
  }

  private static byte[] writeImage(BufferedImage image, String format) {
    try {
      BufferedImage rgb = image;
      if (!"png".equals(format) && image.getType() != BufferedImage.TYPE_INT_RGB) {
        rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.drawImage(image, 0, 0, null);
        g.dispose();
      }
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      if (!ImageIO.write(rgb, format, out) || out.size() == 0) {
        return new byte[0];
      }
      return out.toByteArray();
    } catch (Exception exception) {
      return new byte[0];
    }
  }

  private MediaAsset requireUploading(Long id) {
    MediaAsset asset =
        assets.findById(id).orElseThrow(() -> new ApiException(404, "That upload does not exist", null));
    if (!"UPLOADING".equals(asset.getStatus())) {
      throw new ApiException(400, "That upload is no longer open", "VALIDATION");
    }
    return asset;
  }

  private void reject(MediaAsset asset, String reason) {
    asset.setStatus("REJECTED");
    asset.setRejectedReason(reason);
    asset.setUpdatedAt(Time.now());
    assets.save(asset);
  }

  private void rejectAndDelete(MediaAsset asset, String reason) {
    try {
      storage.delete(asset.getStorageKey());
    } catch (Exception ignored) {
      // best effort
    }
    reject(asset, reason);
  }

  private static String sha256(InputStream in) throws Exception {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    try (DigestInputStream dig = new DigestInputStream(in, digest)) {
      dig.transferTo(
          new java.io.OutputStream() {
            @Override
            public void write(int b) {}

            @Override
            public void write(byte[] b, int off, int len) {}
          });
    }
    return HexFormat.of().formatHex(digest.digest());
  }

  Map<String, Object> card(MediaAsset asset) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", asset.getId());
    body.put("key", asset.getPublicKey());
    body.put("kind", asset.getKind());
    body.put("status", asset.getStatus());
    body.put("displayName", asset.getDisplayName());
    body.put("originalName", asset.getOriginalName());
    body.put("defaultAlt", asset.getDefaultAlt());
    body.put("contentType", asset.getContentType());
    body.put("sizeBytes", asset.getSizeBytes());
    body.put("width", asset.getWidth());
    body.put("height", asset.getHeight());
    body.put("durationSeconds", asset.getDurationSeconds());
    body.put("url", "/api/media/" + asset.getPublicKey());
    body.put("createdAt", asset.getCreatedAt());
    return body;
  }
}
