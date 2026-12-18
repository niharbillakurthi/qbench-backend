package com.qbitforce.learning.feedback;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface ModuleRatingRepository extends JpaRepository<ModuleRating, Long> {

  Optional<ModuleRating> findByUserIdAndTopModuleId(Long userId, Long topModuleId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from ModuleRating mr where mr.userId = :userId")
  int deleteByUserId(@Param("userId") Long userId);

  List<ModuleRating> findByUserIdAndCourseIdOrderByUpdatedAtDesc(Long userId, Long courseId);

  List<ModuleRating> findByCourseIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
      Long courseId, LocalDateTime from, LocalDateTime to);
}
