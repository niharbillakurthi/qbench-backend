package com.qbitforce.learning.feedback;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface LessonFeedbackRepository extends JpaRepository<LessonFeedback, Long> {

  Optional<LessonFeedback> findByUserIdAndModuleId(Long userId, Long moduleId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from LessonFeedback lf where lf.userId = :userId")
  int deleteByUserId(@Param("userId") Long userId);

  List<LessonFeedback> findByUserIdAndCourseIdOrderByUpdatedAtDesc(Long userId, Long courseId);

  List<LessonFeedback> findByCourseIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
      Long courseId, LocalDateTime from, LocalDateTime to);
}
