package com.qbitforce.learning.progress;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface CourseProgressRepository extends JpaRepository<CourseProgress, CourseProgressId> {

  Optional<CourseProgress> findByUserIdAndCourseId(Long userId, Long courseId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from CourseProgress cp where cp.userId = :userId")
  int deleteByUserId(@Param("userId") Long userId);

  List<CourseProgress> findByCourseId(Long courseId);

  @Query(
      "select avg(cp.percent) from CourseProgress cp where cp.courseId = :courseId and cp.lessonsTotal > 0")
  Double averagePercent(@Param("courseId") Long courseId);

  @Query(
      "select count(cp) from CourseProgress cp where cp.courseId = :courseId and cp.completedAt is not null")
  long completedCount(@Param("courseId") Long courseId);

  @Query("select count(cp) from CourseProgress cp where cp.courseId = :courseId")
  long trackedCount(@Param("courseId") Long courseId);

  @Query(
      "select avg(cp.activeSecondsTotal) from CourseProgress cp where cp.courseId = :courseId")
  Double averageActiveSeconds(@Param("courseId") Long courseId);
}