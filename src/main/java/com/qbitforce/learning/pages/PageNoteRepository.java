package com.qbitforce.learning.pages;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PageNoteRepository extends JpaRepository<PageNoteVersion, Long> {
  List<PageNoteVersion> findByPageIdOrderByVersionDesc(Long pageId);

  Optional<PageNoteVersion> findByPageIdAndVersion(Long pageId, int version);

  @Query("select coalesce(max(v.version), 0) from PageNoteVersion v where v.page.id = :pageId")
  int maxVersion(@Param("pageId") Long pageId);
}
