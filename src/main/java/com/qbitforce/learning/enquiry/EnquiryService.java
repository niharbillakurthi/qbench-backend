package com.qbitforce.learning.enquiry;

import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.auth.AuthService;
import com.qbitforce.learning.college.LicenceRepository;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.Course;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.mail.MailService;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.settings.SettingsService;
import com.qbitforce.learning.college.Licence;
import com.qbitforce.learning.students.StudentProvisioning;
import com.qbitforce.learning.users.Emails;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EnquiryService {

  private final EnquiryRepository enquiries;
  private final EnquiryNoteRepository notes;
  private final CourseRepository courses;
  private final UserRepository users;
  private final LicenceRepository licences;
  private final SettingsService settings;
  private final MailService mail;
  private final CourseAccessService access;
  private final AuthService auth;
  private final StudentProvisioning provisioning;
  private final AuditService audit;
  private final EnquiryEvents events;

  public EnquiryService(
      EnquiryRepository enquiries,
      EnquiryNoteRepository notes,
      CourseRepository courses,
      UserRepository users,
      LicenceRepository licences,
      SettingsService settings,
      MailService mail,
      CourseAccessService access,
      AuthService auth,
      StudentProvisioning provisioning,
      AuditService audit,
      EnquiryEvents events) {
    this.enquiries = enquiries;
    this.notes = notes;
    this.courses = courses;
    this.users = users;
    this.licences = licences;
    this.settings = settings;
    this.mail = mail;
    this.access = access;
    this.auth = auth;
    this.provisioning = provisioning;
    this.audit = audit;
    this.events = events;
  }

  private static final java.util.Set<String> COLLEGE_DESIGNATIONS =
      java.util.Set.of("FACULTY", "HOD", "PRINCIPAL", "TPO", "OTHER");

  @Transactional
  public Map<String, Object> submit(
      String type,
      String fullName,
      String email,
      String phone,
      String organisation,
      String roleLabel,
      String designation,
      String designationOther,
      Integer studentsRequested,
      String city,
      String state,
      Long courseId,
      Integer learners,
      String message,
      String consentVersion) {
    Map<String, String> site = settings.adminSettings();
    String requiredConsent = site.getOrDefault("consentVersion", "2026-03-01");
    if (consentVersion == null || !consentVersion.equals(requiredConsent)) {
      throw new ApiException(400, "Please accept the current privacy consent", "CONSENT");
    }
    String normalizedType = type == null ? "" : type.trim().toUpperCase();
    if ("COLLEGE".equals(normalizedType)) {
      validateCollegeEnquiry(
          organisation, designation, designationOther, city, state, courseId, studentsRequested, phone);
    } else if (roleLabel == null || roleLabel.isBlank()) {
      throw new ApiException(400, "Role is required", "VALIDATION");
    }
    Enquiry row = new Enquiry();
    row.setType(normalizedType);
    row.setFullName(fullName.trim());
    row.setEmail(com.qbitforce.learning.users.Emails.normalize(email));
    row.setPhone(blankToNull(phone));
    if ("COLLEGE".equals(normalizedType)) {
      row.setOrganisation(organisation.trim());
      row.setDesignation(designation.trim().toUpperCase());
      row.setCity(city.trim());
      row.setState(state.trim());
      row.setStudentsRequested(studentsRequested);
      row.setLearners(studentsRequested);
      if ("OTHER".equalsIgnoreCase(designation)) {
        row.setDesignationOther(designationOther.trim());
        row.setRoleLabel(designationOther.trim());
      } else {
        row.setRoleLabel(designation.trim().toUpperCase());
      }
    } else {
      row.setOrganisation(blankToNull(organisation));
      row.setRoleLabel(roleLabel.trim());
    }
    if (courseId != null) {
      Course course =
          courses
              .findById(courseId)
              .orElseThrow(() -> new ApiException(400, "That course does not exist", null));
      row.setCourse(course);
    }
    if (!"COLLEGE".equals(normalizedType)) {
      row.setLearners(learners);
    }
    if ("COLLEGE".equals(normalizedType) && (message == null || message.isBlank())) {
      throw new ApiException(400, "Message is required", "VALIDATION");
    }
    row.setMessage(blankToNull(message));
    row.setConsentVersion(consentVersion);
    row.setConsentAt(Time.now());
    row.setStatus("NEW");
    enquiries.save(row);
    String sales = site.getOrDefault("salesEmail", "sales@qbitforce.example");
    String autoReply = site.getOrDefault("enquiryAutoReply", "");
    mail.send(
        sales,
        "New enquiry from " + row.getFullName(),
        "Type: "
            + row.getType()
            + "\nEmail: "
            + row.getEmail()
            + "\nCourse: "
            + (row.getCourse() == null ? "-" : row.getCourse().getTitle())
            + "\n\n"
            + (row.getMessage() == null ? "" : row.getMessage()));
    if (!autoReply.isBlank()) {
      mail.send(row.getEmail(), "We received your enquiry", autoReply);
    }
    events.publish();
    return Map.of("id", row.getId(), "status", row.getStatus());
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> list(String status, String type, String email) {
    return enquiries.search(blankToNull(status), blankToNull(type), blankToNull(email)).stream()
        .map(this::summary)
        .toList();
  }

  @Transactional(readOnly = true)
  public Map<String, Object> detail(Long id) {
    Enquiry row =
        enquiries
            .findById(id)
            .orElseThrow(() -> new ApiException(404, "That enquiry does not exist", null));
    Map<String, Object> body = new LinkedHashMap<>(summary(row));
    body.put(
        "notes",
        notes.findByEnquiry_IdOrderByCreatedAtAsc(id).stream()
            .map(
                note -> {
                  Map<String, Object> item = new LinkedHashMap<>();
                  item.put("id", note.getId());
                  item.put("body", note.getBody());
                  item.put("authorId", note.getAuthor().getId());
                  item.put("authorName", note.getAuthor().getName());
                  item.put("createdAt", note.getCreatedAt());
                  return item;
                })
            .toList());
    linkedLogin(row.getEmail()).ifPresent(user -> body.put("linkedLogin", linkedLoginSummary(user)));
    body.put("linkedAccounts", linkedAccounts(row));
    return body;
  }

  @Transactional
  public Map<String, Object> addNote(AuthUser actor, Long id, String body, String ip) {
    Enquiry enquiry =
        enquiries
            .findById(id)
            .orElseThrow(() -> new ApiException(404, "That enquiry does not exist", null));
    EnquiryNote note = new EnquiryNote();
    note.setEnquiry(enquiry);
    note.setAuthor(users.getReferenceById(actor.id()));
    note.setBody(body.trim());
    notes.save(note);
    events.publish();
    return detail(id);
  }

  @Transactional
  public Map<String, Object> assign(AuthUser actor, Long id, Long assigneeId, String ip) {
    Enquiry row = require(id);
    if (assigneeId == null) {
      row.setAssignedTo(null);
    } else {
      row.setAssignedTo(
          users
              .findById(assigneeId)
              .orElseThrow(() -> new ApiException(404, "That assignee does not exist", null)));
    }
    enquiries.save(row);
    events.publish();
    return detail(id);
  }

  @Transactional
  public Map<String, Object> updateStatus(AuthUser actor, Long id, String status, String ip) {
    Enquiry row = require(id);
    row.setStatus(status);
    enquiries.save(row);
    events.publish();
    return detail(id);
  }

  @Transactional
  public void delete(AuthUser actor, Long id, String ip) {
    Enquiry row = require(id);
    if (row.getDeletedAt() != null) {
      throw new ApiException(400, "That enquiry is already archived", "VALIDATION");
    }
    Map<String, Object> before = summary(row);
    Map<String, Object> accounts = linkedAccounts(row);
    row.setStatusBeforeArchive(row.getStatus());
    row.setStatus("ARCHIVED");
    row.setDeletedAt(Time.now());
    enquiries.save(row);
    Map<String, Object> after = new LinkedHashMap<>(accounts);
    after.put("archived", true);
    after.put("accountsUntouched", true);
    audit.record(
        actor.id(),
        actor.email(),
        "ENQUIRY_ARCHIVE",
        "enquiry",
        String.valueOf(id),
        before,
        after,
        ip);
    events.publish();
  }

  @Transactional
  public Map<String, Object> restore(AuthUser actor, Long id, String ip) {
    Enquiry row = require(id);
    if (row.getDeletedAt() == null) {
      throw new ApiException(400, "That enquiry is not archived", "VALIDATION");
    }
    Map<String, Object> before = summary(row);
    String previous =
        row.getStatusBeforeArchive() == null || "ARCHIVED".equals(row.getStatusBeforeArchive())
            ? "CONTACTED"
            : row.getStatusBeforeArchive();
    row.setStatus(previous);
    row.setStatusBeforeArchive(null);
    row.setDeletedAt(null);
    enquiries.save(row);
    audit.record(
        actor.id(),
        actor.email(),
        "ENQUIRY_RESTORE",
        "enquiry",
        String.valueOf(id),
        before,
        summary(row),
        ip);
    events.publish();
    return detail(id);
  }

  @Transactional
  public void permanentlyDelete(AuthUser actor, Long id, String ip) {
    Enquiry row = require(id);
    if (row.getDeletedAt() == null) {
      throw new ApiException(400, "Archive the enquiry before permanent delete", "VALIDATION");
    }
    Map<String, Object> before = summary(row);
    Map<String, Object> accounts = linkedAccounts(row);
    licences.clearEnquiryId(id);
    notes.deleteByEnquiryId(id);
    enquiries.delete(row);
    Map<String, Object> after = new LinkedHashMap<>(accounts);
    after.put("permanentlyDeleted", true);
    after.put("accountsUntouched", true);
    audit.record(
        actor.id(),
        actor.email(),
        "ENQUIRY_PERMANENT_DELETE",
        "enquiry",
        String.valueOf(id),
        before,
        after,
        ip);
    events.publish();
  }

  private Optional<User> linkedLogin(String email) {
    return users
        .findByEmail(Emails.normalize(email))
        .filter(user -> user.getDeletedAt() == null)
        .filter(
            user ->
                user.getRoles().stream()
                    .anyMatch(
                        role ->
                            "STUDENT".equals(role.getName())
                                || "COLLEGE_ADMIN".equals(role.getName())))
        .filter(
            user ->
                user.getRoles().stream()
                    .noneMatch(
                        role ->
                            "SUPER_ADMIN".equals(role.getName())
                                || "ADMIN".equals(role.getName())));
  }

  private Map<String, Object> linkedLoginSummary(User user) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", user.getId());
    body.put("email", user.getEmail());
    body.put("name", user.getName());
    body.put(
        "roles",
        user.getRoles().stream().map(role -> role.getName()).sorted().toList());
    return body;
  }

  private Map<String, Object> linkedAccounts(Enquiry row) {
    Map<String, Object> body = new LinkedHashMap<>();
    Optional<User> login = linkedLogin(row.getEmail());
    boolean student =
        login.filter(user -> user.getRoles().stream().anyMatch(r -> "STUDENT".equals(r.getName())))
            .isPresent();
    List<Licence> linkedLicences = licences.findByEnquiry_Id(row.getId());
    boolean college = !linkedLicences.isEmpty();
    body.put("student", student);
    body.put("college", college);
    body.put("studentCount", student ? 1 : 0);
    body.put("collegeCount", college ? 1 : 0);
    if (college) {
      body.put("collegeName", linkedLicences.getFirst().getCollege().getName());
    }
    return body;
  }

  @Transactional
  public Map<String, Object> grantAccess(
      AuthUser actor, Long id, Long courseId, Integer days, String note, String ip) {
    assertMayGrant(actor);
    Enquiry row = require(id);
    if (courseId == null && row.getCourse() == null) {
      throw new ApiException(400, "Choose a course for this grant", null);
    }
    Long targetCourse = courseId == null ? row.getCourse().getId() : courseId;
    int duration;
    if (days != null) {
      if (days < 1 || days > 3650) {
        throw new ApiException(400, "Access days must be between 1 and 3650", "VALIDATION");
      }
      duration = days;
    } else {
      try {
        duration =
            Integer.parseInt(settings.adminSettings().getOrDefault("defaultAccessDays", "365"));
      } catch (NumberFormatException exception) {
        duration = 365;
      }
      if (duration < 1) {
        duration = 365;
      }
    }
    User student = provisioning.findOrCreateStudent(row.getEmail(), row.getFullName());
    access.grant(actor, student.getId(), targetCourse, "ENQUIRY", duration, note, ip);
    Map<String, Object> share = auth.inviteForAdminShare(student, actor.email(), ip);
    row.setCourse(courses.getReferenceById(targetCourse));
    row.setStatus("ACCESS_GRANTED");
    enquiries.save(row);
    events.publish();
    Map<String, Object> body = new LinkedHashMap<>(detail(id));
    body.put("shareCredentials", share);
    return body;
  }

  /**
   * Marks the enquiry as not proceeding and revokes any active course grant for that email +
   * course.
   */
  @Transactional
  public Map<String, Object> declineAccess(AuthUser actor, Long id, String note, String ip) {
    assertMayGrant(actor);
    Enquiry row = require(id);
    Map<String, Object> before = summary(row);
    Long courseId = row.getCourse() == null ? null : row.getCourse().getId();
    int revoked = 0;
    if (courseId != null) {
      User student = users.findByEmail(row.getEmail()).orElse(null);
      if (student != null) {
        revoked = access.revokeActiveForUserAndCourse(actor, student.getId(), courseId, ip);
      }
    }
    row.setStatus("NOT_PROCEEDING");
    enquiries.save(row);
    if (note != null && !note.isBlank()) {
      EnquiryNote entry = new EnquiryNote();
      entry.setEnquiry(row);
      entry.setAuthor(users.getReferenceById(actor.id()));
      entry.setBody(note.trim());
      notes.save(entry);
    }
    audit.record(
        actor.id(),
        actor.email(),
        "ENQUIRY_DECLINE",
        "enquiry",
        String.valueOf(id),
        before,
        Map.of("status", "NOT_PROCEEDING", "revokedGrants", revoked),
        ip);
    events.publish();
    return detail(id);
  }

  private void assertMayGrant(AuthUser actor) {
    // Content ADMIN is read-only on enquiries when allowed; only super admins grant access.
    if (!actor.hasRole("SUPER_ADMIN")) {
      throw new ApiException(403, "You do not have access to this resource", null);
    }
  }

  private Enquiry require(Long id) {
    return enquiries
        .findById(id)
        .orElseThrow(() -> new ApiException(404, "That enquiry does not exist", null));
  }

  private Map<String, Object> summary(Enquiry row) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", row.getId());
    body.put("type", row.getType());
    body.put("fullName", row.getFullName());
    body.put("email", row.getEmail());
    body.put("phone", row.getPhone());
    body.put("organisation", row.getOrganisation());
    body.put("roleLabel", row.getRoleLabel());
    body.put("designation", row.getDesignation());
    body.put("designationOther", row.getDesignationOther());
    body.put("studentsRequested", row.getStudentsRequested());
    body.put("city", row.getCity());
    body.put("state", row.getState());
    body.put("courseId", row.getCourse() == null ? null : row.getCourse().getId());
    body.put("courseTitle", row.getCourse() == null ? null : row.getCourse().getTitle());
    body.put("learners", row.getLearners());
    body.put("message", row.getMessage());
    body.put("status", row.getStatus());
    body.put("archived", row.getDeletedAt() != null);
    body.put("deletedAt", row.getDeletedAt());
    body.put("assignedTo", row.getAssignedTo() == null ? null : row.getAssignedTo().getId());
    body.put(
        "assignedName", row.getAssignedTo() == null ? null : row.getAssignedTo().getName());
    body.put("createdAt", row.getCreatedAt());
    body.put("updatedAt", row.getUpdatedAt());
    return body;
  }

  private static String blankToNull(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    return value.trim();
  }

  private static void validateCollegeEnquiry(
      String organisation,
      String designation,
      String designationOther,
      String city,
      String state,
      Long courseId,
      Integer studentsRequested,
      String phone) {
    if (organisation == null || organisation.isBlank()) {
      throw new ApiException(400, "College name is required", "VALIDATION");
    }
    if (designation == null || designation.isBlank()) {
      throw new ApiException(400, "Designation is required", "VALIDATION");
    }
    String des = designation.trim().toUpperCase();
    if (!COLLEGE_DESIGNATIONS.contains(des)) {
      throw new ApiException(400, "Designation is not valid", "VALIDATION");
    }
    if ("OTHER".equals(des)) {
      if (designationOther == null || designationOther.isBlank()) {
        throw new ApiException(400, "Please describe your designation", "VALIDATION");
      }
      if (designationOther.trim().length() > 80) {
        throw new ApiException(400, "Designation text is too long", "VALIDATION");
      }
    }
    if (city == null || city.isBlank() || state == null || state.isBlank()) {
      throw new ApiException(400, "City and state are required", "VALIDATION");
    }
    if (courseId == null) {
      throw new ApiException(400, "Course is required", "VALIDATION");
    }
    if (studentsRequested == null || studentsRequested < 1 || studentsRequested > 10000) {
      throw new ApiException(400, "Students requested must be between 1 and 10000", "VALIDATION");
    }
    if (phone == null || phone.isBlank()) {
      throw new ApiException(400, "Phone is required", "VALIDATION");
    }
  }
}