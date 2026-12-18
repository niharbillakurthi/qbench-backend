package com.qbitforce.learning.access;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface CourseAccessRepository extends JpaRepository<CourseAccess, Long> {

  @Query(
      """
      select count(a) > 0 from CourseAccess a
      where a.user.id = :userId and a.course.id = :courseId
        and a.revokedAt is null
        and a.startsAt <= :now
        and (a.expiresAt is null or a.expiresAt > :now)
      """)
  boolean hasActiveAccess(
      @Param("userId") Long userId, @Param("courseId") Long courseId, @Param("now") LocalDateTime now);

  @Query(
      """
      select count(distinct a.user.id) from CourseAccess a
      where a.course.id = :courseId
        and a.revokedAt is null
        and a.startsAt <= :now
        and (a.expiresAt is null or a.expiresAt > :now)
      """)
  long countActiveForCourse(@Param("courseId") Long courseId, @Param("now") LocalDateTime now);

  List<CourseAccess> findByUser_IdOrderByCreatedAtDesc(Long userId);

  @Query(
      """
      select a from CourseAccess a
      join fetch a.course c
      where a.user.id = :userId
        and a.revokedAt is null
        and a.startsAt <= :now
        and (a.expiresAt is null or a.expiresAt > :now)
      order by c.sortOrder asc, c.id asc
      """)
  List<CourseAccess> findActiveForUser(@Param("userId") Long userId, @Param("now") LocalDateTime now);

  List<CourseAccess> findByUser_IdAndCourse_IdOrderByCreatedAtDesc(Long userId, Long courseId);

  @Query(
      """
      select a from CourseAccess a
      left join fetch a.licence
      where a.user.id = :userId and a.course.id = :courseId
        and a.revokedAt is null
        and a.startsAt <= :now
        and (a.expiresAt is null or a.expiresAt > :now)
      order by a.createdAt desc
      """)
  List<CourseAccess> findActiveGrants(
      @Param("userId") Long userId, @Param("courseId") Long courseId, @Param("now") LocalDateTime now);

  @Query(
      """
      select a from CourseAccess a
      where a.licence.id = :licenceId and a.revokedAt is null
      """)
  List<CourseAccess> findActiveByLicenceId(@Param("licenceId") Long licenceId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      update CourseAccess a set a.expiresAt = :expiresAt
      where a.licence.id = :licenceId and a.revokedAt is null and a.source = 'COLLEGE'
      """)
  int updateCollegeExpiresAtForLicence(
      @Param("licenceId") Long licenceId, @Param("expiresAt") LocalDateTime expiresAt);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("update CourseAccess a set a.grantedBy = null where a.grantedBy.id = :userId")
  int clearGrantedBy(@Param("userId") Long userId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from CourseAccess a where a.user.id = :userId")
  int deleteByUserId(@Param("userId") Long userId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      update CourseAccess a set a.revokedAt = :now
      where a.licence.id = :licenceId and a.revokedAt is null
      """)
  int revokeActiveForLicence(
      @Param("licenceId") Long licenceId, @Param("now") LocalDateTime now);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("update CourseAccess a set a.licence = null where a.licence.id = :licenceId")
  int clearLicenceId(@Param("licenceId") Long licenceId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      update CourseAccess a set a.revokedAt = :now
      where a.user.id = :userId and a.revokedAt is null
      """)
  int revokeAllActiveForUser(@Param("userId") Long userId, @Param("now") LocalDateTime now);

  @Query(
      """
      select count(a) > 0 from CourseAccess a
      where a.user.id = :userId and a.revokedAt is null
        and a.startsAt <= :now
        and (a.expiresAt is null or a.expiresAt > :now)
      """)
  boolean hasAnyActiveAccess(@Param("userId") Long userId, @Param("now") LocalDateTime now);
}