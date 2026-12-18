package com.qbitforce.learning.quiz;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface QuizRepository extends JpaRepository<Quiz, Long> {

  List<Quiz> findByCourseIdOrderByIdAsc(Long courseId);

  Optional<Quiz> findByCourseIdAndKind(Long courseId, String kind);

  Optional<Quiz> findByModuleId(Long moduleId);

  List<Quiz> findByCourseIdAndKindOrderByIdAsc(Long courseId, String kind);
}