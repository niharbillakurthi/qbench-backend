package com.qbitforce.learning.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "site_settings")
public class SiteSetting {

  @Id
  @Column(name = "setting_key", length = 64)
  private String key;

  @Column(name = "setting_value", nullable = false, length = 4000)
  private String value;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  public String getKey() {
    return key;
  }

  public void setKey(String key) {
    this.key = key;
  }

  public String getValue() {
    return value;
  }

  public void setValue(String value) {
    this.value = value;
  }

  public void setUpdatedAt(LocalDateTime updatedAt) {
    this.updatedAt = updatedAt;
  }
}
