package com.qbitforce.learning.keywords;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface KeywordRepository extends JpaRepository<Keyword, Long> {
  Optional<Keyword> findBySlug(String slug);

  boolean existsBySlugAndIdNot(String slug, Long id);

  List<Keyword> findByStatusOrderByTermAsc(String status);

  @Query(
      """
      select k from Keyword k
      where (:q is null or lower(k.term) like lower(concat('%', :q, '%'))
         or lower(k.slug) like lower(concat('%', :q, '%')))
      order by k.term asc
      """)
  List<Keyword> search(@Param("q") String q);
}
