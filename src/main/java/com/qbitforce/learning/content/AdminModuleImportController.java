package com.qbitforce.learning.content;

import com.qbitforce.learning.security.AuthUser;
import com.qbitforce.learning.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@org.springframework.context.annotation.Profile("!landing")
@RestController
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
public class AdminModuleImportController {

  private final ModuleImportService imports;

  public AdminModuleImportController(ModuleImportService imports) {
    this.imports = imports;
  }

  @GetMapping("/api/admin/courses/{courseId}/modules/import/template")
  public ResponseEntity<byte[]> template() {
  byte[] bytes = imports.buildTemplate();
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename=\"modules-import-template.xlsx\"")
        .contentType(
            MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
        .body(bytes);
  }

  @GetMapping("/api/admin/courses/{courseId}/modules/import/export")
  public ResponseEntity<byte[]> export(@PathVariable Long courseId) {
    byte[] bytes = imports.export(courseId);
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename=\"modules-export.xlsx\"")
        .contentType(
            MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
        .body(bytes);
  }

  @PostMapping(
      value = "/api/admin/courses/{courseId}/modules/import/dry-run",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public Map<String, Object> dryRun(
      @PathVariable Long courseId,
      @RequestParam("file") MultipartFile file,
      @RequestParam(defaultValue = "ADD_ONLY") String mode)
      throws Exception {
    String importMode = normalizeMode(mode);
    return imports.dryRun(courseId, file.getBytes(), importMode, file.getOriginalFilename());
  }

  @PostMapping(
      value = "/api/admin/courses/{courseId}/modules/import",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public Map<String, Object> importModules(
      @AuthenticationPrincipal AuthUser actor,
      @PathVariable Long courseId,
      @RequestParam("file") MultipartFile file,
      @RequestParam(defaultValue = "ADD_ONLY") String mode,
      @RequestParam(defaultValue = "false") boolean importValidOnly,
      HttpServletRequest http)
      throws Exception {
    String importMode = normalizeMode(mode);
    return imports.commitImport(
        actor,
        courseId,
        file.getBytes(),
        importMode,
        importValidOnly,
        file.getOriginalFilename(),
        ClientIp.from(http));
  }

  private static String normalizeMode(String mode) {
    if (mode != null && "UPSERT".equalsIgnoreCase(mode.trim())) {
      return "UPSERT";
    }
    return "ADD_ONLY";
  }
}