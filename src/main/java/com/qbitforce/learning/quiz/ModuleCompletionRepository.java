package com.qbitforce.learning.quiz;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface ModuleCompletionRepository extends JpaRepository<ModuleCompletion, ModuleCompletionId> {

  boolean existsByUserIdAndModuleId(Long userId, Long moduleId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from ModuleCompletion mc where mc.userId = :userId")
  int deleteByUserId(@Param("userId") Long userId);
}