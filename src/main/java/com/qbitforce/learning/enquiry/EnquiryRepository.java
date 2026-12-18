package com.qbitforce.learning.enquiry;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface EnquiryRepository extends JpaRepository<Enquiry, Long> {

  @Query(
      """
      select e from Enquiry e
      left join fetch e.course
      left join fetch e.assignedTo
      where (
          (:status is null and e.deletedAt is null)
          or (:status = 'ARCHIVED' and e.deletedAt is not null)
          or (:status is not null and :status <> 'ARCHIVED' and e.status = :status and e.deletedAt is null)
        )
        and (:type is null or e.type = :type)
        and (:email is null or lower(e.email) like lower(concat('%', :email, '%')))
      order by e.createdAt desc
      """)
  List<Enquiry> search(
      @Param("status") String status,
      @Param("type") String type,
      @Param("email") String email);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("update Enquiry e set e.assignedTo = null where e.assignedTo.id = :userId")
  int clearAssignee(@Param("userId") Long userId);
}
