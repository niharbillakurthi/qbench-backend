package com.qbitforce.learning.users;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "totp_secrets")
public class TotpSecret {

  @Id
  @Column(name = "user_id")
  private Long userId;

  @Column(nullable = false, length = 12)
  private byte[] iv;

  @Column(nullable = false, length = 255)
  private byte[] ciphertext;

  @Column(name = "enabled_at")
  private LocalDateTime enabledAt;

  public Long getUserId() {
    return userId;
  }

  public void setUserId(Long userId) {
    this.userId = userId;
  }

  public byte[] getIv() {
    return iv;
  }

  public void setIv(byte[] iv) {
    this.iv = iv;
  }

  public byte[] getCiphertext() {
    return ciphertext;
  }

  public void setCiphertext(byte[] ciphertext) {
    this.ciphertext = ciphertext;
  }

  public void setEnabledAt(LocalDateTime enabledAt) {
    this.enabledAt = enabledAt;
  }
}
