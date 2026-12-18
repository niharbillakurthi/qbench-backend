package com.qbitforce.learning.users;

import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {
  Optional<RefreshToken> findByTokenHash(String tokenHash);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update RefreshToken t set t.revokedAt = :now where t.familyId = :familyId and t.revokedAt is null")
  int revokeFamily(@Param("familyId") String familyId, @Param("now") LocalDateTime now);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update RefreshToken t set t.revokedAt = :now where t.user.id = :userId and t.revokedAt is null")
  int revokeForUser(@Param("userId") Long userId, @Param("now") LocalDateTime now);

  boolean existsByFamilyIdAndRevokedAtIsNull(String familyId);

  boolean existsByUser_IdAndRevokedAtIsNull(Long userId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          update refresh_tokens
          set replaced_by_id = null
          where replaced_by_id in (
            select id from (select id from refresh_tokens where user_id = :userId) owned
          )
          """,
      nativeQuery = true)
  int clearReplacedByForUser(@Param("userId") Long userId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from RefreshToken t where t.user.id = :userId")
  int deleteByUserId(@Param("userId") Long userId);
}
