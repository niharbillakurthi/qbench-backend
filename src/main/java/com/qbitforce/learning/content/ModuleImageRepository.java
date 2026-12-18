package com.qbitforce.learning.content;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ModuleImageRepository extends JpaRepository<ModuleImage, Long> {

  List<ModuleImage> findByModuleIdOrderBySortOrderAscIdAsc(Long moduleId);

  List<ModuleImage> findByAssetId(Long assetId);

  void deleteByModuleId(Long moduleId);
}
