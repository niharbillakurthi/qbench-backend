package com.qbitforce.learning.quiz;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface QuestionRepository extends JpaRepository<Question, Long> {

  Optional<Question> findByIdAndDeletedAtIsNull(Long id);

  List<Question> findByQuizIdAndDeletedAtIsNullOrderByIdAsc(Long quizId);

  @Query(
      """
          select q from Question q
          where q.quizId = :quizId
            and q.status = 'ACTIVE'
            and q.deletedAt is null
            and q.difficulty = :difficulty
          """)
  List<Question> findActiveByQuizAndDifficulty(
      @Param("quizId") Long quizId, @Param("difficulty") String difficulty);

  @Query(
      """
          select q from Question q
          where q.quizId in :quizIds
            and q.status = 'ACTIVE'
            and q.deletedAt is null
            and q.difficulty = :difficulty
          """)
  List<Question> findActiveByQuizIdsAndDifficulty(
      @Param("quizIds") Collection<Long> quizIds, @Param("difficulty") String difficulty);

  long countByQuizIdAndStatusAndDeletedAtIsNullAndDifficulty(
      Long quizId, String status, String difficulty);

  long countByQuizIdAndDeletedAtIsNull(Long quizId);

  long countByQuizIdAndStatusAndDeletedAtIsNull(Long quizId, String status);

  @Query(
      """
          select q from Question q
          where q.quizId = :quizId
            and q.deletedAt is null
            and (:status is null or q.status = :status)
            and (:difficulty is null or q.difficulty = :difficulty)
            and (:search is null or lower(q.text) like lower(concat('%', :search, '%')))
          order by q.id desc
          """)
  List<Question> findBank(
      @Param("quizId") Long quizId,
      @Param("difficulty") String difficulty,
      @Param("status") String status,
      @Param("search") String search);
}