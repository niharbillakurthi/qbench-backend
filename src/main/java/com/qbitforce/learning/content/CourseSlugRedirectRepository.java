package com.qbitforce.learning.content;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CourseSlugRedirectRepository extends JpaRepository<CourseSlugRedirect, String> {
  Optional<CourseSlugRedirect> findByOldSlug(String oldSlug);
}
