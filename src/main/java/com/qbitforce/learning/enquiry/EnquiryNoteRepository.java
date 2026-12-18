package com.qbitforce.learning.enquiry;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EnquiryNoteRepository extends JpaRepository<EnquiryNote, Long> {

  List<EnquiryNote> findByEnquiry_IdOrderByCreatedAtAsc(Long enquiryId);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from EnquiryNote n where n.enquiry.id = :enquiryId")
  int deleteByEnquiryId(@Param("enquiryId") Long enquiryId);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from EnquiryNote n where n.author.id = :userId")
  int deleteByAuthorId(@Param("userId") Long userId);
}