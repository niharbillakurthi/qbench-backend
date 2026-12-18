package com.qbitforce.learning.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class LoggingMailService implements MailService {

  private static final Logger log = LoggerFactory.getLogger(LoggingMailService.class);

  @Override
  public void send(String to, String subject, String body) {
    if ("SUPERADMIN_RECOVERY".equals(subject)) {
      log.info("[MAIL] SUPERADMIN_RECOVERY to={} link={}", to, body.trim());
      return;
    }
    log.info("MAIL to={} subject={}\n{}", to, subject, body);
  }
}