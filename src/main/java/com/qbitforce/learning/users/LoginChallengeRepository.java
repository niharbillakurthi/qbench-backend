package com.qbitforce.learning.users;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface LoginChallengeRepository extends JpaRepository<LoginChallenge, String> {
  @Query("select c from LoginChallenge c join fetch c.user where c.id = :id")
  Optional<LoginChallenge> findFetched(@Param("id") String id);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from LoginChallenge c where c.user.id = :userId")
  int deleteByUserId(@Param("userId") Long userId);
}
