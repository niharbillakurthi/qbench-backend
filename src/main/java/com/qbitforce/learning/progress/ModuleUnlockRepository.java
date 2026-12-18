package com.qbitforce.learning.progress;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface ModuleUnlockRepository extends JpaRepository<ModuleUnlock, Long> {

  Optional<ModuleUnlock> findByUserIdAndModuleId(Long userId, Long moduleId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from ModuleUnlock mu where mu.userId = :userId")
  int deleteByUserId(@Param("userId") Long userId);

  boolean existsByUserIdAndModuleId(Long userId, Long moduleId);

  List<ModuleUnlock> findByUserIdAndModuleIdIn(Long userId, Collection<Long> moduleIds);
}