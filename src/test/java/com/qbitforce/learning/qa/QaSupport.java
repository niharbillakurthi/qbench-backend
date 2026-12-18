package com.qbitforce.learning.qa;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

public final class QaSupport {

  public static final String PASSWORD = "Correct-Horse-Battery";
  public static final String CONSENT_VERSION = "2026-03-01";
  public static final String STRONG_PASSWORD = "Replacement-Password-99";

  private QaSupport() {}

  public static User superAdmin(UserRepository users) {
    return users.findAll().stream()
        .filter(
            user -> user.getRoles().stream().anyMatch(role -> role.getName().equals("SUPER_ADMIN")))
        .findFirst()
        .orElseThrow();
  }

  public static void resetSuperAdmin(
      UserRepository users, PasswordEncoder passwordEncoder, boolean readyForAdmin) {
    User user = superAdmin(users);
    user.setPasswordHash(passwordEncoder.encode(PASSWORD));
    user.setMustChangePassword(!readyForAdmin);
    user.setTwoFactorRequired(false);
    user.setTotpEnabled(false);
    user.setFailedLoginCount(0);
    user.setLockedUntil(null);
    users.save(user);
  }

  public static User account(
      UserRepository users,
      RoleRepository roles,
      PasswordEncoder passwordEncoder,
      String email,
      String roleName) {
    User user = new User();
    user.setEmail(email);
    user.setName(roleName);
    user.setPasswordHash(passwordEncoder.encode(PASSWORD));
    user.setMustChangePassword(false);
    user.setTwoFactorRequired(false);
    user.setTotpEnabled(false);
    user.getRoles().add(roles.findByName(roleName).orElseThrow());
    return users.save(user);
  }

  public static String tokenFor(MockMvc mvc, ObjectMapper json, String email) throws Exception {
    MvcResult result =
        mvc.perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
            .andExpect(status().isOk())
            .andReturn();
    return json.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
  }

  public static String cookie(MvcResult result, String name) {
    return result.getResponse().getHeaders("Set-Cookie").stream()
        .filter(value -> value.startsWith(name + "="))
        .map(value -> value.substring(name.length() + 1, value.indexOf(';')))
        .findFirst()
        .orElseThrow();
  }

  public static String cookieHeader(MvcResult result, String name) {
    return result.getResponse().getHeaders("Set-Cookie").stream()
        .filter(value -> value.startsWith(name + "="))
        .findFirst()
        .orElseThrow();
  }

  public static String jwtPayload(String accessToken) {
    String part = accessToken.split("\\.")[1];
    return new String(Base64.getUrlDecoder().decode(part), StandardCharsets.UTF_8);
  }

  public static String inviteTokenFromLink(String inviteLink) {
    int start = inviteLink.indexOf("token=");
    if (start < 0) {
      throw new IllegalStateException("invite link missing token");
    }
    String tail = inviteLink.substring(start + "token=".length());
    int amp = tail.indexOf('&');
    return amp < 0 ? tail : tail.substring(0, amp);
  }

  public static String enquiryBody(String email, long courseId) {
    return """
        {
          "type":"INDIVIDUAL",
          "fullName":"QA Enquirer",
          "email":"%s",
          "phone":"+91 90000 00000",
          "roleLabel":"student",
          "courseId":%d,
          "consentVersion":"%s",
          "turnstileToken":"test-ok"
        }"""
        .formatted(email, courseId, CONSENT_VERSION);
  }
}