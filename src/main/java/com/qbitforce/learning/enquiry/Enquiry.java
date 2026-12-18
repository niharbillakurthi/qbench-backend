package com.qbitforce.learning.enquiry;

import com.qbitforce.learning.content.Course;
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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "enquiries")
public class Enquiry {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, length = 20)
  private String type;

  @Column(name = "full_name", nullable = false, length = 120)
  private String fullName;

  @Column(nullable = false, length = 255)
  private String email;

  @Column(length = 40)
  private String phone;

  @Column(length = 200)
  private String organisation;

  @Column(name = "role_label", nullable = false, length = 40)
  private String roleLabel;

  @Column(length = 40)
  private String designation;

  @Column(name = "designation_other", length = 80)
  private String designationOther;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "course_id")
  private Course course;

  @Column(name = "students_requested")
  private Integer studentsRequested;

  @Column(length = 120)
  private String city;

  @Column(length = 120)
  private String state;

  private Integer learners;

  @Column(length = 1000)
  private String message;

  @Column(name = "consent_version", nullable = false, length = 40)
  private String consentVersion;

  @Column(name = "consent_at", nullable = false)
  private LocalDateTime consentAt;

  @Column(nullable = false, length = 30)
  private String status;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "assigned_to")
  private User assignedTo;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Column(name = "deleted_at")
  private LocalDateTime deletedAt;

  @Column(name = "status_before_archive", length = 30)
  private String statusBeforeArchive;

  @PrePersist
  void onCreate() {
    LocalDateTime now = com.qbitforce.learning.config.Time.now();
    createdAt = now;
    updatedAt = now;
  }

  @PreUpdate
  void onUpdate() {
    updatedAt = com.qbitforce.learning.config.Time.now();
  }

  public Long getId() {
    return id;
  }

  public String getType() {
    return type;
  }

  public void setType(String type) {
    this.type = type;
  }

  public String getFullName() {
    return fullName;
  }

  public void setFullName(String fullName) {
    this.fullName = fullName;
  }

  public String getEmail() {
    return email;
  }

  public void setEmail(String email) {
    this.email = email;
  }

  public String getPhone() {
    return phone;
  }

  public void setPhone(String phone) {
    this.phone = phone;
  }

  public String getOrganisation() {
    return organisation;
  }

  public void setOrganisation(String organisation) {
    this.organisation = organisation;
  }

  public String getRoleLabel() {
    return roleLabel;
  }

  public void setRoleLabel(String roleLabel) {
    this.roleLabel = roleLabel;
  }

  public String getDesignation() {
    return designation;
  }

  public void setDesignation(String designation) {
    this.designation = designation;
  }

  public String getDesignationOther() {
    return designationOther;
  }

  public void setDesignationOther(String designationOther) {
    this.designationOther = designationOther;
  }

  public Course getCourse() {
    return course;
  }

  public void setCourse(Course course) {
    this.course = course;
  }

  public Integer getLearners() {
    return learners;
  }

  public void setLearners(Integer learners) {
    this.learners = learners;
  }

  public Integer getStudentsRequested() {
    return studentsRequested;
  }

  public void setStudentsRequested(Integer studentsRequested) {
    this.studentsRequested = studentsRequested;
  }

  public String getCity() {
    return city;
  }

  public void setCity(String city) {
    this.city = city;
  }

  public String getState() {
    return state;
  }

  public void setState(String state) {
    this.state = state;
  }

  public String getMessage() {
    return message;
  }

  public void setMessage(String message) {
    this.message = message;
  }

  public String getConsentVersion() {
    return consentVersion;
  }

  public void setConsentVersion(String consentVersion) {
    this.consentVersion = consentVersion;
  }

  public LocalDateTime getConsentAt() {
    return consentAt;
  }

  public void setConsentAt(LocalDateTime consentAt) {
    this.consentAt = consentAt;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
  }

  public User getAssignedTo() {
    return assignedTo;
  }

  public void setAssignedTo(User assignedTo) {
    this.assignedTo = assignedTo;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }

  public LocalDateTime getUpdatedAt() {
    return updatedAt;
  }

  public LocalDateTime getDeletedAt() {
    return deletedAt;
  }

  public void setDeletedAt(LocalDateTime deletedAt) {
    this.deletedAt = deletedAt;
  }

  public String getStatusBeforeArchive() {
    return statusBeforeArchive;
  }

  public void setStatusBeforeArchive(String statusBeforeArchive) {
    this.statusBeforeArchive = statusBeforeArchive;
  }
}