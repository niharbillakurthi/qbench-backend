package com.qbitforce.learning.security;

import com.qbitforce.learning.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

  private final RSAPrivateKey privateKey;
  private final RSAPublicKey publicKey;
  private final String issuer;
  private final int ttlMinutes;

  public JwtService(AppProperties properties) {
    AppProperties.Jwt jwt = properties.jwt();
    this.privateKey = readPrivate(jwt.privateKeyPath());
    this.publicKey = readPublic(jwt.publicKeyPath());
    this.issuer = jwt.issuer();
    this.ttlMinutes = jwt.accessTtlMinutes();
  }

  public String issue(Long userId, List<String> roles, String sid) {
    if (sid == null || sid.isBlank()) {
      throw new IllegalArgumentException("sid is required");
    }
    Instant now = Instant.now();
    return Jwts.builder()
        .issuer(issuer)
        .subject(userId.toString())
        .claim("roles", roles)
        .claim("sid", sid)
        .id(UUID.randomUUID().toString())
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plus(ttlMinutes, ChronoUnit.MINUTES)))
        .signWith(privateKey, Jwts.SIG.RS256)
        .compact();
  }

  public Claims parse(String token) {
    Claims claims =
        Jwts.parser()
            .verifyWith(publicKey)
            .requireIssuer(issuer)
            .clockSkewSeconds(30)
            .build()
            .parseSignedClaims(token)
            .getPayload();
    Object sid = claims.get("sid");
    if (claims.getSubject() == null
        || claims.getSubject().isBlank()
        || claims.get("roles") == null
        || claims.getId() == null
        || sid == null
        || sid.toString().isBlank()) {
      throw new io.jsonwebtoken.JwtException("Access token is missing required claims");
    }
    return claims;
  }

  private static RSAPrivateKey readPrivate(String path) {
    String pem = readPem(path);
    if (!pem.contains("BEGIN PRIVATE KEY")) {
      throw new IllegalStateException(
          "JWT private key at " + path + " must be PKCS#8 (BEGIN PRIVATE KEY)");
    }
    try {
      byte[] der = decodePem(pem);
      return (RSAPrivateKey)
          KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
    } catch (GeneralSecurityException | IllegalArgumentException exception) {
      throw new IllegalStateException(
          "JWT private key at " + path + " is missing or invalid", exception);
    }
  }

  private static RSAPublicKey readPublic(String path) {
    String pem = readPem(path);
    if (!pem.contains("BEGIN PUBLIC KEY")) {
      throw new IllegalStateException(
          "JWT public key at " + path + " must be X.509 (BEGIN PUBLIC KEY)");
    }
    try {
      byte[] der = decodePem(pem);
      return (RSAPublicKey)
          KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
    } catch (GeneralSecurityException | IllegalArgumentException exception) {
      throw new IllegalStateException(
          "JWT public key at " + path + " is missing or invalid", exception);
    }
  }

  private static String readPem(String path) {
    try {
      Path file = resolveKey(path);
      return Files.readString(file);
    } catch (IllegalStateException exception) {
      throw exception;
    } catch (Exception exception) {
      throw new IllegalStateException("JWT key file could not be read: " + path, exception);
    }
  }

  // The Run button uses the repo root as the working directory. Keys live in backend/keys.
  private static Path resolveKey(String path) {
    Path file = Path.of(path);
    if (Files.isRegularFile(file)) {
      return file;
    }
    if (!file.isAbsolute()) {
      Path underBackend = Path.of("backend").resolve(file).normalize();
      if (Files.isRegularFile(underBackend)) {
        return underBackend;
      }
    }
    throw new IllegalStateException("JWT key file was not found: " + file.toAbsolutePath());
  }

  private static byte[] decodePem(String pem) {
    String base64 =
        pem.replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replaceAll("\\s", "");
    return Base64.getDecoder().decode(base64);
  }
}
