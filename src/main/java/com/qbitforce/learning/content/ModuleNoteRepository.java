package com.qbitforce.learning.content;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ModuleNoteRepository extends JpaRepository<ModuleNoteVersion, Long> {

  List<ModuleNoteVersion> findByModuleIdOrderByVersionDesc(Long moduleId);

  Optional<ModuleNoteVersion> findByModuleIdAndVersion(Long moduleId, int version);

  @Query(
      "select coalesce(max(v.version), 0) from ModuleNoteVersion v where v.module.id = :moduleId")
  int maxVersion(@Param("moduleId") Long moduleId);

  void deleteByModuleId(Long moduleId);
}
