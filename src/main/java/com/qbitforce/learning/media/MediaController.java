package com.qbitforce.learning.media;

import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import com.qbitforce.learning.security.RateLimiterService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@org.springframework.context.annotation.Profile("!landing")
@RestController
public class MediaController {

  private final MediaService media;
  private final MediaUploadService uploads;
  private final MediaLibraryService library;
  private final StorageService storage;
  private final OEmbedService oembed;
  private final RateLimiterService rateLimiter;

  public MediaController(
      MediaService media,
      MediaUploadService uploads,
      MediaLibraryService library,
      StorageService storage,
      OEmbedService oembed,
      RateLimiterService rateLimiter) {
    this.media = media;
    this.uploads = uploads;
    this.library = library;
    this.storage = storage;
    this.oembed = oembed;
    this.rateLimiter = rateLimiter;
  }

  @GetMapping("/api/admin/media/oembed")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> oembed(
      @AuthenticationPrincipal AuthUser actor, @RequestParam("url") String url) {
    rateLimiter.checkOEmbed(actor.id());
    return oembed.lookup(url);
  }

  @GetMapping("/api/admin/media")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public List<Map<String, Object>> list(
      @RequestParam(required = false) String kind, @RequestParam(required = false) String q) {
    return library.list(kind, q);
  }

  @GetMapping("/api/admin/media/{id}")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> get(@PathVariable Long id) {
    return library.get(id);
  }

  @PatchMapping("/api/admin/media/{id}")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> patch(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      @RequestBody Map<String, String> body,
      HttpServletRequest http) {
    return library.update(
        actor, id, body.get("displayName"), body.get("defaultAlt"), ClientIp.from(http));
  }

