package com.qbitforce.learning.config;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

  @ExceptionHandler(ApiException.class)
  public ResponseEntity<Map<String, Object>> api(ApiException exception) {
    ResponseEntity<Map<String, Object>> response =
        body(exception.status(), exception.getMessage(), exception.reason());
    if (exception.details() != null && !exception.details().isEmpty()) {
      response.getBody().putAll(exception.details());
    }
    return response;
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<Map<String, Object>> invalid(MethodArgumentNotValidException exception) {
    String message =
        exception.getBindingResult().getFieldErrors().stream()
            .map(error -> error.getField() + ": " + error.getDefaultMessage())
            .collect(Collectors.joining(" "));
    if (message.isBlank()) {
      message = "The request is invalid";
    }
    return body(400, message, "VALIDATION");
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<Map<String, Object>> unreadable(HttpMessageNotReadableException exception) {
    return body(400, "The request body is invalid", "VALIDATION");
  }

  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<Map<String, Object>> denied(AccessDeniedException exception) {
    return body(403, "You do not have access to this resource", null);
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<Map<String, Object>> unexpected(Exception exception) {
    log.error("Unhandled error {}", MDC.get(RequestIdFilter.MDC_KEY), exception);
    return body(500, "Something went wrong", null);
  }

  public static ResponseEntity<Map<String, Object>> body(
      int status, String message, String reason) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("message", message);
    if (reason != null) {
      payload.put("reason", reason);
    }
    payload.put("requestId", MDC.get(RequestIdFilter.MDC_KEY));
    return ResponseEntity.status(HttpStatus.valueOf(status)).body(payload);
  }
}
