package com.qbitforce.learning.college;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface SeatRequestRepository extends JpaRepository<SeatRequest, Long> {

  List<SeatRequest> findByLicence_IdOrderByCreatedAtDesc(Long licenceId);

  List<SeatRequest> findByCollege_IdOrderByCreatedAtDesc(Long collegeId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from SeatRequest r where r.college.id = :collegeId")
  int deleteByCollegeId(@Param("collegeId") Long collegeId);
}