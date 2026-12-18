package com.qbitforce.learning.college;

import com.qbitforce.learning.users.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "seat_requests")
public class SeatRequest {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "college_id", nullable = false)
  private College college;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "licence_id", nullable = false)
  private Licence licence;

  @Column(name = "extra_seats", nullable = false)
  private int extraSeats;

  @Column(length = 1000)
  private String message;

  @Column(nullable = false, length = 20)
  private String status;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "decided_by")
  private User decidedBy;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @PrePersist
  void onCreate() {
    if (createdAt == null) {
      createdAt = com.qbitforce.learning.config.Time.now();
    }
  }

  public Long getId() {
    return id;
  }

  public College getCollege() {
    return college;
  }

  public void setCollege(College college) {
    this.college = college;
  }

  public Licence getLicence() {
    return licence;
  }

  public void setLicence(Licence licence) {
    this.licence = licence;
  }

  public int getExtraSeats() {
    return extraSeats;
  }

  public void setExtraSeats(int extraSeats) {
    this.extraSeats = extraSeats;
  }

  public String getMessage() {
    return message;
  }

  public void setMessage(String message) {
    this.message = message;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
  }

  public User getDecidedBy() {
    return decidedBy;
  }

  public void setDecidedBy(User decidedBy) {
    this.decidedBy = decidedBy;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }
}