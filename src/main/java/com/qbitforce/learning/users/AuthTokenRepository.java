package com.qbitforce.learning.users;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface AuthTokenRepository extends JpaRepository<AuthToken, Long> {

  Optional<AuthToken> findByTokenHash(String tokenHash);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from AuthToken t where t.user.id = :userId")
  int deleteByUserId(@Param("userId") Long userId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      update AuthToken t set t.usedAt = :now
      where t.user.id = :userId and t.purpose = :purpose and t.usedAt is null
      """)
  int invalidateUnused(
      @Param("userId") Long userId,
      @Param("purpose") String purpose,
      @Param("now") java.time.LocalDateTime now);
}