  @DeleteMapping("/api/admin/media/{id}")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public ResponseEntity<Void> delete(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    library.delete(actor, id, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/api/admin/media/uploads/init")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> init(
      @AuthenticationPrincipal AuthUser actor,
      @Valid @RequestBody InitRequest request,
      HttpServletRequest http) {
    return uploads.init(
        actor,
        request.kind().trim().toUpperCase(),
        request.fileName(),
        request.size(),
        request.contentType(),
        ClientIp.from(http));
  }

  @PutMapping("/api/admin/media/uploads/{id}/bytes")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public ResponseEntity<Void> bytes(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long id,
      InputStream body,
      @RequestHeader(value = HttpHeaders.CONTENT_LENGTH, required = false) Long length)
      throws Exception {
    uploads.receiveBytes(actor, id, body, length == null ? -1 : length);
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/api/admin/media/uploads/{id}/complete")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> complete(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    return uploads.complete(actor, id, ClientIp.from(http));
  }

  @PostMapping("/api/admin/media/uploads/{id}/abort")
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public ResponseEntity<Void> abort(
      @AuthenticationPrincipal AuthUser actor, @PathVariable Long id, HttpServletRequest http) {
    uploads.abort(actor, id, ClientIp.from(http));
    return ResponseEntity.noContent().build();
  }

  @PostMapping(value = "/api/admin/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public Map<String, Object> upload(
      @AuthenticationPrincipal AuthUser actor,
      @RequestParam("file") MultipartFile file,
      HttpServletRequest http)
      throws Exception {
    if (file == null || file.isEmpty()) {
      throw new ApiException(400, "Choose a file to upload", "VALIDATION");
    }
    Map<String, Object> started =
        uploads.init(
            actor,
            "IMAGE",
            file.getOriginalFilename(),
            file.getSize(),
            file.getContentType(),
            ClientIp.from(http));
    long id = ((Number) started.get("id")).longValue();
    uploads.receiveBytes(actor, id, file.getInputStream(), file.getSize());
    return uploads.complete(actor, id, ClientIp.from(http));
  }

  @GetMapping("/api/media/{key}/playback")
  public Map<String, Object> playback(@PathVariable String key) {
    MediaAsset asset = media.requireReadyByPublicKey(key);
    AuthUser user = currentUser();
    if (!media.canAccess(asset, user)) {
      throw new ApiException(404, "That file does not exist", null);
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("url", library.playbackUrl(asset));
    body.put("contentType", asset.getContentType());
    body.put("kind", asset.getKind());
    return body;
  }

  @GetMapping("/api/media/{key}/stream")
  public ResponseEntity<?> stream(
      @PathVariable String key, @RequestHeader(value = HttpHeaders.RANGE, required = false) String range) {
    MediaAsset asset = media.requireReadyByPublicKey(key);
    AuthUser user = currentUser();
    if (!media.canAccess(asset, user)) {
      throw new ApiException(404, "That file does not exist", null);
    }
    if ("s3".equals(storage.driver())) {
      return ResponseEntity.status(HttpStatus.FOUND)
          .header(HttpHeaders.LOCATION, library.playbackUrl(asset))
          .build();
    }
    long size = storage.size(asset.getStorageKey());
    boolean publiclyReadable = media.isPubliclyReadable(asset);
    try {
      if (range != null && !range.isBlank()) {
        List<HttpRange> ranges = HttpRange.parseRanges(range);
        HttpRange first = ranges.getFirst();
        long start = first.getRangeStart(size);
        long end = first.getRangeEnd(size);
        long length = end - start + 1;
        InputStream in = storage.open(asset.getStorageKey());
        in.skipNBytes(start);
        InputStream limited = new LimitedInputStream(in, length);
        return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
            .contentType(MediaType.parseMediaType(asset.getContentType()))
            .header(HttpHeaders.ACCEPT_RANGES, "bytes")
            .header(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + size)
            .header("X-Content-Type-Options", "nosniff")
            .contentLength(length)
            .cacheControl(
                publiclyReadable
                    ? CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic()
                    : CacheControl.noStore().cachePrivate())
            .header(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION)
            .body(new InputStreamResource(limited));
      }
      return ResponseEntity.ok()
          .contentType(MediaType.parseMediaType(asset.getContentType()))
          .header(HttpHeaders.ACCEPT_RANGES, "bytes")
          .header("X-Content-Type-Options", "nosniff")
          .contentLength(size)
          .cacheControl(
              publiclyReadable
                  ? CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic()
                  : CacheControl.noStore().cachePrivate())
          .header(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION)
          .body(new InputStreamResource(storage.open(asset.getStorageKey())));
    } catch (Exception exception) {
      throw new ApiException(500, "The file could not be read", null);
    }
  }

  @GetMapping("/api/media/{key}")
  public ResponseEntity<?> read(@PathVariable String key) {
    MediaAsset asset = media.requireReadyByPublicKey(key);
    AuthUser user = currentUser();
    if (!media.canAccess(asset, user)) {
      throw new ApiException(404, "That file does not exist", null);
    }
    if ("VIDEO".equals(asset.getKind())) {
      return ResponseEntity.status(HttpStatus.FOUND)
          .header(HttpHeaders.LOCATION, library.playbackUrl(asset))
          .build();
    }
    boolean publiclyReadable = media.isPubliclyReadable(asset);
    byte[] body = media.bytes(asset);
    boolean image = asset.getContentType() != null && asset.getContentType().startsWith("image/");
    boolean forceAttach = "FILE".equals(asset.getKind()) || !image;
    String name =
        (asset.getDisplayName() == null ? asset.getOriginalName() : asset.getDisplayName())
            .replace("\"", "");
    ResponseEntity.BodyBuilder response =
        ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(asset.getContentType()))
            .header("X-Content-Type-Options", "nosniff")
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                forceAttach ? "attachment; filename=\"" + name + "\"" : "inline");
    if (publiclyReadable) {
      response.cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic());
    } else {
      response.cacheControl(CacheControl.noStore().cachePrivate());
      response.header(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION);
    }
    return response.body(body);
  }

  private static AuthUser currentUser() {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && authentication.getPrincipal() instanceof AuthUser authUser) {
      return authUser;
    }
    return null;
  }

  public record InitRequest(
      @NotBlank String kind,
      @NotBlank String fileName,
      @NotNull @Positive Long size,
      String contentType) {}

  /** Counts bytes read and closes the upstream stream when the limit is reached. */
  private static final class LimitedInputStream extends InputStream {
    private final InputStream in;
    private long left;

    LimitedInputStream(InputStream in, long left) {
      this.in = in;
      this.left = left;
    }

    @Override
    public int read() throws java.io.IOException {
      if (left <= 0) {
        return -1;
      }
      int value = in.read();
      if (value >= 0) {
        left--;
      }
      return value;
    }

    @Override
    public int read(byte[] b, int off, int len) throws java.io.IOException {
      if (left <= 0) {
        return -1;
      }
      int n = in.read(b, off, (int) Math.min(len, left));
      if (n > 0) {
        left -= n;
      }
      return n;
    }

    @Override
    public void close() throws java.io.IOException {
      in.close();
    }
  }
}
