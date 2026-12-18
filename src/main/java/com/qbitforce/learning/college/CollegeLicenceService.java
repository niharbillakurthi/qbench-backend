package com.qbitforce.learning.college;

import com.qbitforce.learning.access.AccessGrantCache;
import com.qbitforce.learning.access.CourseAccessRepository;
import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.auth.AuthService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.enquiry.Enquiry;
import com.qbitforce.learning.enquiry.EnquiryRepository;
import com.qbitforce.learning.enquiry.EnquiryService;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.RateLimiterService;
import com.qbitforce.learning.students.AccountLifecycleService;
import com.qbitforce.learning.students.StudentAccessEvents;
import com.qbitforce.learning.users.RefreshTokenRepository;
import com.qbitforce.learning.users.Role;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.TotpSecretRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CollegeLicenceService {

  private final CollegeRepository colleges;
  private final LicenceRepository licences;
  private final LicenceSeatRepository seats;
  private final LicenceSeatChangeRepository seatChanges;
  private final SeatRequestRepository seatRequests;
  private final EnquiryRepository enquiries;
  private final EnquiryService enquiryService;
  private final CourseRepository courses;
  private final UserRepository users;
  private final RoleRepository roles;
  private final AuthService auth;
  private final PasswordEncoder passwordEncoder;
  private final CourseAccessRepository courseAccess;
  private final AccessGrantCache grantCache;
  private final StudentAccessEvents events;
  private final RefreshTokenRepository refreshTokens;
  private final TotpSecretRepository totpSecrets;
  private final AccountLifecycleService lifecycle;
  private final AuditService audit;
  private final RateLimiterService rateLimiter;

  public CollegeLicenceService(
      CollegeRepository colleges,
      LicenceRepository licences,
      LicenceSeatRepository seats,
      LicenceSeatChangeRepository seatChanges,
      SeatRequestRepository seatRequests,
      EnquiryRepository enquiries,
      EnquiryService enquiryService,
      CourseRepository courses,
      UserRepository users,
      RoleRepository roles,
      AuthService auth,
      PasswordEncoder passwordEncoder,
      CourseAccessRepository courseAccess,
      AccessGrantCache grantCache,
      StudentAccessEvents events,
      RefreshTokenRepository refreshTokens,
      TotpSecretRepository totpSecrets,
      AccountLifecycleService lifecycle,
      AuditService audit,
      RateLimiterService rateLimiter) {
    this.colleges = colleges;
    this.licences = licences;
    this.seats = seats;
    this.seatChanges = seatChanges;
    this.seatRequests = seatRequests;
    this.enquiries = enquiries;
    this.enquiryService = enquiryService;
    this.courses = courses;
    this.users = users;
    this.roles = roles;
    this.auth = auth;
    this.passwordEncoder = passwordEncoder;
    this.courseAccess = courseAccess;
    this.grantCache = grantCache;
    this.events = events;
    this.refreshTokens = refreshTokens;
    this.totpSecrets = totpSecrets;
    this.lifecycle = lifecycle;
    this.audit = audit;
    this.rateLimiter = rateLimiter;
  }

  @Transactional
  public Map<String, Object> createFromEnquiry(
      AuthUser actor,
      Long enquiryId,
      String collegeName,
      String city,
      String state,
      List<String> allowedEmailDomains,
      Long courseId,
      Integer seatsTotal,
      LocalDateTime startsAt,
      LocalDateTime expiresAt,
      String adminName,
      String adminEmail,
      String ip) {
    Enquiry enquiry =
        enquiries
            .findById(enquiryId)
            .orElseThrow(() -> new ApiException(404, "That enquiry does not exist", null));
    if (enquiry.getDeletedAt() != null) {
      throw new ApiException(400, "That enquiry is archived", "VALIDATION");
    }
    if (!"COLLEGE".equals(enquiry.getType())) {
      throw new ApiException(400, "Enquiry must be a college request", "VALIDATION");
    }
    Long targetCourse =
        courseId != null ? courseId : enquiry.getCourse() == null ? null : enquiry.getCourse().getId();
    if (targetCourse == null) {
      throw new ApiException(400, "Choose a course for this licence", "VALIDATION");
    }
    courses
        .findById(targetCourse)
        .orElseThrow(() -> new ApiException(400, "That course does not exist", null));
    int total =
        seatsTotal != null
            ? seatsTotal
            : enquiry.getStudentsRequested() == null ? 1 : enquiry.getStudentsRequested();
    if (total < 1 || total > 10000) {
      throw new ApiException(400, "Seats must be between 1 and 10000", "VALIDATION");
    }
    LocalDateTime start = startsAt == null ? Time.now() : startsAt;
    if (expiresAt == null || !expiresAt.isAfter(start)) {
      throw new ApiException(400, "Expiry must be after start date", "VALIDATION");
    }
    String adminEmailNorm = com.qbitforce.learning.users.Emails.normalize(adminEmail);
    if (users.findByEmail(adminEmailNorm).isPresent()) {
      throw new ApiException(409, "A user with that email already exists", null);
    }

    College college = new College();
    college.setName(collegeName.trim());
    college.setCity(city.trim());
    college.setState(state.trim());
    if (allowedEmailDomains != null && !allowedEmailDomains.isEmpty()) {
      college.setAllowedEmailDomains(normalizeDomains(allowedEmailDomains));
    }
    college.setStatus("ACTIVE");
    college.setCreatedBy(users.getReferenceById(actor.id()));
    colleges.save(college);

    Licence licence = new Licence();
    licence.setCollege(college);
    licence.setCourse(courses.getReferenceById(targetCourse));
    licence.setSeatsTotal(total);
    licence.setStartsAt(start);
    licence.setExpiresAt(expiresAt);
    licence.setStatus("ACTIVE");
    licence.setEnquiry(enquiry);
    licence.setCreatedBy(users.getReferenceById(actor.id()));
    licences.save(licence);

    User admin = createCollegeAdmin(adminEmailNorm, adminName, college);
    Map<String, Object> share =
        auth.issueTemporaryPassword(admin, null, actor.email(), ip, "COLLEGE_LICENCE_CREATE");

    enquiry.setStatus("ACCESS_GRANTED");
    enquiries.save(enquiry);

    audit.record(
        actor.id(),
        actor.email(),
        "COLLEGE_LICENCE_CREATE",
        "licence",
        String.valueOf(licence.getId()),
        null,
        Map.of(
            "collegeId",
            college.getId(),
            "seatsTotal",
            total,
            "courseId",
            targetCourse,
            "enquiryId",
            enquiryId),
        ip);

    Map<String, Object> body = new LinkedHashMap<>(enquiryService.detail(enquiryId));
    body.put("collegeId", college.getId());
    body.put("licenceId", licence.getId());
    body.put("shareCredentials", share);
    return body;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> listColleges() {
    List<Map<String, Object>> rows = new ArrayList<>();
    for (College college : colleges.findActive()) {
      List<Licence> collegeLicences = licences.findByCollege_IdOrderByCreatedAtDesc(college.getId());
      if (collegeLicences.isEmpty()) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("collegeId", college.getId());
        row.put("collegeName", college.getName());
        row.put("collegeStatus", college.getStatus());
        row.put("studentCount", users.findStudentsByCollegeId(college.getId()).size());
        rows.add(row);
        continue;
      }
      for (Licence licence : collegeLicences) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("collegeId", college.getId());
        row.put("collegeName", college.getName());
        row.put("collegeStatus", college.getStatus());
        row.put("studentCount", users.findStudentsByCollegeId(college.getId()).size());
        row.put("licenceId", licence.getId());
        row.put("courseId", licence.getCourse().getId());
        row.put("courseTitle", licence.getCourse().getTitle());
        long used = seats.countActiveSeats(licence.getId());
        row.put("seatsUsed", used);
        row.put("seatsTotal", licence.getSeatsTotal());
        row.put("expiresAt", licence.getExpiresAt());
        row.put("status", licence.getStatus());
        rows.add(row);
      }
    }
    rows.sort(
        (a, b) ->
            String.valueOf(a.get("collegeName"))
                .compareToIgnoreCase(String.valueOf(b.get("collegeName"))));
    return rows;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> listDeletedColleges() {
    LocalDateTime cutoff = Time.now().minusDays(30);
    List<Map<String, Object>> rows = new ArrayList<>();
    for (College college : colleges.findDeleted()) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("collegeId", college.getId());
      row.put("collegeName", college.getName());
      row.put("deletedAt", college.getDeletedAt());
      row.put("restorable", college.getDeletedAt() != null && !college.getDeletedAt().isBefore(cutoff));
      row.put("permanentAllowed", college.getDeletedAt() != null && college.getDeletedAt().isBefore(cutoff));
      row.put("studentCount", users.findStudentsByCollegeId(college.getId()).size());
      row.put("adminCount", users.findCollegeAdminsByCollegeId(college.getId()).size());
      rows.add(row);
    }
    return rows;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> collegeDetail(Long collegeId) {
    College college = requireCollege(collegeId, true);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", college.getId());
    body.put("name", college.getName());
    body.put("city", college.getCity());
    body.put("state", college.getState());
    body.put("allowedEmailDomains", college.getAllowedEmailDomains());
    body.put("status", college.getStatus());
    body.put("deletedAt", college.getDeletedAt());
    int studentCount = users.findStudentsByCollegeId(collegeId).size();
    int adminCount = users.findCollegeAdminsByCollegeId(collegeId).size();
    body.put("studentCount", studentCount);
    body.put("adminCount", adminCount);
    body.put(
        "deleteImpact",
        "This will remove access for "
            + studentCount
            + " student"
            + (studentCount == 1 ? "" : "s")
            + " and "
            + adminCount
            + " college admin"
            + (adminCount == 1 ? "" : "s"));
    body.put(
        "licences",
        licences.findByCollege_IdOrderByCreatedAtDesc(collegeId).stream()
            .map(this::licenceSummary)
            .toList());
    body.put(
        "admins",
        users.findCollegeAdminsByCollegeId(collegeId).stream().map(this::adminSummary).toList());
    List<Map<String, Object>> changes = new ArrayList<>();
    for (Licence licence : licences.findByCollege_IdOrderByCreatedAtDesc(collegeId)) {
      for (LicenceSeatChange change :
          seatChanges.findByLicence_IdOrderByChangedAtDesc(licence.getId())) {
        changes.add(seatChangeRow(change));
      }
    }
    body.put("seatChanges", changes);
    body.put(
        "seatRequests",
        seatRequests.findByCollege_IdOrderByCreatedAtDesc(collegeId).stream()
            .map(this::seatRequestRow)
            .toList());
    return body;
  }

  @Transactional
  public Map<String, Object> setCollegeStatus(AuthUser actor, Long collegeId, String status, String ip) {
    College college = requireCollege(collegeId, false);
    String target = status == null ? "" : status.trim().toUpperCase();
    if (!"ACTIVE".equals(target) && !"SUSPENDED".equals(target)) {
      throw new ApiException(400, "Status must be ACTIVE or SUSPENDED", "VALIDATION");
    }
    String before = college.getStatus();
    college.setStatus(target);
    colleges.save(college);
    audit.record(
        actor.id(),
        actor.email(),
        "COLLEGE_STATUS_CHANGE",
        "college",
        String.valueOf(collegeId),
        Map.of("status", before),
        Map.of("status", target),
        ip);
    return collegeDetail(collegeId);
  }

  @Transactional
  public Map<String, Object> changeSeats(
      AuthUser actor, Long licenceId, int seatsTotal, String reason, String ip) {
    if (reason == null || reason.isBlank()) {
      throw new ApiException(400, "Reason is required", "VALIDATION");
    }
    if (seatsTotal < 1 || seatsTotal > 10000) {
      throw new ApiException(400, "Seats must be between 1 and 10000", "VALIDATION");
    }
    Licence licence =
        licences
            .findByIdForUpdate(licenceId)
            .orElseThrow(() -> new ApiException(404, "That licence does not exist", null));
    long used = seats.countActiveSeats(licenceId);
    if (seatsTotal < used) {
      int n = (int) used;
      String message =
          n + " students are using seats. Remove students first or choose " + n + " or more.";
      audit.record(
          actor.id(),
          actor.email(),
          "LICENCE_SEATS_REJECTED",
          "licence",
          String.valueOf(licenceId),
          Map.of("seatsTotal", licence.getSeatsTotal()),
          Map.of("requestedSeats", seatsTotal, "seatsUsed", used, "reason", reason.trim()),
          ip);
      throw new ApiException(400, message, "VALIDATION");
    }
    return applySeatChange(actor, licence, seatsTotal, reason.trim(), ip);
  }

  @Transactional
  public Map<String, Object> extendExpiry(
      AuthUser actor, Long licenceId, LocalDateTime expiresAt, String ip) {
    Licence licence =
        licences
            .findById(licenceId)
            .orElseThrow(() -> new ApiException(404, "That licence does not exist", null));
    if (expiresAt == null || !expiresAt.isAfter(licence.getStartsAt())) {
      throw new ApiException(400, "Expiry must be after start date", "VALIDATION");
    }
    LocalDateTime before = licence.getExpiresAt();
    licence.setExpiresAt(expiresAt);
    if ("EXPIRED".equals(licence.getStatus()) && expiresAt.isAfter(Time.now())) {
      licence.setStatus("ACTIVE");
    }
    licences.save(licence);
    courseAccess.updateCollegeExpiresAtForLicence(licenceId, expiresAt);
    publishAccessForLicence(licence);
    audit.record(
        actor.id(),
        actor.email(),
        "LICENCE_EXPIRY_EXTEND",
        "licence",
        String.valueOf(licenceId),
        Map.of("expiresAt", before),
        Map.of("expiresAt", expiresAt),
        ip);
    return licenceSummary(licence);
  }

  @Transactional
  public Map<String, Object> setLicenceStatus(
      AuthUser actor, Long licenceId, String status, String ip) {
    Licence licence =
        licences
            .findById(licenceId)
            .orElseThrow(() -> new ApiException(404, "That licence does not exist", null));
    LocalDateTime now = Time.now();
    String target = status == null ? "" : status.trim().toUpperCase();
    if ("ACTIVE".equals(target) && licence.getExpiresAt() != null && !licence.getExpiresAt().isAfter(now)) {
      target = "EXPIRED";
    }
    if (!"ACTIVE".equals(target) && !"SUSPENDED".equals(target) && !"EXPIRED".equals(target)) {
      throw new ApiException(400, "Status must be ACTIVE or SUSPENDED", "VALIDATION");
    }
    String before = licence.getStatus();
    licence.setStatus(target);
    licences.save(licence);
    if ("SUSPENDED".equals(target) || "EXPIRED".equals(target)) {
      publishAccessForLicence(licence);
      grantCache.clearAll();
    } else {
      publishAccessForLicence(licence);
    }
    audit.record(
        actor.id(),
        actor.email(),
        "LICENCE_STATUS",
        "licence",
        String.valueOf(licenceId),
        Map.of("status", before),
        Map.of("status", target),
        ip);
    return licenceSummary(licence);
  }

  @Transactional
  public Map<String, Object> addCollegeAdmin(
      AuthUser actor, Long collegeId, String email, String name, String ip) {
    College college =
        colleges
            .findById(collegeId)
            .orElseThrow(() -> new ApiException(404, "That college does not exist", null));
    String normalized = com.qbitforce.learning.users.Emails.normalize(email);
    if (users.findByEmail(normalized).isPresent()) {
      throw new ApiException(409, "A user with that email already exists", null);
    }
    User admin = createCollegeAdmin(normalized, name, college);
    Map<String, Object> share =
        auth.issueTemporaryPassword(admin, null, actor.email(), ip, "COLLEGE_ADMIN_CREATE");
    audit.record(
        actor.id(),
        actor.email(),
        "COLLEGE_ADMIN_CREATE",
        "user",
        String.valueOf(admin.getId()),
        null,
        Map.of("collegeId", collegeId, "email", normalized),
        ip);
    Map<String, Object> body = new LinkedHashMap<>(adminSummary(admin));
    body.put("shareCredentials", share);
    return body;
  }

  @Transactional
  public Map<String, Object> resetCollegeAdminPassword(
      AuthUser actor, Long collegeId, Long adminId, String temporaryPassword, String ip) {
    rateLimiter.checkAdminPasswordReset(actor.id());
    User admin = requireCollegeAdminUser(collegeId, adminId);
    Map<String, Object> share =
        auth.resetPasswordByAdministrator(
            admin, temporaryPassword, actor, ip, "ADMIN_PASSWORD_RESET");
    events.publishSessionRevoked(adminId);
    Map<String, Object> body = new LinkedHashMap<>(adminSummary(admin));
    body.put("shareCredentials", share);
    return body;
  }

  @Transactional
  public void resetCollegeAdminTwoFactor(AuthUser actor, Long collegeId, Long adminId, String ip) {
    User admin = requireCollegeAdminUser(collegeId, adminId);
    admin.setTotpEnabled(false);
    admin.setTwoFactorRequired(true);
    users.save(admin);
    totpSecrets.findById(adminId).ifPresent(totpSecrets::delete);
    refreshTokens.revokeForUser(adminId, Time.now());
    events.publishSessionRevoked(adminId);
    audit.record(
        actor.id(),
        actor.email(),
        "COLLEGE_ADMIN_2FA_RESET",
        "user",
        String.valueOf(adminId),
        null,
        Map.of(),
        ip);
  }

  @Transactional
  public void deleteCollegeAdmin(AuthUser actor, Long collegeId, Long adminId, String ip) {
    User admin = requireCollegeAdminUser(collegeId, adminId);
    lifecycle.softDelete(actor, admin, "COLLEGE_ADMIN_DELETE", ip);
  }

  @Transactional
  public void deleteCollege(AuthUser actor, Long collegeId, String confirmName, String ip) {
    College college = requireCollege(collegeId, false);
    if (!"SUSPENDED".equals(college.getStatus())) {
      throw new ApiException(400, "Suspend the college first", "VALIDATION");
    }
    assertConfirmName(college, confirmName);
    int studentCount = users.findStudentsByCollegeId(collegeId).size();
    int adminCount = users.findCollegeAdminsByCollegeId(collegeId).size();
    LocalDateTime now = Time.now();
    List<Licence> collegeLicences = licences.findByCollege_IdOrderByCreatedAtDesc(collegeId);
    for (Licence licence : collegeLicences) {
      Long courseId = licence.getCourse().getId();
      List<Long> userIds = seats.findActiveUserIdsByLicence(licence.getId());
      courseAccess.revokeActiveForLicence(licence.getId(), now);
      licence.setStatus("SUSPENDED");
      licences.save(licence);
      for (Long userId : userIds) {
        grantCache.clear(userId, courseId);
        events.publishAccessChanged(userId, courseId);
      }
    }
    for (User admin : users.findCollegeAdminsByCollegeId(collegeId)) {
      admin.setDisabledAt(now);
      users.save(admin);
      refreshTokens.revokeForUser(admin.getId(), now);
    }
    college.setDeletedAt(now);
    colleges.save(college);
    audit.record(
        actor.id(),
        actor.email(),
        "COLLEGE_SOFT_DELETE",
        "college",
        String.valueOf(collegeId),
        Map.of("name", college.getName()),
        Map.of(
            "studentCount",
            studentCount,
            "adminCount",
            adminCount,
            "licencesEnded",
            collegeLicences.size()),
        ip);
  }

  @Transactional
  public Map<String, Object> restoreCollege(AuthUser actor, Long collegeId, String ip) {
    College college = requireCollege(collegeId, true);
    if (college.getDeletedAt() == null) {
      throw new ApiException(400, "That college is not deleted", "VALIDATION");
    }
    if (college.getDeletedAt().isBefore(Time.now().minusDays(30))) {
      throw new ApiException(400, "Restore window of 30 days has expired", "VALIDATION");
    }
    college.setDeletedAt(null);
    college.setStatus("SUSPENDED");
    colleges.save(college);
    for (Licence licence : licences.findByCollege_IdOrderByCreatedAtDesc(collegeId)) {
      licence.setStatus("SUSPENDED");
      licences.save(licence);
    }
    audit.record(
        actor.id(),
        actor.email(),
        "COLLEGE_RESTORE",
        "college",
        String.valueOf(collegeId),
        null,
        Map.of("status", "SUSPENDED", "adminsRemainDisabled", true),
        ip);
    return collegeDetail(collegeId);
  }

  @Transactional
  public void permanentlyDeleteCollege(
      AuthUser actor, Long collegeId, String confirmName, String ip) {
    College college = requireCollege(collegeId, true);
    if (college.getDeletedAt() == null) {
      throw new ApiException(400, "Soft-delete the college first", "VALIDATION");
    }
    if (!college.getDeletedAt().isBefore(Time.now().minusDays(30))) {
      throw new ApiException(400, "Permanent delete is only allowed after 30 days", "VALIDATION");
    }
    assertConfirmName(college, confirmName);
    String collegeName = college.getName();
    List<User> students = List.copyOf(users.findStudentsByCollegeId(collegeId));
    for (User student : students) {
      lifecycle.permanentlyDelete(actor, student, student.getEmail(), ip);
    }
    for (User admin : List.copyOf(users.findCollegeAdminsByCollegeId(collegeId))) {
      lifecycle.softDelete(actor, admin, "COLLEGE_ADMIN_DELETE", ip);
    }
    seatRequests.deleteByCollegeId(collegeId);
    LocalDateTime now = Time.now();
    List<Licence> collegeLicences = licences.findByCollege_IdOrderByCreatedAtDesc(collegeId);
    for (Licence licence : collegeLicences) {
      courseAccess.revokeActiveForLicence(licence.getId(), now);
      courseAccess.clearLicenceId(licence.getId());
      seats.deleteByLicenceId(licence.getId());
      seatChanges.deleteByLicenceId(licence.getId());
      licences.delete(licence);
    }
    users.clearCollegeId(collegeId);
    colleges.delete(college);
    audit.record(
        actor.id(),
        actor.email(),
        "COLLEGE_PERMANENT_DELETE",
        "college",
        String.valueOf(collegeId),
        Map.of("name", collegeName),
        Map.of("studentsAnonymised", students.size(), "licencesRemoved", collegeLicences.size()),
        ip);
  }

  private College requireCollege(Long collegeId, boolean allowDeleted) {
    College college =
        colleges
            .findById(collegeId)
            .orElseThrow(() -> new ApiException(404, "That college does not exist", null));
    if (!allowDeleted && college.getDeletedAt() != null) {
      throw new ApiException(404, "That college does not exist", null);
    }
    return college;
  }

  private static void assertConfirmName(College college, String confirmName) {
    if (confirmName == null || !confirmName.trim().equals(college.getName())) {
      throw new ApiException(400, "Type the college name to confirm", "VALIDATION");
    }
  }

  @Transactional
  public Map<String, Object> approveSeatRequest(AuthUser actor, Long requestId, String ip) {
    SeatRequest request =
        seatRequests
            .findById(requestId)
            .orElseThrow(() -> new ApiException(404, "That seat request does not exist", null));
    if (!"PENDING".equals(request.getStatus())) {
      throw new ApiException(400, "That request is already decided", "VALIDATION");
    }
    Licence licence =
        licences
            .findByIdForUpdate(request.getLicence().getId())
            .orElseThrow(() -> new ApiException(404, "That licence does not exist", null));
    int newTotal = licence.getSeatsTotal() + request.getExtraSeats();
    applySeatChange(actor, licence, newTotal, "Approved seat request #" + requestId, ip);
    request.setStatus("APPROVED");
    request.setDecidedBy(users.getReferenceById(actor.id()));
    seatRequests.save(request);
    return seatRequestRow(request);
  }

  @Transactional
  public Map<String, Object> rejectSeatRequest(AuthUser actor, Long requestId, String ip) {
    SeatRequest request =
        seatRequests
            .findById(requestId)
            .orElseThrow(() -> new ApiException(404, "That seat request does not exist", null));
    if (!"PENDING".equals(request.getStatus())) {
      throw new ApiException(400, "That request is already decided", "VALIDATION");
    }
    request.setStatus("REJECTED");
    request.setDecidedBy(users.getReferenceById(actor.id()));
    seatRequests.save(request);
    audit.record(
        actor.id(),
        actor.email(),
        "SEAT_REQUEST_REJECT",
        "seat_request",
        String.valueOf(requestId),
        null,
        Map.of(),
        ip);
    return seatRequestRow(request);
  }

  Map<String, Object> applySeatChange(
      AuthUser actor, Licence licence, int seatsTotal, String reason, String ip) {
    int old = licence.getSeatsTotal();
    licence.setSeatsTotal(seatsTotal);
    licences.save(licence);
    LicenceSeatChange change = new LicenceSeatChange();
    change.setLicence(licence);
    change.setOldSeats(old);
    change.setNewSeats(seatsTotal);
    change.setReason(reason);
    change.setChangedBy(users.getReferenceById(actor.id()));
    change.setChangedAt(Time.now());
    seatChanges.save(change);
    audit.record(
        actor.id(),
        actor.email(),
        "LICENCE_SEATS_CHANGE",
        "licence",
        String.valueOf(licence.getId()),
        Map.of("seatsTotal", old),
        Map.of("seatsTotal", seatsTotal, "reason", reason),
        ip);
    return licenceSummary(licence);
  }

  private User createCollegeAdmin(String email, String name, College college) {
    Role role =
        roles
            .findByName("COLLEGE_ADMIN")
            .orElseThrow(() -> new IllegalStateException("COLLEGE_ADMIN role is missing"));
    User user = new User();
    user.setEmail(email);
    user.setName(name == null || name.isBlank() ? email : name.trim());
    user.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));
    user.setMustChangePassword(true);
    user.setTwoFactorRequired(false);
    user.setTotpEnabled(false);
    user.setCollege(college);
    user.getRoles().add(role);
    return users.save(user);
  }

  private User requireCollegeAdminUser(Long collegeId, Long adminId) {
    User admin =
        users
            .findById(adminId)
            .orElseThrow(() -> new ApiException(404, "That admin does not exist", null));
    if (admin.getCollege() == null || !admin.getCollege().getId().equals(collegeId)) {
      throw new ApiException(404, "That admin does not exist", null);
    }
    if (admin.getRoles().stream().noneMatch(r -> "COLLEGE_ADMIN".equals(r.getName()))) {
      throw new ApiException(404, "That admin does not exist", null);
    }
    return admin;
  }

  private void publishAccessForLicence(Licence licence) {
    Long courseId = licence.getCourse().getId();
    for (Long userId : seats.findActiveUserIdsByLicence(licence.getId())) {
      grantCache.clear(userId, courseId);
      events.publishAccessChanged(userId, courseId);
    }
  }

  private static List<String> normalizeDomains(List<String> domains) {
    return domains.stream()
        .map(d -> d == null ? "" : d.trim().toLowerCase())
        .filter(d -> !d.isBlank())
        .distinct()
        .toList();
  }

  private Map<String, Object> licenceSummary(Licence licence) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", licence.getId());
    row.put("courseId", licence.getCourse().getId());
    row.put("courseTitle", licence.getCourse().getTitle());
    row.put("seatsTotal", licence.getSeatsTotal());
    row.put("seatsUsed", seats.countActiveSeats(licence.getId()));
    row.put("startsAt", licence.getStartsAt());
    row.put("expiresAt", licence.getExpiresAt());
    row.put("status", licence.getStatus());
    return row;
  }

  private Map<String, Object> adminSummary(User user) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", user.getId());
    row.put("email", user.getEmail());
    row.put("name", user.getName());
    return row;
  }

  private Map<String, Object> seatChangeRow(LicenceSeatChange change) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("licenceId", change.getLicence().getId());
    row.put("oldSeats", change.getOldSeats());
    row.put("newSeats", change.getNewSeats());
    row.put("reason", change.getReason());
    row.put("changedBy", change.getChangedBy() == null ? null : change.getChangedBy().getId());
    row.put("changedAt", change.getChangedAt());
    return row;
  }

  private Map<String, Object> seatRequestRow(SeatRequest request) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", request.getId());
    row.put("licenceId", request.getLicence().getId());
    row.put("extraSeats", request.getExtraSeats());
    row.put("message", request.getMessage());
    row.put("status", request.getStatus());
    row.put("createdAt", request.getCreatedAt());
    return row;
  }
}