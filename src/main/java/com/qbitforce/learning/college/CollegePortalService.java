package com.qbitforce.learning.college;

import com.qbitforce.learning.access.AccessGrantCache;
import com.qbitforce.learning.access.CourseAccessRepository;
import com.qbitforce.learning.access.CourseAccessService;
import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.auth.AuthService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.progress.CourseProgress;
import com.qbitforce.learning.progress.CourseProgressRepository;
import com.qbitforce.learning.quiz.QuizAttemptRepository;
import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.RateLimiterService;
import com.qbitforce.learning.students.AccountLifecycleService;
import com.qbitforce.learning.students.StudentAccessEvents;
import com.qbitforce.learning.users.Emails;
import com.qbitforce.learning.users.RefreshTokenRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CollegePortalService {

  private final UserRepository users;
  private final LicenceRepository licences;
  private final LicenceSeatRepository seats;
  private final SeatRequestRepository seatRequests;
  private final CourseAccessService access;
  private final CourseAccessRepository courseAccess;
  private final AuthService auth;
  private final AccessGrantCache grantCache;
  private final StudentAccessEvents events;
  private final RefreshTokenRepository refreshTokens;
  private final CourseProgressRepository courseProgress;
  private final QuizAttemptRepository quizAttempts;
  private final RateLimiterService rateLimiter;
  private final AuditService audit;
  private final EntityManager entityManager;
  private final AccountLifecycleService lifecycle;

  public CollegePortalService(
      UserRepository users,
      LicenceRepository licences,
      LicenceSeatRepository seats,
      SeatRequestRepository seatRequests,
      CourseAccessService access,
      CourseAccessRepository courseAccess,
      AuthService auth,
      AccessGrantCache grantCache,
      StudentAccessEvents events,
      RefreshTokenRepository refreshTokens,
      CourseProgressRepository courseProgress,
      QuizAttemptRepository quizAttempts,
      RateLimiterService rateLimiter,
      AuditService audit,
      EntityManager entityManager,
      AccountLifecycleService lifecycle) {
    this.users = users;
    this.licences = licences;
    this.seats = seats;
    this.seatRequests = seatRequests;
    this.access = access;
    this.courseAccess = courseAccess;
    this.auth = auth;
    this.grantCache = grantCache;
    this.events = events;
    this.refreshTokens = refreshTokens;
    this.courseProgress = courseProgress;
    this.quizAttempts = quizAttempts;
    this.rateLimiter = rateLimiter;
    this.audit = audit;
    this.entityManager = entityManager;
    this.lifecycle = lifecycle;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> dashboard(AuthUser actor) {
    College college = requireCollege(actor);
    List<Map<String, Object>> cards = new ArrayList<>();
    for (Licence licence : licences.findByCollege_IdOrderByCreatedAtDesc(college.getId())) {
      long used = seats.countActiveSeats(licence.getId());
      Map<String, Object> card = new LinkedHashMap<>();
      card.put("licenceId", licence.getId());
      card.put("courseId", licence.getCourse().getId());
      card.put("courseTitle", licence.getCourse().getTitle());
      card.put("seatsUsed", used);
      card.put("seatsTotal", licence.getSeatsTotal());
      card.put("seatsLeft", Math.max(0, licence.getSeatsTotal() - used));
      card.put("expiresAt", licence.getExpiresAt());
      card.put("status", licence.getStatus());
      String banner = null;
      if ("SUSPENDED".equals(licence.getStatus())) {
        banner = "Licence suspended";
      } else if ("EXPIRED".equals(licence.getStatus())
          || (licence.getExpiresAt() != null && !licence.getExpiresAt().isAfter(Time.now()))) {
        banner = "Licence expired";
      }
      card.put("banner", banner);
      cards.add(card);
    }
    Map<String, Object> stats = overviewStats(college, primaryLicence(college));
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("licences", cards);
    body.put("stats", stats);
    return body;
  }

  @Transactional
  public Map<String, Object> createSeatRequest(
      AuthUser actor, Long licenceId, int extraSeats, String message) {
    College college = requireCollege(actor);
    Licence licence = requireLicenceForCollege(licenceId, college.getId());
    if (extraSeats < 1 || extraSeats > 10000) {
      throw new ApiException(400, "Extra seats must be between 1 and 10000", "VALIDATION");
    }
    SeatRequest row = new SeatRequest();
    row.setCollege(college);
    row.setLicence(licence);
    row.setExtraSeats(extraSeats);
    if (message != null && !message.isBlank()) {
      row.setMessage(message.trim());
    }
    row.setStatus("PENDING");
    seatRequests.save(row);
    return Map.of("id", row.getId(), "status", row.getStatus());
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> listStudents(AuthUser actor, String query, String status) {
    College college = requireCollege(actor);
    return users.findStudentsByCollegeId(college.getId()).stream()
        .filter(
            user -> {
              if (status == null || status.isBlank()) {
                return true;
              }
              boolean disabled = user.getDisabledAt() != null;
              return "disabled".equalsIgnoreCase(status) ? disabled : !disabled;
            })
        .filter(
            user -> {
              if (query == null || query.isBlank()) {
                return true;
              }
              String q = query.trim().toLowerCase();
              return user.getEmail().toLowerCase().contains(q)
                  || user.getName().toLowerCase().contains(q)
                  || (user.getRollNumber() != null
                      && user.getRollNumber().toLowerCase().contains(q));
            })
        .sorted((a, b) -> a.getEmail().compareToIgnoreCase(b.getEmail()))
        .map(this::studentSummary)
        .toList();
  }

  @Transactional
  public Map<String, Object> addStudent(
      AuthUser actor,
      Long licenceId,
      String name,
      String email,
      String rollNumber,
      Boolean keepProgress,
      String ip) {
    College college = requireCollege(actor);
    Licence licence = lockLicenceForCollege(licenceId, college.getId());
    String normalized = Emails.normalize(email);
    validateStudentEmail(college, normalized);
    Map<String, Object> lifecycleResult =
        lifecycle.addOrRestoreForCollege(
            actor, college, licence, name, normalized, rollNumber, keepProgress, false, ip);
    if (Boolean.TRUE.equals(lifecycleResult.get("needsProgressChoice"))) {
      return lifecycleResult;
    }
    User student = (User) lifecycleResult.get("user");
    ensureSeatsAvailable(licence);
    assignSeat(licence, student, actor);
    access.grant(
        actor,
        student.getId(),
        licence.getCourse().getId(),
        "COLLEGE",
        null,
        null,
        licence.getId(),
        ip);
    boolean restored = Boolean.TRUE.equals(lifecycleResult.get("restored"));
    Map<String, Object> share =
        auth.issueTemporaryPassword(
            student,
            null,
            actor.email(),
            ip,
            restored ? "COLLEGE_STUDENT_RESTORE" : "COLLEGE_STUDENT_CREATE");
    Map<String, Object> body = new LinkedHashMap<>(studentSummary(student));
    body.put("shareCredentials", share);
    body.put("restored", restored);
    return body;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> importPreview(
      AuthUser actor, Long licenceId, List<ImportRow> rows) {
    College college = requireCollege(actor);
    Licence licence = requireLicenceForCollege(licenceId, college.getId());
    long used = seats.countActiveSeats(licenceId);
    int left = (int) Math.max(0, licence.getSeatsTotal() - used);
    List<Map<String, Object>> previewRows = new ArrayList<>();
    java.util.HashSet<String> seenEmails = new java.util.HashSet<>();
    int seatConsumers = 0;
    int index = 0;
    for (ImportRow row : rows) {
      index++;
      Map<String, Object> preview = classifyImportRow(college, row, index);
      String normalized = Emails.normalize(row.email());
      if (preview.get("error") == null
          && !normalized.isBlank()
          && !seenEmails.add(normalized)) {
        preview.put("disposition", "Blocked");
        preview.put("error", "Duplicate email in file");
      }
      previewRows.add(preview);
      String disposition = String.valueOf(preview.get("disposition"));
      if ("New".equals(disposition) || "Will restore".equals(disposition)) {
        seatConsumers++;
      }
    }
    if (seatConsumers > left) {
      previewRows.add(
          Map.of(
              "row",
              0,
              "email",
              "",
              "disposition",
              "Blocked",
              "error",
              "Only " + left + " seats left"));
    }
    long blocked =
        previewRows.stream()
            .filter(
                r ->
                    "Blocked".equals(r.get("disposition"))
                        || "Already in college".equals(r.get("disposition"))
                        || r.get("error") != null)
            .count();
    long valid =
        previewRows.stream()
            .filter(
                r ->
                    "New".equals(r.get("disposition"))
                        || "Will restore".equals(r.get("disposition")))
            .count();
    return Map.of(
        "rows",
        previewRows,
        "errors",
        previewRows.stream().filter(r -> r.get("error") != null).toList(),
        "validCount",
        Math.min(valid, left),
        "errorCount",
        blocked);
  }

  @Transactional
  public Map<String, Object> importConfirm(
      AuthUser actor, Long licenceId, List<ImportRow> rows, String ip) {
    rateLimiter.checkCollegeBulkImport(actor.id());
    College college = requireCollege(actor);
    Licence licence = lockLicenceForCollege(licenceId, college.getId());
    long used = seats.countActiveSeats(licenceId);
    int left = (int) Math.max(0, licence.getSeatsTotal() - used);
    List<ImportRow> valid = new ArrayList<>();
    for (ImportRow row : rows) {
      Map<String, Object> preview = classifyImportRow(college, row, 0);
      String disposition = String.valueOf(preview.get("disposition"));
      if (preview.get("error") != null
          || "Blocked".equals(disposition)
          || "Already in college".equals(disposition)) {
        throw new ApiException(400, "Fix import errors before confirming", "VALIDATION");
      }
      if ("New".equals(disposition) || "Will restore".equals(disposition)) {
        valid.add(row);
      }
    }
    if (valid.size() > left) {
      throw new ApiException(400, "Only " + left + " seats left", "VALIDATION");
    }
    List<Map<String, Object>> credentials = new ArrayList<>();
    for (ImportRow row : valid) {
      Map<String, Object> lifecycleResult =
          lifecycle.addOrRestoreForCollege(
              actor,
              college,
              licence,
              row.name(),
              row.email(),
              row.rollNumber(),
              true,
              false,
              ip);
      if (Boolean.TRUE.equals(lifecycleResult.get("needsProgressChoice"))) {
        throw new ApiException(400, "Fix import errors before confirming", "VALIDATION");
      }
      User student = (User) lifecycleResult.get("user");
      assignSeat(licence, student, actor);
      access.grant(
          actor,
          student.getId(),
          licence.getCourse().getId(),
          "COLLEGE",
          null,
          null,
          licence.getId(),
          ip);
      Map<String, Object> share =
          auth.issueTemporaryPassword(
              student, null, actor.email(), ip, "COLLEGE_STUDENT_CREATE");
      Map<String, Object> cred = new LinkedHashMap<>();
      cred.put("name", student.getName());
      cred.put("email", share.getOrDefault("email", Emails.normalize(row.email())));
      cred.put("username", share.getOrDefault("username", Emails.normalize(row.email())));
      cred.put("temporaryPassword", share.get("temporaryPassword"));
      cred.put("loginUrl", share.get("loginUrl"));
      credentials.add(cred);
    }
    return Map.of("created", credentials.size(), "credentials", credentials);
  }

  @Transactional
  public void removeStudent(AuthUser actor, Long studentId, String ip) {
    College college = requireCollege(actor);
    User student = requireCollegeStudent(college, studentId);
    lifecycle.softDelete(actor, student, "COLLEGE_STUDENT_REMOVE", ip);
  }

  @Transactional
  public Map<String, Object> resetStudentPassword(
      AuthUser actor, Long studentId, String temporaryPassword, String ip) {
    rateLimiter.checkCollegePasswordReset(actor.id());
    College college = requireCollege(actor);
    User student = requireCollegeStudent(college, studentId);
    Map<String, Object> share =
        auth.resetPasswordByAdministrator(
            student, temporaryPassword, actor, ip, "COLLEGE_STUDENT_PASSWORD_RESET");
    events.publishSessionRevoked(studentId);
    Map<String, Object> body = new LinkedHashMap<>(studentSummary(student));
    body.put("shareCredentials", share);
    return body;
  }

  @Transactional(readOnly = true)
  public Map<String, Object> reportOverview(AuthUser actor) {
    College college = requireCollege(actor);
    Licence licence = primaryLicence(college);
    return overviewStats(college, licence);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> reportStudent(AuthUser actor, Long studentId) {
    College college = requireCollege(actor);
    User student = requireCollegeStudent(college, studentId);
    Licence licence = primaryLicence(college);
    Long courseId = licence.getCourse().getId();
    Map<String, Object> body = new LinkedHashMap<>(studentSummary(student));
    courseProgress
        .findByUserIdAndCourseId(studentId, courseId)
        .ifPresent(
            cp -> {
              body.put("progressPercent", cp.getPercent());
              body.put("completedAt", cp.getCompletedAt());
            });
    return body;
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> exportStudentsCsv(AuthUser actor) {
    return listStudents(actor, null, null);
  }

  public College requireCollege(AuthUser actor) {
    User admin =
        users
            .findById(actor.id())
            .orElseThrow(() -> new ApiException(404, "That resource does not exist", null));
    if (!actor.hasRole("COLLEGE_ADMIN")) {
      throw new ApiException(403, "You do not have access to this resource", null);
    }
    if (admin.getCollege() == null) {
      throw new ApiException(404, "That resource does not exist", null);
    }
    return admin.getCollege();
  }

  private Licence primaryLicence(College college) {
    List<Licence> list = licences.findByCollege_IdOrderByCreatedAtDesc(college.getId());
    if (list.isEmpty()) {
      throw new ApiException(404, "No licence found for this college", null);
    }
    return list.get(0);
  }

  private Licence requireLicenceForCollege(Long licenceId, Long collegeId) {
    Licence licence =
        licences
            .findById(licenceId)
            .orElseThrow(() -> new ApiException(404, "That licence does not exist", null));
    if (!licence.getCollege().getId().equals(collegeId)) {
      throw new ApiException(404, "That licence does not exist", null);
    }
    return licence;
  }

  private Licence lockLicenceForCollege(Long licenceId, Long collegeId) {
    Number locked =
        (Number)
            entityManager
                .createNativeQuery("select seats_total from licences where id = ?1 for update")
                .setParameter(1, licenceId)
                .getSingleResult();
    if (locked == null) {
      throw new ApiException(404, "That licence does not exist", null);
    }
    Licence licence =
        licences
            .findById(licenceId)
            .orElseThrow(() -> new ApiException(404, "That licence does not exist", null));
    if (!licence.getCollege().getId().equals(collegeId)) {
      throw new ApiException(404, "That licence does not exist", null);
    }
    entityManager.refresh(licence);
    return licence;
  }

  private void ensureSeatsAvailable(Licence licence) {
    long used = seats.countActiveSeats(licence.getId());
    if (used >= licence.getSeatsTotal()) {
      throw new ApiException(400, "No seats left on this licence", "VALIDATION");
    }
  }

  private void assignSeat(Licence licence, User student, AuthUser actor) {
    LocalDateTime now = Time.now();
    int inserted =
        entityManager
            .createNativeQuery(
                """
                insert into licence_seats (licence_id, user_id, assigned_at, assigned_by)
                select ?1, ?2, ?3, ?4
                from licences l
                where l.id = ?1
                  and (
                    select count(*) from licence_seats s
                    where s.licence_id = l.id and s.released_at is null
                  ) < l.seats_total
                """)
            .setParameter(1, licence.getId())
            .setParameter(2, student.getId())
            .setParameter(3, now)
            .setParameter(4, actor.id())
            .executeUpdate();
    if (inserted != 1) {
      throw new ApiException(400, "No seats left on this licence", "VALIDATION");
    }
    entityManager.clear();
  }

  private void releaseSeat(User student, Licence licence) {
    seats.findActiveByLicenceAndUser(licence.getId(), student.getId())
        .ifPresent(
            seat -> {
              seat.setReleasedAt(Time.now());
              seats.save(seat);
            });
  }

  private Licence findActiveLicenceForStudent(College college, Long studentId) {
    for (Licence licence : licences.findByCollege_IdOrderByCreatedAtDesc(college.getId())) {
      if (seats.findActiveByLicenceAndUser(licence.getId(), studentId).isPresent()) {
        return licence;
      }
    }
    throw new ApiException(404, "That student does not exist", null);
  }

  private User requireCollegeStudent(College college, Long studentId) {
    User student =
        users
            .findById(studentId)
            .orElseThrow(() -> new ApiException(404, "That student does not exist", null));
    if (student.getCollege() == null
        || !student.getCollege().getId().equals(college.getId())
        || student.getRoles().stream().noneMatch(r -> "STUDENT".equals(r.getName()))) {
      throw new ApiException(404, "That student does not exist", null);
    }
    return student;
  }

  private void validateStudentEmail(College college, String email) {
    if (!email.contains("@")) {
      throw new ApiException(400, "Enter a valid email address", "VALIDATION");
    }
    if (!CollegeEmailDomains.isAllowed(email, college.getAllowedEmailDomains())) {
      throw new ApiException(400, "Email domain is not allowed for this college", "VALIDATION");
    }
  }

  private Map<String, Object> classifyImportRow(College college, ImportRow row, int index) {
    Map<String, Object> preview = new LinkedHashMap<>();
    preview.put("row", index);
    preview.put("name", row.name() == null ? "" : row.name());
    preview.put("email", row.email() == null ? "" : row.email());
    preview.put("rollNumber", row.rollNumber());
    if (row.email() == null || row.email().isBlank()) {
      preview.put("disposition", "Blocked");
      preview.put("error", "Email is required");
      return preview;
    }
    String normalized = Emails.normalize(row.email());
    if (!normalized.contains("@")) {
      preview.put("disposition", "Blocked");
      preview.put("error", "Invalid email");
      return preview;
    }
    if (!CollegeEmailDomains.isAllowed(normalized, college.getAllowedEmailDomains())) {
      preview.put("disposition", "Blocked");
      preview.put("error", "Email domain not allowed");
      return preview;
    }
    if (row.name() == null || row.name().isBlank()) {
      preview.put("disposition", "Blocked");
      preview.put("error", "Name is required");
      return preview;
    }
    AccountLifecycleService.EmailDisposition disposition =
        lifecycle.classifyForCollege(normalized, college);
    return switch (disposition) {
      case NEW -> {
        preview.put("disposition", "New");
        yield preview;
      }
      case WILL_RESTORE -> {
        preview.put("disposition", "Will restore");
        yield preview;
      }
      case ALREADY_IN_COLLEGE -> {
        preview.put("disposition", "Already in college");
        preview.put("error", "Already in your college");
        yield preview;
      }
      case BLOCKED -> {
        preview.put("disposition", "Blocked");
        preview.put("error", "Contact QbitForce support");
        yield preview;
      }
    };
  }

  private Map<String, Object> studentSummary(User user) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", user.getId());
    row.put("email", user.getEmail());
    row.put("name", user.getName());
    row.put("rollNumber", user.getRollNumber());
    row.put("disabled", user.getDisabledAt() != null);
    return row;
  }

  private Map<String, Object> overviewStats(College college, Licence licence) {
    Long courseId = licence.getCourse().getId();
    List<Long> userIds = seats.findActiveUserIdsByLicence(licence.getId());
    Map<String, Object> stats = new LinkedHashMap<>();
    stats.put("activeStudents", userIds.size());
    if (userIds.isEmpty()) {
      stats.put("averageProgress", null);
      stats.put("quizPassRate", null);
      stats.put("completions", 0L);
      return stats;
    }
    double progressSum = 0;
    int progressCount = 0;
    long completions = 0;
    for (Long userId : userIds) {
      var cp = courseProgress.findByUserIdAndCourseId(userId, courseId);
      if (cp.isPresent()) {
        CourseProgress row = cp.get();
        if (row.getPercent() != null) {
          progressSum += row.getPercent().doubleValue();
          progressCount++;
        }
        if (row.getCompletedAt() != null) {
          completions++;
        }
      }
    }
    stats.put(
        "averageProgress",
        progressCount == 0
            ? null
            : BigDecimal.valueOf(progressSum / progressCount).setScale(1, RoundingMode.HALF_UP));
    long attempts = 0;
    long passed = 0;
    List<Object[]> quizRows = quizAttempts.statsForUsersAndCourse(userIds, courseId);
    if (!quizRows.isEmpty() && quizRows.get(0) != null) {
      Object[] quizStats = quizRows.get(0);
      attempts = quizStats[0] == null ? 0 : ((Number) quizStats[0]).longValue();
      passed = quizStats[1] == null ? 0 : ((Number) quizStats[1]).longValue();
    }
    stats.put(
        "quizPassRate",
        attempts == 0
            ? null
            : BigDecimal.valueOf(100.0 * passed / attempts).setScale(1, RoundingMode.HALF_UP));
    stats.put("completions", completions);
    return stats;
  }

  public record ImportRow(String name, String email, String rollNumber) {}
}