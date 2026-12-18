package com.qbitforce.learning.qa;

import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.qbitforce.learning.users.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "app.rate-limit.enabled=true")
class QaSuperAdminRecoveryRateLimitIT {

  @Autowired MockMvc mvc;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder passwordEncoder;

  @BeforeEach
  void reset() {
    resetSuperAdmin(users, passwordEncoder, true);
  }

  @Test
  void recoveryRateLimitedPerIp() throws Exception {
    for (int i = 0; i < 3; i++) {
      mvc.perform(
              post("/api/auth/superadmin-recovery")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"turnstileToken\":\"test-ok\"}")
                  .with(
                      request -> {
                        request.setRemoteAddr("203.0.113.50");
                        return request;
                      }))
          .andExpect(status().isOk());
    }
    mvc.perform(
            post("/api/auth/superadmin-recovery")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"turnstileToken\":\"test-ok\"}")
                .with(
                    request -> {
                      request.setRemoteAddr("203.0.113.50");
                      return request;
                    }))
        .andExpect(status().isTooManyRequests());
  }
}
