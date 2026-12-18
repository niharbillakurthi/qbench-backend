package com.qbitforce.learning.audit;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@RequestMapping("/api/admin/audit-log")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class AuditController {

  private final AuditService auditService;

  public AuditController(AuditService auditService) {
    this.auditService = auditService;
  }

  @GetMapping
  public Map<String, Object> list(@RequestParam(defaultValue = "0") int page) {
    Page<AuditLog> result = auditService.page(page);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("page", result.getNumber());
    body.put("size", result.getSize());
    body.put("total", result.getTotalElements());
    body.put("items", result.getContent().stream().map(AuditController::view).toList());
    return body;
  }

  private static Map<String, Object> view(AuditLog row) {
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("id", row.getId());
    item.put("actorId", row.getActorId());
    item.put("actorEmail", row.getActorEmail());
    item.put("action", row.getAction());
    item.put("entity", row.getEntityType());
    item.put("entityId", row.getEntityId());
    item.put("before", row.getBeforeJson());
    item.put("after", row.getAfterJson());
    item.put("ip", row.getIp());
    item.put("createdAt", row.getCreatedAt());
    return item;
  }
}
