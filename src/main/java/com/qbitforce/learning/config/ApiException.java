package com.qbitforce.learning.config;

import java.util.Map;

public class ApiException extends RuntimeException {

  private final int status;
  private final String reason;
  private final Map<String, Object> details;

  public ApiException(int status, String message, String reason) {
    this(status, message, reason, null);
  }

  public ApiException(int status, String message, String reason, Map<String, Object> details) {
    super(message);
    this.status = status;
    this.reason = reason;
    this.details = details;
  }

  public int status() {
    return status;
  }

  public String reason() {
    return reason;
  }

  public Map<String, Object> details() {
    return details;
  }
}
