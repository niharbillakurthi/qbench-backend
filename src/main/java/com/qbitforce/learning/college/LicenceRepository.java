package com.qbitforce.learning.college;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface LicenceRepository extends JpaRepository<Licence, Long> {

  List<Licence> findByCollege_IdOrderByCreatedAtDesc(Long collegeId);

  List<Licence> findByEnquiry_Id(Long enquiryId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select l from Licence l where l.id = :id")
  Optional<Licence> findByIdForUpdate(@Param("id") Long id);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("update Licence l set l.enquiry = null where l.enquiry.id = :enquiryId")
  int clearEnquiryId(@Param("enquiryId") Long enquiryId);
}