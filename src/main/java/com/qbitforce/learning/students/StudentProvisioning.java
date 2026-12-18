package com.qbitforce.learning.students;

import com.qbitforce.learning.users.Emails;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StudentProvisioning {

  private final UserRepository users;
  private final AccountLifecycleService lifecycle;

  public StudentProvisioning(UserRepository users, AccountLifecycleService lifecycle) {
    this.users = users;
    this.lifecycle = lifecycle;
  }

  @Transactional
  public User findOrCreateStudent(String email, String fullName) {
    String normalized = Emails.normalize(email);
    return users
        .findByEmail(normalized)
        .map(
            existing -> {
              if (lifecycle.isRestorable(existing)) {
                return lifecycle.restoreStudent(existing, null, fullName, null, true);
              }
              return existing;
            })
        .orElseGet(() -> lifecycle.createStudent(normalized, fullName, null, null));
  }
}
