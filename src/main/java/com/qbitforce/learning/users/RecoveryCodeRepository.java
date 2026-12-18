package com.qbitforce.learning.users;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RecoveryCodeRepository extends JpaRepository<RecoveryCode, Long> {
  List<RecoveryCode> findByUserIdAndUsedAtIsNull(Long userId);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from RecoveryCode c where c.user.id = :userId")
  void deleteForUser(@Param("userId") Long userId);
}
