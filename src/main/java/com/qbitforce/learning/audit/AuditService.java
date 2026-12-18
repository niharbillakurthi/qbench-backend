package com.qbitforce.learning.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.config.Time;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditService {

  private final AuditLogRepository repository;
  private final ObjectMapper objectMapper;

  public AuditService(AuditLogRepository repository, ObjectMapper objectMapper) {
    this.repository = repository;
    this.objectMapper = objectMapper;
  }

  @Transactional
  public void record(
      Long actorId,
      String actorEmail,
      String action,
      String entity,
      String entityId,
      Object before,
      Object after,
      String ip) {
    AuditLog row = new AuditLog();
    row.setActorId(actorId);
    row.setActorEmail(actorEmail);
    row.setAction(action);
    row.setEntityType(entity);
    row.setEntityId(entityId);
    row.setBeforeJson(safe(before));
    row.setAfterJson(safe(after));
    row.setIp(ip);
    row.setCreatedAt(Time.now());
    repository.save(row);
  }

  @Transactional(readOnly = true)
  public Page<AuditLog> page(int page) {
    int index = Math.max(page, 0);
    return repository.findAllByOrderByCreatedAtDesc(PageRequest.of(index, 20));
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> safe(Object value) {
    if (value == null) {
      return null;
    }
    Map<String, Object> map = objectMapper.convertValue(value, Map.class);
    Map<String, Object> copy = new LinkedHashMap<>();
    map.forEach(
        (key, item) -> {
          String lower = key.toLowerCase(Locale.ROOT);
          if (lower.contains("password")
              || lower.contains("token")
              || lower.contains("secret")
              || lower.contains("cookie")) {
            return;
          }
          copy.put(key, item);
        });
    return copy;
  }
}
