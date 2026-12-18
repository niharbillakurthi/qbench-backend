package com.qbitforce.learning.security;

import jakarta.servlet.http.HttpServletRequest;

public final class ClientIp {

  private ClientIp() {}

  public static String from(HttpServletRequest request) {
    String address = request.getRemoteAddr();
    return address == null ? "unknown" : address;
  }
}
