package com.qbitforce.learning.content;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CourseNodeRepository extends JpaRepository<CourseNode, Long> {

  List<CourseNode> findByCourseIdOrderBySortOrderAscIdAsc(Long courseId);

  List<CourseNode> findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(Long courseId);

  Optional<CourseNode> findByIdAndDeletedAtIsNull(Long id);

  List<CourseNode> findByParentIdOrderBySortOrderAscIdAsc(Long parentId);

  @Query(
      """
            select count(n) > 0 from CourseNode n
            where n.course.id = :courseId
              and ((:parentId is null and n.parent is null) or n.parent.id = :parentId)
              and n.slug = :slug
              and n.id <> :excludeId
            """)
  boolean slugTaken(
      @Param("courseId") Long courseId,
      @Param("parentId") Long parentId,
      @Param("slug") String slug,
      @Param("excludeId") Long excludeId);

  long countByCourseIdAndParentIsNullAndDeletedAtIsNull(Long courseId);

  long countByCourseIdAndDeletedAtIsNull(Long courseId);

  long countByCourseIdAndStatusAndDeletedAtIsNull(Long courseId, String status);

  List<CourseNode> findByCoverImageUrl(String coverImageUrl);
}
