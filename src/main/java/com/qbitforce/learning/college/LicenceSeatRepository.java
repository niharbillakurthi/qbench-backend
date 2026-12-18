package com.qbitforce.learning.college;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface LicenceSeatRepository extends JpaRepository<LicenceSeat, Long> {

  @Query(
      "select count(s) from LicenceSeat s where s.licence.id = :licenceId and s.releasedAt is null")
  long countActiveSeats(@Param("licenceId") Long licenceId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from LicenceSeat s where s.licence.id = :licenceId")
  int deleteByLicenceId(@Param("licenceId") Long licenceId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("update LicenceSeat s set s.assignedBy = null where s.assignedBy.id = :userId")
  int clearAssignedBy(@Param("userId") Long userId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from LicenceSeat s where s.user.id = :userId")
  int deleteByUserId(@Param("userId") Long userId);

  @Query(
      "select count(s) > 0 from LicenceSeat s where s.user.id = :userId and s.releasedAt is null")
  boolean hasActiveSeat(@Param("userId") Long userId);

  @Query(
      """
      select s from LicenceSeat s
      where s.user.id = :userId and s.releasedAt is null
      """)
  List<LicenceSeat> findActiveByUserId(@Param("userId") Long userId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      update LicenceSeat s set s.releasedAt = :now
      where s.user.id = :userId and s.releasedAt is null
      """)
  int releaseAllForUser(@Param("userId") Long userId, @Param("now") java.time.LocalDateTime now);

  @Query(
      """
      select s from LicenceSeat s
      where s.licence.id = :licenceId and s.user.id = :userId and s.releasedAt is null
      """)
  Optional<LicenceSeat> findActiveByLicenceAndUser(
      @Param("licenceId") Long licenceId, @Param("userId") Long userId);

  @Query(
      "select s.user.id from LicenceSeat s where s.licence.id = :licenceId and s.releasedAt is null")
  List<Long> findActiveUserIdsByLicence(@Param("licenceId") Long licenceId);

}