package com.qbitforce.learning.settings;

import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/settings")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class SettingsController {

  private final SettingsService settings;

  public SettingsController(SettingsService settings) {
    this.settings = settings;
  }

  @GetMapping
  public Map<String, String> get() {
    return settings.adminSettings();
  }

  @PutMapping
  public Map<String, String> update(
      @AuthenticationPrincipal AuthUser actor,
      @Valid @RequestBody SettingsRequest request,
      HttpServletRequest http) {
    return settings.update(
        actor,
        request.siteName(),
        request.productName(),
        request.contactEmail(),
        request.footerText(),
        request.defaultAccessDays(),
        request.salesEmail(),
        request.enquiryAutoReply(),
        request.adminMayGrantAccess(),
        request.adminCanViewEnquiries(),
        request.adminCanViewStudentProgress(),
        request.consentVersion(),
        request.inviteLinksEnabled(),
        request.feedbackRedBelow(),
        request.feedbackAmberBelow(),
        request.homeHeadline(),
        request.homeSubtext(),
        request.homeFaq(),
        request.homeInstitutionsBlurb(),
        request.homeCertificateBlurb(),
        ClientIp.from(http));
  }

  public record SettingsRequest(
      @NotBlank @Size(max = 120) String siteName,
      @NotBlank @Size(max = 120) String productName,
      @NotBlank @Email @Size(max = 255) String contactEmail,
      @NotBlank @Size(max = 500) String footerText,
      @NotBlank @Size(max = 10) String defaultAccessDays,
      @NotBlank @Email @Size(max = 255) String salesEmail,
      @NotBlank @Size(max = 500) String enquiryAutoReply,
      boolean adminMayGrantAccess,
      boolean adminCanViewEnquiries,
      boolean adminCanViewStudentProgress,
      @NotBlank @Size(max = 40) String consentVersion,
      boolean inviteLinksEnabled,
      @Pattern(regexp = "\\d{1,3}") String feedbackRedBelow,
      @Pattern(regexp = "\\d{1,3}") String feedbackAmberBelow,
      @Size(max = 300) String homeHeadline,
      @Size(max = 800) String homeSubtext,
      @Size(max = 12000) String homeFaq,
      @Size(max = 800) String homeInstitutionsBlurb,
      @Size(max = 800) String homeCertificateBlurb) {}
}
