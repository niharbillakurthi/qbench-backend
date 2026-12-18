package com.qbitforce.learning.quiz;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface QuizSettingsRepository extends JpaRepository<QuizSettings, Long> {

  Optional<QuizSettings> findByScopeAndScopeIdIsNull(String scope);

  Optional<QuizSettings> findByScopeAndScopeId(String scope, Long scopeId);
}