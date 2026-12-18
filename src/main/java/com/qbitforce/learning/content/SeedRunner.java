package com.qbitforce.learning.content;

import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("seed")
public class SeedRunner implements CommandLineRunner {

  private static final Logger log = LoggerFactory.getLogger(SeedRunner.class);

  private final ContentService content;
  private final CourseRepository courses;
  private final UserRepository users;

  public SeedRunner(ContentService content, CourseRepository courses, UserRepository users) {
    this.content = content;
    this.courses = courses;
    this.users = users;
  }

  @Override
  public void run(String... args) {
    User superAdmin =
        users.findAll().stream()
            .filter(
                user ->
                    user.getRoles().stream().anyMatch(role -> "SUPER_ADMIN".equals(role.getName())))
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("Seed profile needs a super admin"));
    AuthUser actor = AuthUser.from(superAdmin);
    MapResult result = importSafely(actor);
    log.info("{}", result.message());
  }

  private MapResult importSafely(AuthUser actor) {
    try {
      Long courseId =
          courses.findBySlug("q-bench").orElseThrow().getId();
      var body = content.importModules(actor, courseId, "127.0.0.1");
      return new MapResult(String.valueOf(body.get("message")));
    } catch (RuntimeException exception) {
      return new MapResult(exception.getMessage());
    }
  }

  private record MapResult(String message) {}
}
