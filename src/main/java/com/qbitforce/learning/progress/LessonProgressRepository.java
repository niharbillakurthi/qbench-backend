package com.qbitforce.learning.progress;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface LessonProgressRepository extends JpaRepository<LessonProgress, LessonProgressId> {

  Optional<LessonProgress> findByUserIdAndModuleId(Long userId, Long moduleId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from LessonProgress lp where lp.userId = :userId")
  int deleteByUserId(@Param("userId") Long userId);

  List<LessonProgress> findByUserIdAndModuleIdIn(Long userId, Collection<Long> moduleIds);

  List<LessonProgress> findByUserIdAndModuleIdInOrderByLastSeenAtDesc(
      Long userId, Collection<Long> moduleIds);

  @Query(
      "select count(lp) from LessonProgress lp where lp.userId = :userId and lp.moduleId in :ids and lp.completedAt is not null")
  long countCompleted(@Param("userId") Long userId, @Param("ids") Collection<Long> ids);

  List<LessonProgress> findByModuleId(Long moduleId);

  /** Rows of (moduleId, average reading seconds, average expected reading seconds). */
  @Query(
      "select lp.moduleId, avg(lp.readingActiveSeconds), avg(lp.expectedReadingSeconds) from LessonProgress lp where lp.moduleId in :ids group by lp.moduleId")
  List<Object[]> readingAverages(@Param("ids") Collection<Long> ids);

  @Query(
      "select coalesce(sum(lp.readingActiveSeconds), 0) from LessonProgress lp where lp.userId = :userId and lp.moduleId in :ids")
  long sumReadingSeconds(@Param("userId") Long userId, @Param("ids") Collection<Long> ids);
}