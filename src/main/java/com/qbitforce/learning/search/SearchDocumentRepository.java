package com.qbitforce.learning.search;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SearchDocumentRepository extends JpaRepository<SearchDocument, Long> {
  Optional<SearchDocument> findByDocTypeAndRefId(String docType, Long refId);

  @Modifying
  @Query("delete from SearchDocument d where d.docType = :docType and d.refId = :refId")
  void deleteByDocTypeAndRefId(@Param("docType") String docType, @Param("refId") Long refId);

  @Query(
      value =
          """
          SELECT id, doc_type, ref_id, title, plain_text, href, updated_at
          FROM search_documents
          WHERE MATCH(title, plain_text) AGAINST (:q IN NATURAL LANGUAGE MODE)
          LIMIT 20
          """,
      nativeQuery = true)
  List<SearchDocument> fullText(@Param("q") String q);
}
