package com.qbitforce.learning.college;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CollegeRepository extends JpaRepository<College, Long> {

  @Query("select c from College c where c.deletedAt is null order by c.name asc")
  List<College> findActive();

  @Query("select c from College c where c.deletedAt is not null order by c.deletedAt desc")
  List<College> findDeleted();
}