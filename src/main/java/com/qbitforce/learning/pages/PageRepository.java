package com.qbitforce.learning.pages;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PageRepository extends JpaRepository<Page, Long> {
  Optional<Page> findBySlugAndDeletedAtIsNull(String slug);

  boolean existsBySlugAndIdNotAndDeletedAtIsNull(String slug, Long id);

  List<Page> findByDeletedAtIsNullOrderBySortOrderAscIdAsc();

  List<Page> findByStatusAndShowInHeaderTrueAndDeletedAtIsNullOrderBySortOrderAscIdAsc(String status);

  List<Page> findByStatusAndShowInFooterTrueAndDeletedAtIsNullOrderBySortOrderAscIdAsc(String status);

  @Query("select coalesce(max(p.sortOrder), 0) from Page p where p.deletedAt is null")
  int maxSortOrder();
}
