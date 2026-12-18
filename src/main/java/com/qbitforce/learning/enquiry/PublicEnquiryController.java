package com.qbitforce.learning.enquiry;

import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.security.ClientIp;
import com.qbitforce.learning.security.RateLimiterService;
import com.qbitforce.learning.security.TurnstileVerifier;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/public")
public class PublicEnquiryController {

  private final EnquiryService enquiries;
  private final RateLimiterService rateLimiter;
  private final TurnstileVerifier turnstile;

  public PublicEnquiryController(
      EnquiryService enquiries,
      RateLimiterService rateLimiter,
      TurnstileVerifier turnstile) {
    this.enquiries = enquiries;
    this.rateLimiter = rateLimiter;
    this.turnstile = turnstile;
  }

  @PostMapping("/enquiries")
  public Map<String, Object> submit(
      @Valid @RequestBody EnquiryRequest request, HttpServletRequest http) {
    if (request.website() != null && !request.website().isBlank()) {
      throw new ApiException(400, "Unable to submit enquiry", null);
    }
    String ip = ClientIp.from(http);
    rateLimiter.checkEnquiry(ip);
    turnstile.verify(request.turnstileToken(), ip);
    return enquiries.submit(
        request.type(),
        request.fullName(),
        request.email(),
        request.phone(),
        request.organisation(),
        request.roleLabel(),
        request.designation(),
        request.designationOther(),
        request.studentsRequested(),
        request.city(),
        request.state(),
        request.courseId(),
        request.learners(),
        request.message(),
        request.consentVersion());
  }

  public record EnquiryRequest(
      @NotBlank @Size(max = 20) String type,
      @NotBlank @Size(max = 120) String fullName,
      @NotBlank @Email @Size(max = 255) String email,
      @Size(max = 40) String phone,
      @Size(max = 200) String organisation,
      @Size(max = 40) String roleLabel,
      @Size(max = 40) String designation,
      @Size(max = 80) String designationOther,
      @Min(1) @Max(10000) Integer studentsRequested,
      @Size(max = 120) String city,
      @Size(max = 120) String state,
      Long courseId,
      @Min(1) @Max(100000) Integer learners,
      @Size(max = 1000) String message,
      @NotBlank @Size(max = 40) String consentVersion,
      @Size(max = 512) String turnstileToken,
      @Size(max = 200) String website) {}
}