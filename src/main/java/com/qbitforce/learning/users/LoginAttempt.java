package com.qbitforce.learning.users;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "login_attempts")
public class LoginAttempt {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(length = 255)
  private String email;

  @Column(nullable = false, length = 64)
  private String ip;

  @Column(nullable = false)
  private boolean success;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  public void setEmail(String email) {
    this.email = email;
  }

  public void setIp(String ip) {
    this.ip = ip;
  }

  public void setSuccess(boolean success) {
    this.success = success;
  }

  public void setCreatedAt(LocalDateTime createdAt) {
    this.createdAt = createdAt;
  }
}
