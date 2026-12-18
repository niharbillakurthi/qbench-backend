package com.qbitforce.learning.content;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CourseRepository extends JpaRepository<Course, Long> {
  Optional<Course> findBySlug(String slug);

  Optional<Course> findByIdAndDeletedAtIsNull(Long id);

  Optional<Course> findBySlugAndDeletedAtIsNull(String slug);

  List<Course> findByDeletedAtIsNullOrderBySortOrderAscIdAsc();

  List<Course> findByStatusAndDeletedAtIsNullOrderBySortOrderAscIdAsc(String status);

  List<Course> findByDeletedAtIsNotNullOrderByUpdatedAtDesc();

  boolean existsBySlugAndIdNot(String slug, Long id);

  boolean existsBySlug(String slug);

  boolean existsByCoverMediaIdAndStatusAndDeletedAtIsNull(Long coverMediaId, String status);

  boolean existsByHeroMediaIdAndStatusAndDeletedAtIsNull(Long heroMediaId, String status);

  boolean existsByHeroVideoMediaIdAndStatusAndDeletedAtIsNull(Long heroVideoMediaId, String status);

  boolean existsByOverviewMediaIdAndStatusAndDeletedAtIsNull(Long overviewMediaId, String status);

  boolean existsByIntroVideoMediaIdAndStatusAndDeletedAtIsNull(Long introVideoMediaId, String status);

  boolean existsByIntroVideoPosterMediaIdAndStatusAndDeletedAtIsNull(
      Long introVideoPosterMediaId, String status);
}
