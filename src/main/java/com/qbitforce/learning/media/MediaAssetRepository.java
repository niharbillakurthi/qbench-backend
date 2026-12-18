package com.qbitforce.learning.media;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MediaAssetRepository extends JpaRepository<MediaAsset, Long> {
  Optional<MediaAsset> findByPublicKey(String publicKey);

  boolean existsByPublicKey(String publicKey);

  List<MediaAsset> findByParentId(Long parentId);

  List<MediaAsset> findByStatusAndCreatedAtBefore(String status, LocalDateTime before);

  @Query(
      """
      select m from MediaAsset m
      where m.parentId is null
        and m.status = 'READY'
        and (:kind is null or m.kind = :kind)
        and (:q is null or lower(m.displayName) like lower(concat('%', :q, '%'))
             or lower(m.originalName) like lower(concat('%', :q, '%')))
      order by m.createdAt desc
      """)
  List<MediaAsset> searchLibrary(@Param("kind") String kind, @Param("q") String q);
}
