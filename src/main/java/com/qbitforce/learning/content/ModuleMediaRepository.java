package com.qbitforce.learning.content;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ModuleMediaRepository extends JpaRepository<ModuleMedia, Long> {

  Optional<ModuleMedia> findByModuleId(Long moduleId);

  void deleteByModuleId(Long moduleId);
}
