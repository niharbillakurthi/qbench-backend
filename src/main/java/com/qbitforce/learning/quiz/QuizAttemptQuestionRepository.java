package com.qbitforce.learning.quiz;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface QuizAttemptQuestionRepository
    extends JpaRepository<QuizAttemptQuestion, QuizAttemptQuestionId> {

  List<QuizAttemptQuestion> findByAttemptIdOrderByPositionAsc(Long attemptId);

  @Query(
      """
          select aq.questionId,
                 count(aq),
                 sum(case when aq.correct = true then 1 else 0 end)
          from QuizAttemptQuestion aq
          where aq.questionId in :questionIds
            and aq.correct is not null
          group by aq.questionId
          """)
  List<Object[]> statsForQuestions(@Param("questionIds") List<Long> questionIds);

  @Query(
      """
          select aq.questionId,
                 count(aq),
                 sum(case when aq.correct = true then 1 else 0 end)
          from QuizAttemptQuestion aq
          join QuizAttempt a on a.id = aq.attemptId
          where a.quizId = :quizId and aq.correct is not null
          group by aq.questionId
          """)
  List<Object[]> statsForQuiz(@Param("quizId") Long quizId);
}