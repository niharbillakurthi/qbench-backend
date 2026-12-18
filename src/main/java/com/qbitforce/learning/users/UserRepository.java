package com.qbitforce.learning.users;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface UserRepository extends JpaRepository<User, Long> {
  Optional<User> findByEmail(String email);

  boolean existsByRoles_Name(String name);

  @Query(
      """
      select u from User u
      join u.roles r
      where r.name = 'SUPER_ADMIN'
        and u.deletedAt is null
        and u.disabledAt is null
      order by u.id asc
      """)
  List<User> findActiveSuperAdmins();

  @Query(
      """
      select u from User u
      join u.roles r
      where u.college.id = :collegeId and r.name = 'STUDENT' and u.deletedAt is null
      """)
  List<User> findStudentsByCollegeId(@Param("collegeId") Long collegeId);

  @Query(
      """
      select u from User u
      join u.roles r
      where u.college.id = :collegeId and r.name = 'COLLEGE_ADMIN' and u.deletedAt is null
      """)
  List<User> findCollegeAdminsByCollegeId(@Param("collegeId") Long collegeId);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("update User u set u.college = null where u.college.id = :collegeId")
  int clearCollegeId(@Param("collegeId") Long collegeId);
}
