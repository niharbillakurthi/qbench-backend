package com.qbitforce.learning.media;

import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.AppProperties;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

@Service
@ConditionalOnProperty(name = "app.storage.driver", havingValue = "s3")
public class S3StorageService implements StorageService {

  private static final long PUT_LIMIT = 100L * 1024 * 1024;

  private final String bucket;
  private final S3Client s3;
  private final S3Presigner presigner;

  public S3StorageService(AppProperties properties) {
    AppProperties.Storage cfg = properties.storage();
    if (cfg.bucket() == null || cfg.bucket().isBlank() || cfg.region() == null || cfg.region().isBlank()) {
      throw new IllegalStateException("S3_BUCKET and AWS_REGION are required when STORAGE_DRIVER=s3");
    }
    this.bucket = cfg.bucket();
    Region region = Region.of(cfg.region());
    var credentials = DefaultCredentialsProvider.builder().build();
    this.s3 = S3Client.builder().region(region).credentialsProvider(credentials).build();
    this.presigner = S3Presigner.builder().region(region).credentialsProvider(credentials).build();
  }

  @Override
  public String driver() {
    return "s3";
  }

  @Override
  public void write(String key, byte[] body) {
    write(key, new ByteArrayInputStream(body), body.length);
  }

  @Override
  public void write(String key, InputStream in, long size) {
    try {
      s3.putObject(
          PutObjectRequest.builder()
              .bucket(bucket)
              .key(key)
              .serverSideEncryption(ServerSideEncryption.AES256)
              .build(),
          RequestBody.fromInputStream(in, size));
    } catch (Exception exception) {
      throw new ApiException(500, "The file could not be stored", null);
    }
  }

  @Override
  public byte[] read(String key) {
    try {
      return s3.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(key).build())
          .asByteArray();
    } catch (NoSuchKeyException exception) {
      throw new ApiException(404, "That file does not exist", null);
    } catch (Exception exception) {
      throw new ApiException(500, "The file could not be read", null);
    }
  }

  @Override
  public InputStream open(String key) {
    try {
      return s3.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build());
    } catch (NoSuchKeyException exception) {
      throw new ApiException(404, "That file does not exist", null);
    } catch (Exception exception) {
      throw new ApiException(500, "The file could not be read", null);
    }
  }

  @Override
  public long size(String key) {
    try {
      return s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build())
          .contentLength();
    } catch (NoSuchKeyException exception) {
      throw new ApiException(404, "That file does not exist", null);
    } catch (Exception exception) {
      throw new ApiException(500, "The file could not be read", null);
    }
  }

  @Override
  public void delete(String key) {
    s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
  }

  @Override
  public boolean exists(String key) {
    try {
      s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
      return true;
    } catch (NoSuchKeyException exception) {
      return false;
    }
  }

  @Override
  public UploadTarget uploadTarget(MediaAsset asset, String contentType, long maxBytes) {
    if (maxBytes > PUT_LIMIT) {
      throw new ApiException(
          400,
          "Videos over 100 MB need multipart upload; use a smaller file or enable multipart client support",
          "VALIDATION");
    }
    var put =
        PutObjectRequest.builder()
            .bucket(bucket)
            .key(asset.getStorageKey())
            .contentType(contentType)
            .serverSideEncryption(ServerSideEncryption.AES256)
            .build();
    var url =
        presigner
            .presignPutObject(
                PutObjectPresignRequest.builder()
                    .signatureDuration(Duration.ofHours(1))
                    .putObjectRequest(put)
                    .build())
            .url()
            .toString();
    return new UploadTarget("s3-put", url, Map.of("Content-Type", contentType), Map.of());
  }

  @Override
  public String signedGetUrl(String key, Duration ttl) {
    return presigner
        .presignGetObject(
            GetObjectPresignRequest.builder()
                .signatureDuration(ttl)
                .getObjectRequest(GetObjectRequest.builder().bucket(bucket).key(key).build())
                .build())
        .url()
        .toString();
  }
}
