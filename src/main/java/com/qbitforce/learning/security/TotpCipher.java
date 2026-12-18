package com.qbitforce.learning.security;

import com.qbitforce.learning.config.AppProperties;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

@Component
public class TotpCipher {

  private static final int IV_LENGTH = 12;
  private static final int TAG_BITS = 128;

  private final byte[] key;
  private final SecureRandom random = new SecureRandom();

  public TotpCipher(AppProperties properties) {
    byte[] decoded;
    try {
      decoded = Base64.getDecoder().decode(properties.totpEncryptionKey());
    } catch (IllegalArgumentException exception) {
      throw new IllegalStateException("TOTP_ENCRYPTION_KEY is missing or is not valid base64");
    }
    if (decoded.length != 32) {
      throw new IllegalStateException("TOTP_ENCRYPTION_KEY must decode to 32 bytes");
    }
    this.key = decoded;
  }

  public Encrypted encrypt(String plaintext) {
    try {
      byte[] iv = new byte[IV_LENGTH];
      random.nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
      byte[] ciphertext =
          cipher.doFinal(plaintext.getBytes(java.nio.charset.StandardCharsets.UTF_8));
      return new Encrypted(iv, ciphertext);
    } catch (Exception exception) {
      throw new IllegalStateException("Could not encrypt the two-factor secret", exception);
    }
  }

  public String decrypt(byte[] iv, byte[] ciphertext) {
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
      byte[] plain = cipher.doFinal(ciphertext);
      return new String(plain, java.nio.charset.StandardCharsets.UTF_8);
    } catch (Exception exception) {
      throw new IllegalStateException("Could not decrypt the two-factor secret", exception);
    }
  }

  public record Encrypted(byte[] iv, byte[] ciphertext) {
    public Encrypted {
      iv = Arrays.copyOf(iv, iv.length);
      ciphertext = Arrays.copyOf(ciphertext, ciphertext.length);
    }
  }
}
