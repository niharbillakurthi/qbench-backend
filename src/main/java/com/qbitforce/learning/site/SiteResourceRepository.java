package com.qbitforce.learning.site;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SiteResourceRepository extends JpaRepository<SiteResource, Long> {
  List<SiteResource> findByPublishedTrueOrderBySortOrderAscIdDesc();

  List<SiteResource> findAllByOrderBySortOrderAscIdDesc();

  boolean existsByMediaIdAndPublishedTrue(Long mediaId);

  boolean existsByThumbnailMediaIdAndPublishedTrue(Long mediaId);
}
