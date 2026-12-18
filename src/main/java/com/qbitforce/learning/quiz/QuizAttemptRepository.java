package com.qbitforce.learning.quiz;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface QuizAttemptRepository extends JpaRepository<QuizAttempt, Long> {

  List<QuizAttempt> findByUserIdAndQuizIdOrderByStartedAtDesc(Long userId, Long quizId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from QuizAttempt a where a.userId = :userId")
  int deleteByUserId(@Param("userId") Long userId);

  Optional<QuizAttempt> findByUserIdAndQuizIdAndStatus(Long userId, Long quizId, String status);

  long countByUserIdAndQuizIdAndStatusIn(Long userId, Long quizId, List<String> statuses);

  List<QuizAttempt> findByQuizIdOrderByStartedAtDesc(Long quizId);

  List<QuizAttempt> findByUserIdOrderByStartedAtDesc(Long userId);

  @Query(
      """
          select a from QuizAttempt a
          where a.userId = :userId and a.quizId = :quizId
            and a.status in ('SUBMITTED', 'EXPIRED')
          order by coalesce(a.submittedAt, a.startedAt) desc
          """)
  List<QuizAttempt> findFinishedByUserAndQuiz(
      @Param("userId") Long userId, @Param("quizId") Long quizId);

  @Query(
      """
          select max(a.percent) from QuizAttempt a
          where a.userId = :userId and a.quizId = :quizId and a.status = 'SUBMITTED'
          """)
  java.math.BigDecimal bestPercent(@Param("userId") Long userId, @Param("quizId") Long quizId);

  @Query(
      """
          select a from QuizAttempt a
          where a.status = 'IN_PROGRESS' and a.expiresAt is not null and a.expiresAt < :now
          """)
  List<QuizAttempt> findExpiredInProgress(@Param("now") LocalDateTime now);

  @Query(
      """
          select count(a), sum(case when a.passed = true then 1 else 0 end), avg(a.percent)
          from QuizAttempt a
          where a.quizId = :quizId and a.status = 'SUBMITTED'
          """)
  List<Object[]> quizStats(@Param("quizId") Long quizId);

  /** Average submitted score per module quiz in a course: rows of (moduleId, average percent). */
  @Query(
      """
          select q.moduleId, avg(a.percent) from QuizAttempt a, Quiz q
          where a.quizId = q.id and q.courseId = :courseId and q.moduleId is not null
            and a.status = 'SUBMITTED'
          group by q.moduleId
          """)
  List<Object[]> moduleQuizAverages(@Param("courseId") Long courseId);

  boolean existsByUserIdAndQuizIdAndStatusAndPassedTrue(
      Long userId, Long quizId, String status);

  @Query(
      """
          select count(a), sum(case when a.passed = true then 1 else 0 end)
          from QuizAttempt a, Quiz q
          where a.quizId = q.id and q.courseId = :courseId
            and a.userId in :userIds and a.status = 'SUBMITTED'
          """)
  List<Object[]> statsForUsersAndCourse(
      @Param("userIds") List<Long> userIds, @Param("courseId") Long courseId);
}