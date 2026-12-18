package com.qbitforce.learning.college;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface LicenceSeatChangeRepository extends JpaRepository<LicenceSeatChange, Long> {

  List<LicenceSeatChange> findByLicence_IdOrderByChangedAtDesc(Long licenceId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from LicenceSeatChange c where c.licence.id = :licenceId")
  int deleteByLicenceId(@Param("licenceId") Long licenceId);
}