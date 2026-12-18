package com.qbitforce.learning.qa;

import static com.qbitforce.learning.qa.QaSupport.account;
import static com.qbitforce.learning.qa.QaSupport.resetSuperAdmin;
import static com.qbitforce.learning.qa.QaSupport.tokenFor;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class QaRolesAccessIT {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired RoleRepository roles;
  @Autowired PasswordEncoder passwordEncoder;

  @BeforeEach
  void resetAccounts() {
    resetSuperAdmin(users, passwordEncoder, true);
  }

  @Test
  void studentCannotAccessAdmin() throws Exception {
    User student =
        account(users, roles, passwordEncoder, "role-student-" + UUID.randomUUID() + "@example.com", "STUDENT");
    String token = tokenFor(mvc, json, student.getEmail());
    mvc.perform(get("/api/admin/dashboard").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/admin/enquiries").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
  }

  @Test
  void anonymousCannotAccessAdmin() throws Exception {
    mvc.perform(get("/api/admin/dashboard")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/admin/settings")).andExpect(status().isUnauthorized());
  }

  @Test
  void profileMassAssignmentDoesNotElevateRoles() throws Exception {
    User student =
        account(users, roles, passwordEncoder, "mass-" + UUID.randomUUID() + "@example.com", "STUDENT");
    String token = tokenFor(mvc, json, student.getEmail());
    mvc.perform(
            patch("/api/student/profile")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Safe Name\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Safe Name"));
    mvc.perform(
            patch("/api/student/profile")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Safe Name\",\"roles\":[\"SUPER_ADMIN\"],\"totpEnabled\":true}"))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/student/profile").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles[0]").value("STUDENT"))
        .andExpect(jsonPath("$.totpEnabled").value(false));
  }

  @Test
  void adminSettingsForbiddenForAdminRole() throws Exception {
    User admin =
        account(users, roles, passwordEncoder, "role-admin-" + UUID.randomUUID() + "@example.com", "ADMIN");
    String token = tokenFor(mvc, json, admin.getEmail());
    mvc.perform(get("/api/admin/dashboard").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(get("/api/admin/settings").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
  }
}