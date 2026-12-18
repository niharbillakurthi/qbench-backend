package com.qbitforce.learning.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.config.ApiExceptionHandler;
import com.qbitforce.learning.config.AppProperties;
import jakarta.servlet.DispatcherType;
import java.util.Arrays;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

  private final JwtAuthenticationFilter jwtAuthenticationFilter;
  private final SetupGateFilter setupGateFilter;
  private final PasswordChangeGateFilter passwordChangeGateFilter;
  private final AppProperties properties;
  private final ObjectMapper objectMapper;

  public SecurityConfig(
      JwtAuthenticationFilter jwtAuthenticationFilter,
      SetupGateFilter setupGateFilter,
      PasswordChangeGateFilter passwordChangeGateFilter,
      AppProperties properties,
      ObjectMapper objectMapper) {
    this.jwtAuthenticationFilter = jwtAuthenticationFilter;
    this.setupGateFilter = setupGateFilter;
    this.passwordChangeGateFilter = passwordChangeGateFilter;
    this.properties = properties;
    this.objectMapper = objectMapper;
  }

  @Bean
  public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    http.csrf(AbstractHttpConfigurer::disable)
        .cors(cors -> cors.configurationSource(corsConfigurationSource()))
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            auth ->
                auth.dispatcherTypeMatchers(DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers(HttpMethod.OPTIONS, "/**")
                    .permitAll()
                    .requestMatchers(
                        HttpMethod.POST,
                        "/api/auth/login",
                        "/api/auth/login/2fa",
                        "/api/auth/refresh",
                        "/api/auth/logout",
                        "/api/auth/forgot-password",
                        "/api/auth/reset-password",
                        "/api/auth/set-password",
                        "/api/auth/invite/request-new",
                        "/api/auth/superadmin-recovery",
                        "/api/auth/superadmin-recovery/complete")
                    .permitAll()
                    .requestMatchers(
                        HttpMethod.GET,
                        "/api/auth/invite/status",
                        "/api/auth/superadmin-recovery/available",
                        "/api/auth/superadmin-recovery/status")
                    .permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/public/enquiries")
                    .permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/public/**", "/api/media/**")
                    .permitAll()
                    .requestMatchers(
                        "/api/auth/me",
                        "/api/auth/change-password",
                        "/api/auth/2fa/setup",
                        "/api/auth/2fa/enable")
                    .authenticated()
                    .requestMatchers("/api/admin/**")
                    .hasAnyRole("SUPER_ADMIN", "ADMIN")
                    .requestMatchers("/api/college/**")
                    .hasRole("COLLEGE_ADMIN")
                    .requestMatchers("/api/student/**")
                    .authenticated()
                    .anyRequest()
                    .denyAll())
        .exceptionHandling(
            errors ->
                errors
                    .authenticationEntryPoint(
                        (request, response, exception) ->
                            write(response, 401, "Authentication is required"))
                    .accessDeniedHandler(
                        (request, response, exception) ->
                            write(response, 403, "You do not have access to this resource")))
        .headers(
            headers -> {
              headers.contentTypeOptions(content -> {});
              headers.frameOptions(frame -> frame.deny());
              headers.referrerPolicy(
                  referrer ->
                      referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER));
              headers.contentSecurityPolicy(csp -> csp.policyDirectives("frame-ancestors 'none'"));
              headers.permissionsPolicyHeader(
                  policy -> policy.policy("camera=(), microphone=(), geolocation=()"));
              if (properties.cookieSecure()) {
                headers.httpStrictTransportSecurity(
                    hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31_536_000));
              } else {
                headers.httpStrictTransportSecurity(hsts -> hsts.disable());
              }
            })
        .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
        .addFilterAfter(setupGateFilter, JwtAuthenticationFilter.class)
        .addFilterAfter(passwordChangeGateFilter, SetupGateFilter.class);
    return http.build();
  }

  @Bean
  public CorsConfigurationSource corsConfigurationSource() {
    CorsConfiguration configuration = new CorsConfiguration();
    configuration.setAllowedOrigins(
        Arrays.stream(properties.corsAllowedOrigins().split(","))
            .map(String::trim)
            .filter(origin -> !origin.isBlank())
            .toList());
    configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    configuration.setAllowedHeaders(
        List.of("Authorization", "Content-Type", "X-CSRF-Token", "X-Request-Id"));
    configuration.setExposedHeaders(List.of("X-Request-Id"));
    configuration.setAllowCredentials(true);
    configuration.setMaxAge(3600L);
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/**", configuration);
    return source;
  }

  private void write(jakarta.servlet.http.HttpServletResponse response, int status, String message)
      throws java.io.IOException {
    if (response.isCommitted()) {
      return;
    }
    response.setStatus(status);
    response.setContentType("application/json");
    objectMapper.writeValue(
        response.getWriter(), ApiExceptionHandler.body(status, message, null).getBody());
  }
}
