package com.qbitforce.learning.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.security.AuthUser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataValidation;
import org.apache.poi.ss.usermodel.DataValidationConstraint;
import org.apache.poi.ss.usermodel.DataValidationHelper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ModuleImportService {

  private static final int MAX_ROWS = 500;
  private static final int MAX_BYTES = 5 * 1024 * 1024;
  private static final byte[] XLSX_MAGIC = {0x50, 0x4B, 0x03, 0x04};
  private static final Pattern HTML_TAGS = Pattern.compile("<[^>]+>");
  private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");

  public static final List<String> HEADERS =
      List.of(
          "module_number",
          "parent_number",
          "sort_order",
          "number_mode",
          "custom_number",
          "title",
          "slug",
          "summary",
          "status",
          "estimated_minutes",
          "media_type",
          "provider",
          "source_url",
          "video_id",
          "video_title",
          "video_start_seconds",
          "notes",
          "link_note");

  private final CourseRepository courses;
  private final CourseNodeRepository nodes;
  private final ModuleMediaRepository media;
  private final ModuleNoteRepository notes;
  private final ContentService content;
  private final Slugs slugs;
  private final ObjectMapper objectMapper;
  private final AuditService audit;

  public ModuleImportService(
      CourseRepository courses,
      CourseNodeRepository nodes,
      ModuleMediaRepository media,
      ModuleNoteRepository notes,
      ContentService content,
      Slugs slugs,
      ObjectMapper objectMapper,
      AuditService audit) {
    this.courses = courses;
    this.nodes = nodes;
    this.media = media;
    this.notes = notes;
    this.content = content;
    this.slugs = slugs;
    this.objectMapper = objectMapper;
    this.audit = audit;
  }

  public byte[] buildTemplate() {
    try (XSSFWorkbook workbook = new XSSFWorkbook()) {
      Sheet sheet = workbook.createSheet("Modules");
      Row header = sheet.createRow(0);
      for (int i = 0; i < HEADERS.size(); i++) {
        header.createCell(i).setCellValue(HEADERS.get(i));
      }
      Row module = sheet.createRow(1);
      module.createCell(0).setCellValue("1");
      module.createCell(2).setCellValue(1);
      module.createCell(3).setCellValue("AUTO");
      module.createCell(5).setCellValue("Example module");
      module.createCell(8).setCellValue("DRAFT");

      Row lesson1 = sheet.createRow(2);
      lesson1.createCell(0).setCellValue("1.1");
      lesson1.createCell(1).setCellValue("1");
      lesson1.createCell(2).setCellValue(1);
      lesson1.createCell(3).setCellValue("AUTO");
      lesson1.createCell(5).setCellValue("Example lesson");
      lesson1.createCell(10).setCellValue("VIDEO_URL");
      lesson1
          .createCell(12)
          .setCellValue("https://www.youtube.com/watch?v=dQw4w9WgXcQ");
      lesson1.createCell(14).setCellValue("Example video");

      Row lesson2 = sheet.createRow(3);
      lesson2.createCell(0).setCellValue("1.2");
      lesson2.createCell(1).setCellValue("1");
      lesson2.createCell(2).setCellValue(2);
      lesson2.createCell(3).setCellValue("AUTO");
      lesson2.createCell(5).setCellValue("Second lesson");
      lesson2.createCell(16).setCellValue("Notes appear as a text block.");

      Sheet allowed = workbook.createSheet("AllowedValues");
      allowed.createRow(0).createCell(0).setCellValue("DRAFT");
      allowed.createRow(1).createCell(0).setCellValue("PUBLISHED");
      allowed.createRow(0).createCell(1).setCellValue("AUTO");
      allowed.createRow(1).createCell(1).setCellValue("CUSTOM");
      allowed.createRow(0).createCell(2).setCellValue("VIDEO_URL");
      workbook.setSheetHidden(workbook.getSheetIndex(allowed), true);

      DataValidationHelper helper = sheet.getDataValidationHelper();
      sheet.addValidationData(listValidation(helper, 1, 500, 8, "AllowedValues!$A$1:$A$2"));
      sheet.addValidationData(listValidation(helper, 1, 500, 4, "AllowedValues!$B$1:$B$2"));
      sheet.addValidationData(listValidation(helper, 1, 500, 10, "AllowedValues!$C$1:$C$1"));

      Sheet help = workbook.createSheet("Help");
      help.createRow(0).createCell(0).setCellValue("module_number is the path key (e.g. 1, 1.2).");
      help.createRow(1).createCell(0).setCellValue("parent_number must match a parent row or existing module.");
      workbook.setSheetHidden(workbook.getSheetIndex(help), true);

      ByteArrayOutputStream out = new ByteArrayOutputStream();
      workbook.write(out);
      return out.toByteArray();
    } catch (IOException exception) {
      throw new ApiException(500, "Template could not be built", null);
    }
  }

  @Transactional(readOnly = true)
  public Map<String, Object> dryRun(
      Long courseId, byte[] bytes, String mode, String fileName) {
    requireCourse(courseId);
    Plan plan = plan(courseId, bytes, mode, fileName);
    return plan.body(false);
  }

  @Transactional
  public Map<String, Object> commitImport(
      AuthUser actor,
      Long courseId,
      byte[] bytes,
      String mode,
      boolean importValidOnly,
      String fileName,
      String ip) {
    requireCourse(courseId);
    Plan plan = plan(courseId, bytes, mode, fileName);
  if (plan.summary().errorCount() > 0 && !importValidOnly) {
      return Map.of(
          "created", 0,
          "updated", 0,
          "skipped", 0,
          "errors", plan.summary().errorCount());
    }
    int created = 0;
    int updated = 0;
    int skipped = 0;
    Map<String, Long> idByModule = new HashMap<>(plan.existingIds());
    List<RowPlan> ordered = topological(plan.rows());
    for (RowPlan row : ordered) {
      if (row.action().equals("SKIP")) {
        skipped++;
        continue;
      }
      if (row.action().equals("ERROR") || !row.errors().isEmpty()) {
        continue;
      }
      if (row.action().equals("NEW") || row.action().equals("UPDATE")) {
        if (row.action().equals("NEW")) {
          Long id = createRow(actor, courseId, row, idByModule, ip);
          idByModule.put(row.moduleNumber(), id);
          created++;
        } else {
          applyUpdate(actor, courseId, row, idByModule, ip);
          updated++;
        }
      }
    }
    audit.record(
        actor.id(),
        actor.email(),
        "MODULE_IMPORT",
        "module",
        String.valueOf(courseId),
        null,
        Map.of(
            "fileName",
            fileName == null ? "" : fileName,
            "created",
            created,
            "updated",
            updated,
            "skipped",
            skipped),
        ip);
    return Map.of(
        "created", created,
        "updated", updated,
        "skipped", skipped);
  }

  @Transactional(readOnly = true)
  public byte[] export(Long courseId) {
    Course course = requireCourse(courseId);
    List<CourseNode> all = nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId);
    Map<Long, List<CourseNode>> children = childrenMap(all);
    List<CourseNode> roots = roots(all);
    List<String[]> rows = new ArrayList<>();
    walkExport(roots, children, "", rows, course.getId());
    return writeWorkbook(rows);
  }

  private Long createRow(
      AuthUser actor, Long courseId, RowPlan row, Map<String, Long> idByModule, String ip) {
    Long parentId = null;
    if (!row.parentNumber().isBlank()) {
      parentId = idByModule.get(row.parentNumber().trim());
    }
    Map<String, Object> created =
        content.create(actor, courseId, parentId, row.title(), ip);
    Long id = ((Number) created.get("id")).longValue();
    int version = ((Number) created.get("rowVersion")).intValue();
    Map<String, Object> detail =
        content.update(
            actor,
            courseId,
            id,
            row.title(),
            effectiveSlug(row),
            row.summary(),
            row.numberMode(),
            row.customNumber(),
            row.estimatedMinutes(),
            null,
            null,
            row.status(),
            version,
            ip);
    version = ((Number) detail.get("rowVersion")).intValue();
    applySortAndParent(actor, courseId, id, parentId, row.sortOrder(), version, ip);
    detail = content.module(courseId, id);
    version = ((Number) detail.get("rowVersion")).intValue();
    saveBlocksAndMedia(actor, courseId, id, row, version, ip);
    return id;
  }

  private void applyUpdate(
      AuthUser actor, Long courseId, RowPlan row, Map<String, Long> idByModule, String ip) {
    Long id = idByModule.get(row.moduleNumber());
    Map<String, Object> detail = content.module(courseId, id);
    int version = ((Number) detail.get("rowVersion")).intValue();
    Long parentId =
        row.parentNumber().isBlank()
            ? null
            : idByModule.get(row.parentNumber().trim());
    content.update(
        actor,
        courseId,
        id,
        row.title(),
        row.slug().isBlank() ? String.valueOf(detail.get("slug")) : row.slug(),
        row.summary(),
        row.numberMode(),
        row.customNumber(),
        row.estimatedMinutes(),
        null,
        null,
        row.status(),
        version,
        ip);
    detail = content.module(courseId, id);
    version = ((Number) detail.get("rowVersion")).intValue();
    applySortAndParent(actor, courseId, id, parentId, row.sortOrder(), version, ip);
    detail = content.module(courseId, id);
    version = ((Number) detail.get("rowVersion")).intValue();
    saveBlocksAndMedia(actor, courseId, id, row, version, ip);
  }

  private void applySortAndParent(
      AuthUser actor,
      Long courseId,
      Long id,
      Long parentId,
      Integer sortOrder,
      int version,
      String ip) {
    CourseNode node = nodes.findById(id).orElseThrow();
    Long currentParent = node.getParent() == null ? null : node.getParent().getId();
    if ((parentId == null && currentParent != null) || (parentId != null && !parentId.equals(currentParent))) {
      int index = sortOrder == null ? 0 : Math.max(0, sortOrder - 1);
      content.move(actor, courseId, id, parentId, index, version, ip);
      node = nodes.findById(id).orElseThrow();
      version = node.getRowVersion();
    }
    if (sortOrder != null && sortOrder > 0 && node.getSortOrder() != sortOrder) {
      node.setSortOrder(sortOrder);
      nodes.save(node);
    }
  }

  private void saveBlocksAndMedia(
      AuthUser actor, Long courseId, Long id, RowPlan row, int version, String ip) {
    List<JsonNode> blocks = buildBlocks(row);
    if (!blocks.isEmpty()) {
      Map<String, Object> draft = content.saveDraft(actor, courseId, id, blocks, version, ip);
      version = ((Number) draft.get("rowVersion")).intValue();
      if ("PUBLISHED".equals(row.status())) {
        content.publishContent(actor, courseId, id, ip);
        CourseNode node = nodes.findById(id).orElseThrow();
        version = node.getRowVersion();
      }
    }
    if ("VIDEO_URL".equals(row.mediaType())) {
      content.saveMedia(
          actor,
          courseId,
          id,
          "VIDEO_URL",
          row.sourceUrl(),
          row.videoTitle(),
          null,
          row.videoStartSeconds(),
          null,
          null,
          null,
          null,
          version,
          ip);
    }
  }

  private List<JsonNode> buildBlocks(RowPlan row) {
    List<JsonNode> blocks = new ArrayList<>();
    if ("VIDEO_URL".equals(row.mediaType()) && !row.sourceUrl().isBlank()) {
      Map<String, Object> video = new LinkedHashMap<>();
      video.put("type", "videoLink");
      video.put("url", row.parsedVideo().url());
      if (!row.videoTitle().isBlank()) {
        video.put("videoTitle", row.videoTitle());
      }
      if (row.videoStartSeconds() != null) {
        video.put("startSeconds", row.videoStartSeconds());
      }
      blocks.add(objectMapper.valueToTree(video));
    }
    if (!row.notes().isBlank()) {
      List<Map<String, Object>> paragraphs = new ArrayList<>();
      for (String part : row.notes().split("\n\n")) {
        String text = part.trim();
        if (!text.isBlank()) {
          paragraphs.add(Map.of("type", "paragraph", "text", text));
        }
      }
      if (!paragraphs.isEmpty()) {
        Map<String, Object> text = new LinkedHashMap<>();
        text.put("type", "text");
        text.put("blocks", paragraphs);
        blocks.add(objectMapper.valueToTree(text));
      }
    }
    return blocks;
  }

  private Plan plan(Long courseId, byte[] bytes, String mode, String fileName) {
    ParsedFile parsed = parse(bytes);
    PathIndex existing = PathIndex.of(nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId));
    Map<String, Integer> duplicates = new HashMap<>();
    for (ParsedRow row : parsed.rows()) {
      if (!row.moduleNumber().isBlank()) {
        duplicates.merge(row.moduleNumber().trim(), 1, Integer::sum);
      }
    }
    Set<String> fileModules = new HashSet<>();
    for (ParsedRow row : parsed.rows()) {
      if (!row.moduleNumber().isBlank()) {
        fileModules.add(row.moduleNumber().trim());
      }
    }
    Map<String, String> slugByParent = new LinkedHashMap<>();
    Map<String, String> parentOf = new HashMap<>();
    for (ParsedRow row : parsed.rows()) {
      if (!row.moduleNumber().isBlank()) {
        parentOf.put(row.moduleNumber().trim(), row.parentNumber().trim());
      }
    }
    List<RowPlan> rowPlans = new ArrayList<>();
    int newCount = 0;
    int updateCount = 0;
    int skipCount = 0;
    int errorCount = 0;
    List<String> quizzesToCreate = new ArrayList<>();
    for (ParsedRow row : parsed.rows()) {
      List<String> errors = new ArrayList<>();
      String moduleNumber = row.moduleNumber().trim();
      String parentNumber = row.parentNumber().trim();
      if (moduleNumber.isBlank()) {
        errors.add("module_number is required");
      }
      if (duplicates.getOrDefault(moduleNumber, 0) > 1) {
        errors.add("Duplicate module_number in file");
      }
      if (!parentNumber.isBlank()
          && !fileModules.contains(parentNumber)
          && !existing.contains(parentNumber)) {
        errors.add("parent_number not found in file or existing course");
      }
      if (row.title().isBlank()) {
        errors.add("title is required");
      } else if (row.title().length() > 200) {
        errors.add("title must be 200 characters or fewer");
      }
      if (row.summary().length() > 500) {
        errors.add("summary must be 500 characters or fewer");
      }
      String status = row.status().isBlank() ? "DRAFT" : row.status().trim().toUpperCase(Locale.ROOT);
      if (!status.equals("DRAFT") && !status.equals("PUBLISHED")) {
        errors.add("status must be DRAFT or PUBLISHED");
      }
      String numberMode =
          row.numberMode().isBlank() ? "AUTO" : row.numberMode().trim().toUpperCase(Locale.ROOT);
      if (!numberMode.equals("AUTO") && !numberMode.equals("CUSTOM")) {
        errors.add("number_mode must be AUTO or CUSTOM");
      }
      String customNumber = row.customNumber().trim();
      if (numberMode.equals("CUSTOM")) {
        if (customNumber.isBlank()) {
          errors.add("custom_number is required when number_mode is CUSTOM");
        } else if (customNumber.length() > 20) {
          errors.add("custom_number must be 20 characters or fewer");
        }
      } else if (!customNumber.isBlank()) {
        errors.add("custom_number is only allowed when number_mode is CUSTOM");
      }
      String slug = row.slug().trim();
      if (!slug.isBlank() && (!SLUG.matcher(slug).matches() || slug.length() > 160)) {
        errors.add("slug must be lowercase letters, numbers, and hyphens");
      }
      String parentKey = parentNumber.isBlank() ? "" : parentNumber;
      String effectiveSlug =
          slug.isBlank()
              ? (row.title().isBlank() ? "" : slugs.slugify(row.title()))
              : slug;
      if (!effectiveSlug.isBlank()) {
        String slugKey = parentKey + "\0" + effectiveSlug;
        if (slugByParent.containsKey(slugKey)) {
          errors.add("slug clashes with another row under the same parent");
        } else {
          Long matchId = existing.byPath().get(moduleNumber);
          if (existing.slugTaken(parentKey, effectiveSlug)
              && (matchId == null || !existing.slugOwner(parentKey, effectiveSlug, matchId))) {
            errors.add("slug clashes with an existing sibling");
          }
          slugByParent.put(slugKey, moduleNumber);
        }
      }
      if (row.estimatedMinutesRaw() != null && !row.estimatedMinutesRaw().isBlank()) {
        try {
          int minutes = Integer.parseInt(row.estimatedMinutesRaw().trim());
          if (minutes < 1 || minutes > 600) {
            errors.add("estimated_minutes must be between 1 and 600");
          }
        } catch (NumberFormatException exception) {
          errors.add("estimated_minutes must be a number");
        }
      }
      String mediaType = row.mediaType().trim().toUpperCase(Locale.ROOT);
      if (mediaType.isBlank()) {
        mediaType = "";
      } else if (!mediaType.equals("VIDEO_URL")) {
        errors.add("media_type must be blank or VIDEO_URL");
      }
      VideoUrls.Parsed parsedVideo = null;
      if ("VIDEO_URL".equals(mediaType)) {
        if (row.sourceUrl().isBlank()) {
          errors.add("source_url is required when media_type is VIDEO_URL");
        } else {
          try {
            parsedVideo = VideoUrls.parse(row.sourceUrl());
            if ("MP4".equals(parsedVideo.provider())) {
              errors.add("Video URL must be YouTube or Vimeo");
            } else if (!"YOUTUBE".equals(parsedVideo.provider())
                && !"VIMEO".equals(parsedVideo.provider())) {
              errors.add("Video URL must be YouTube or Vimeo");
            }
          } catch (ApiException exception) {
            errors.add(exception.getMessage());
          }
        }
        if (!row.provider().isBlank() && parsedVideo != null && !row.provider().trim().equalsIgnoreCase(parsedVideo.provider())) {
          errors.add("provider does not match the video URL");
        }
        if (!row.videoId().isBlank() && parsedVideo != null && !row.videoId().trim().equals(parsedVideo.videoId())) {
          errors.add("video_id does not match the video URL");
        }
        if (row.videoTitle().length() > 200) {
          errors.add("video_title must be 200 characters or fewer");
        }
        if (!row.videoStartSecondsRaw().isBlank()) {
          try {
            int start = Integer.parseInt(row.videoStartSecondsRaw().trim());
            if (start < 0) {
              errors.add("video_start_seconds must be zero or greater");
            }
          } catch (NumberFormatException exception) {
            errors.add("video_start_seconds must be a whole number");
          }
        }
      }
      String notes = stripHtml(row.notes());
      if (!moduleNumber.isBlank() && parentCycle(parentOf, moduleNumber)) {
        errors.add("Circular parent chain");
      }
      Long existingId = existing.byPath().get(moduleNumber);
      Integer estimatedMinutes = null;
      if (row.estimatedMinutesRaw() != null && !row.estimatedMinutesRaw().isBlank()) {
        estimatedMinutes = Integer.parseInt(row.estimatedMinutesRaw().trim());
      }
      Integer sortOrder = null;
      if (!row.sortOrderRaw().isBlank()) {
        sortOrder = Integer.parseInt(row.sortOrderRaw().trim());
      }
      Integer startSeconds = null;
      if (!row.videoStartSecondsRaw().isBlank()) {
        startSeconds = Integer.parseInt(row.videoStartSecondsRaw().trim());
      }
      String action;
      if (!errors.isEmpty()) {
        action = "ERROR";
        errorCount++;
      } else if (existingId != null) {
        if ("UPSERT".equals(mode)
            && !unchanged(
                existingId,
                row.title().trim(),
                row.summary().trim(),
                status,
                numberMode,
                numberMode.equals("CUSTOM") ? customNumber : null,
                sortOrder,
                estimatedMinutes,
                mediaType,
                parsedVideo,
                row.videoTitle().trim(),
                startSeconds,
                notes,
                effectiveSlug)) {
          action = "UPDATE";
          updateCount++;
        } else {
          action = "SKIP";
          skipCount++;
        }
      } else {
        action = "NEW";
        newCount++;
        if (parentNumber.isBlank()) {
          quizzesToCreate.add("Module " + moduleNumber + " quiz");
        }
      }
      int depth = moduleNumber.isBlank() ? 0 : moduleNumber.split("\\.").length;
      rowPlans.add(
          new RowPlan(
              row.rowNumber(),
              moduleNumber,
              parentNumber,
              row.title().trim(),
              effectiveSlug,
              row.summary().trim(),
              status,
              numberMode,
              numberMode.equals("CUSTOM") ? customNumber : null,
              sortOrder,
              estimatedMinutes,
              mediaType,
              row.sourceUrl().trim(),
              row.videoTitle().trim(),
              startSeconds,
              notes,
              parsedVideo,
              action,
              errors,
              depth,
              existingId));
    }
    Summary summary =
        new Summary(newCount, updateCount, skipCount, errorCount, quizzesToCreate);
    return new Plan(
        mode,
        fileName == null ? "" : fileName,
        parsed.warnings(),
        summary,
        rowPlans,
        existing.byPath());
  }

  private static boolean parentCycle(Map<String, String> parents, String start) {
    Set<String> seen = new HashSet<>();
    String current = start;
    while (current != null && !current.isBlank()) {
      if (!seen.add(current)) {
        return true;
      }
      current = parents.get(current);
    }
    return false;
  }

  private String effectiveSlug(RowPlan row) {
    return row.slug().isBlank() ? slugs.slugify(row.title()) : row.slug();
  }

  private boolean unchanged(
      Long id,
      String title,
      String summary,
      String status,
      String numberMode,
      String customNumber,
      Integer sortOrder,
      Integer estimatedMinutes,
      String mediaType,
      VideoUrls.Parsed parsedVideo,
      String videoTitle,
      Integer startSeconds,
      String notes,
      String slug) {
    CourseNode node = nodes.findById(id).orElseThrow();
    if (!node.getTitle().equals(title)) {
      return false;
    }
    if (!nullToEmpty(node.getSummary()).equals(summary)) {
      return false;
    }
    if (!node.getStatus().equals(status)) {
      return false;
    }
    if (!node.getNumberMode().equals(numberMode)) {
      return false;
    }
    String currentCustom = node.getCustomNumber() == null ? "" : node.getCustomNumber();
    String nextCustom = customNumber == null ? "" : customNumber;
    if (!currentCustom.equals(nextCustom)) {
      return false;
    }
    if (sortOrder != null && node.getSortOrder() != sortOrder) {
      return false;
    }
    Integer currentMinutes = node.getEstimatedMinutes();
    if ((currentMinutes == null && estimatedMinutes != null)
        || (currentMinutes != null && !currentMinutes.equals(estimatedMinutes))) {
      return false;
    }
    if (!node.getSlug().equals(slug)) {
      return false;
    }
    ModuleMedia mediaRow = media.findByModuleId(id).orElse(null);
    String currentType = mediaRow == null ? "" : nullToEmpty(mediaRow.getMediaType());
    if ("NONE".equals(currentType)) {
      currentType = "";
    }
    if (!currentType.equals(mediaType == null ? "" : mediaType)) {
      return false;
    }
    if ("VIDEO_URL".equals(mediaType)) {
      if (mediaRow == null || parsedVideo == null) {
        return false;
      }
      if (!nullToEmpty(mediaRow.getSourceUrl()).equals(parsedVideo.url())) {
        return false;
      }
      if (!nullToEmpty(mediaRow.getVideoTitle()).equals(videoTitle)) {
        return false;
      }
      int currentStart = mediaRow.getStartSeconds() == null ? 0 : mediaRow.getStartSeconds();
      int nextStart = startSeconds == null ? 0 : startSeconds;
      if (currentStart != nextStart) {
        return false;
      }
    }
    return exportNotes(id).equals(notes == null ? "" : notes);
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }

  private ParsedFile parse(byte[] bytes) {
    if (bytes == null || bytes.length == 0) {
      throw new ApiException(400, "Upload a file to import", "VALIDATION");
    }
    if (bytes.length > MAX_BYTES) {
      throw new ApiException(400, "File must be 5 MB or smaller", "VALIDATION");
    }
    if (startsWithMagic(bytes)) {
      return parseXlsx(bytes);
    }
    if (looksBinary(bytes)) {
      throw new ApiException(400, "Only Excel .xlsx or UTF-8 CSV files are supported", "VALIDATION");
    }
    return parseCsv(bytes);
  }

  private static boolean looksBinary(byte[] bytes) {
    int sample = Math.min(bytes.length, 512);
    int suspicious = 0;
    for (int i = 0; i < sample; i++) {
      int value = bytes[i] & 0xFF;
      if (value == 0 || (value < 32 && value != '\n' && value != '\r' && value != '\t')) {
        suspicious++;
      }
    }
    return suspicious > 8;
  }

  private ParsedFile parseXlsx(byte[] bytes) {
    try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
      Sheet sheet = workbook.getSheet("Modules");
      if (sheet == null) {
        sheet = workbook.getSheetAt(0);
      }
      return readSheet(sheet);
    } catch (IOException exception) {
      throw new ApiException(400, "That Excel file could not be read", "VALIDATION");
    }
  }

  private ParsedFile parseCsv(byte[] bytes) {
    String text = decodeUtf8(bytes);
    List<String[]> lines = readCsv(text);
    if (lines.isEmpty()) {
      throw new ApiException(400, "The file has no data rows", "VALIDATION");
    }
    Map<String, Integer> columns = headerIndex(lines.get(0));
    List<String> warnings = unknownColumns(columns.keySet());
    requireHeaders(columns);
    List<ParsedRow> rows = new ArrayList<>();
    for (int i = 1; i < lines.size() && rows.size() < MAX_ROWS; i++) {
      String[] line = lines.get(i);
      if (blankLine(line)) {
        continue;
      }
      rows.add(readValues(i + 1, line, columns));
    }
    if (lines.size() - 1 > MAX_ROWS) {
      throw new ApiException(400, "At most 500 data rows are allowed", "VALIDATION");
    }
    return new ParsedFile(rows, warnings);
  }

  private ParsedFile readSheet(Sheet sheet) {
    Row header = sheet.getRow(0);
    if (header == null) {
      throw new ApiException(400, "The sheet is missing a header row", "VALIDATION");
    }
    Map<String, Integer> columns = new LinkedHashMap<>();
    for (int col = 0; col < header.getLastCellNum(); col++) {
      String name = cellText(header, col);
      if (!name.isBlank()) {
        columns.put(name, col);
      }
    }
    List<String> warnings = unknownColumns(columns.keySet());
    requireHeaders(columns);
    List<ParsedRow> rows = new ArrayList<>();
    for (int i = 1; i <= sheet.getLastRowNum() && rows.size() < MAX_ROWS; i++) {
      Row row = sheet.getRow(i);
      if (row == null || blankRow(row, columns.size())) {
        continue;
      }
      rows.add(readRow(i + 1, row, columns));
    }
    if (sheet.getLastRowNum() > MAX_ROWS) {
      throw new ApiException(400, "At most 500 data rows are allowed", "VALIDATION");
    }
    return new ParsedFile(rows, warnings);
  }

  private static List<String> unknownColumns(Set<String> found) {
    List<String> warnings = new ArrayList<>();
    for (String name : found) {
      if (!HEADERS.contains(name)) {
        warnings.add("Unknown column: " + name);
      }
    }
    return warnings;
  }

  private static void requireHeaders(Map<String, Integer> columns) {
    List<String> missing = new ArrayList<>();
    for (String header : HEADERS) {
      if (!columns.containsKey(header)) {
        missing.add(header);
      }
    }
    if (!missing.isEmpty()) {
      throw new ApiException(
          400, "Missing required columns: " + String.join(", ", missing), "VALIDATION");
    }
  }

  private ParsedRow readRow(int rowNumber, Row row, Map<String, Integer> columns) {
    return new ParsedRow(
        rowNumber,
        cell(row, columns.get("module_number")),
        cell(row, columns.get("parent_number")),
        cell(row, columns.get("sort_order")),
        cell(row, columns.get("number_mode")),
        cell(row, columns.get("custom_number")),
        cell(row, columns.get("title")),
        cell(row, columns.get("slug")),
        cell(row, columns.get("summary")),
        cell(row, columns.get("status")),
        cell(row, columns.get("estimated_minutes")),
        cell(row, columns.get("media_type")),
        cell(row, columns.get("provider")),
        cell(row, columns.get("source_url")),
        cell(row, columns.get("video_id")),
        cell(row, columns.get("video_title")),
        cell(row, columns.get("video_start_seconds")),
        cell(row, columns.get("notes")),
        cell(row, columns.get("link_note")));
  }

  private ParsedRow readValues(int rowNumber, String[] line, Map<String, Integer> columns) {
    return new ParsedRow(
        rowNumber,
        value(line, columns.get("module_number")),
        value(line, columns.get("parent_number")),
        value(line, columns.get("sort_order")),
        value(line, columns.get("number_mode")),
        value(line, columns.get("custom_number")),
        value(line, columns.get("title")),
        value(line, columns.get("slug")),
        value(line, columns.get("summary")),
        value(line, columns.get("status")),
        value(line, columns.get("estimated_minutes")),
        value(line, columns.get("media_type")),
        value(line, columns.get("provider")),
        value(line, columns.get("source_url")),
        value(line, columns.get("video_id")),
        value(line, columns.get("video_title")),
        value(line, columns.get("video_start_seconds")),
        value(line, columns.get("notes")),
        value(line, columns.get("link_note")));
  }

  private static String value(String[] line, Integer index) {
    if (index == null || index < 0 || index >= line.length) {
      return "";
    }
    return line[index] == null ? "" : line[index].trim();
  }

  private static String cell(Row row, Integer index) {
    if (index == null) {
      return "";
    }
    return cellText(row, index);
  }

  private static String cellText(Row row, int index) {
    Cell cell = row.getCell(index);
    if (cell == null) {
      return "";
    }
    return switch (cell.getCellType()) {
      case NUMERIC -> {
        double value = cell.getNumericCellValue();
        if (Math.rint(value) == value) {
          yield String.valueOf((long) value);
        }
        yield Double.toString(value);
      }
      case BOOLEAN -> Boolean.toString(cell.getBooleanCellValue());
      case FORMULA -> cell.toString().trim();
      default -> cell.toString().trim();
    };
  }

  private static boolean blankRow(Row row, int columns) {
    for (int i = 0; i < columns; i++) {
      if (!cellText(row, i).isBlank()) {
        return false;
      }
    }
    return true;
  }

  private static boolean blankLine(String[] line) {
    for (String part : line) {
      if (part != null && !part.isBlank()) {
        return false;
      }
    }
    return true;
  }

  private static String decodeUtf8(byte[] bytes) {
    if (bytes.length >= 3 && bytes[0] == (byte) 0xEF && bytes[1] == (byte) 0xBB && bytes[2] == (byte) 0xBF) {
      return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
    }
    return new String(bytes, StandardCharsets.UTF_8);
  }

  private static List<String[]> readCsv(String text) {
    List<String[]> rows = new ArrayList<>();
    List<String> current = new ArrayList<>();
    StringBuilder field = new StringBuilder();
    boolean inQuotes = false;
    for (int i = 0; i < text.length(); i++) {
      char ch = text.charAt(i);
      if (inQuotes) {
        if (ch == '"') {
          if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
            field.append('"');
            i++;
          } else {
            inQuotes = false;
          }
        } else {
          field.append(ch);
        }
        continue;
      }
      if (ch == '"') {
        inQuotes = true;
      } else if (ch == ',') {
        current.add(field.toString());
        field.setLength(0);
      } else if (ch == '\n' || ch == '\r') {
        if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
          i++;
        }
        current.add(field.toString());
        field.setLength(0);
        rows.add(current.toArray(String[]::new));
        current = new ArrayList<>();
      } else {
        field.append(ch);
      }
    }
    if (!field.isEmpty() || !current.isEmpty()) {
      current.add(field.toString());
      rows.add(current.toArray(String[]::new));
    }
    return rows;
  }

  private static Map<String, Integer> headerIndex(String[] header) {
    Map<String, Integer> columns = new LinkedHashMap<>();
    for (int i = 0; i < header.length; i++) {
      String name = header[i] == null ? "" : header[i].trim();
      if (!name.isBlank()) {
        columns.put(name, i);
      }
    }
    return columns;
  }

  private static boolean startsWithMagic(byte[] bytes) {
    if (bytes.length < XLSX_MAGIC.length) {
      return false;
    }
    for (int i = 0; i < XLSX_MAGIC.length; i++) {
      if (bytes[i] != XLSX_MAGIC[i]) {
        return false;
      }
    }
    return true;
  }

  private static String stripHtml(String value) {
    return HTML_TAGS.matcher(value).replaceAll("").trim();
  }

  private List<RowPlan> topological(List<RowPlan> rows) {
    Map<String, RowPlan> byModule = new LinkedHashMap<>();
    for (RowPlan row : rows) {
      if (!row.moduleNumber().isBlank()) {
        byModule.put(row.moduleNumber(), row);
      }
    }
    List<RowPlan> ordered = new ArrayList<>();
    Set<String> done = new HashSet<>();
    while (ordered.size() < byModule.size()) {
      boolean progress = false;
      for (RowPlan row : rows) {
        if (done.contains(row.moduleNumber())) {
          continue;
        }
        String parent = row.parentNumber();
        if (parent.isBlank() || done.contains(parent) || !byModule.containsKey(parent)) {
          ordered.add(row);
          done.add(row.moduleNumber());
          progress = true;
        }
      }
      if (!progress) {
        break;
      }
    }
    return ordered;
  }

  private void walkExport(
      List<CourseNode> level,
      Map<Long, List<CourseNode>> children,
      String parentPath,
      List<String[]> out,
      Long courseId) {
    for (CourseNode node : level) {
      String key = pathKey(node);
      String path = parentPath.isBlank() ? key : parentPath + "." + key;
      ModuleMedia mediaRow = media.findByModuleId(node.getId()).orElse(null);
      String notes = exportNotes(node.getId());
      out.add(
          new String[] {
            path,
            parentPath,
            String.valueOf(node.getSortOrder()),
            node.getNumberMode(),
            node.getCustomNumber() == null ? "" : node.getCustomNumber(),
            node.getTitle(),
            node.getSlug(),
            node.getSummary(),
            node.getStatus(),
            node.getEstimatedMinutes() == null ? "" : String.valueOf(node.getEstimatedMinutes()),
            mediaRow == null || mediaRow.getMediaType() == null
                ? ""
                : mediaRow.getMediaType(),
            mediaRow == null || mediaRow.getProvider() == null ? "" : mediaRow.getProvider(),
            mediaRow == null || mediaRow.getSourceUrl() == null ? "" : mediaRow.getSourceUrl(),
            mediaRow == null || mediaRow.getVideoId() == null ? "" : mediaRow.getVideoId(),
            mediaRow == null || mediaRow.getVideoTitle() == null ? "" : mediaRow.getVideoTitle(),
            mediaRow == null || mediaRow.getStartSeconds() == null
                ? ""
                : String.valueOf(mediaRow.getStartSeconds()),
            notes,
            ""
          });
      walkExport(children.getOrDefault(node.getId(), List.of()), children, path, out, courseId);
    }
  }

  private String exportNotes(Long moduleId) {
    // Prefer latest draft so re-import change detection sees unsaved published notes too.
    ModuleNoteVersion version =
        notes.findByModuleIdOrderByVersionDesc(moduleId).stream().findFirst().orElse(null);
    if (version == null || version.getBlocks() == null) {
      return "";
    }
    StringBuilder text = new StringBuilder();
    for (Map<String, Object> block : version.getBlocks()) {
      if (!"text".equals(block.get("type"))) {
        continue;
      }
      @SuppressWarnings("unchecked")
      List<Map<String, Object>> sub = (List<Map<String, Object>>) block.get("blocks");
      if (sub == null) {
        continue;
      }
      for (Map<String, Object> paragraph : sub) {
        if ("paragraph".equals(paragraph.get("type"))) {
          if (!text.isEmpty()) {
            text.append("\n\n");
          }
          text.append(String.valueOf(paragraph.getOrDefault("text", "")));
        }
      }
    }
    return text.toString();
  }

  private static String pathKey(CourseNode node) {
    if ("CUSTOM".equals(node.getNumberMode())
        && node.getCustomNumber() != null
        && !node.getCustomNumber().isBlank()) {
      return node.getCustomNumber().trim();
    }
    return String.valueOf(node.getSortOrder());
  }

  private byte[] writeWorkbook(List<String[]> rows) {
    try (XSSFWorkbook workbook = new XSSFWorkbook()) {
      Sheet sheet = workbook.createSheet("Modules");
      Row header = sheet.createRow(0);
      for (int i = 0; i < HEADERS.size(); i++) {
        header.createCell(i).setCellValue(HEADERS.get(i));
      }
      int rowIndex = 1;
      for (String[] data : rows) {
        Row row = sheet.createRow(rowIndex++);
        for (int i = 0; i < data.length; i++) {
          row.createCell(i).setCellValue(data[i]);
        }
      }
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      workbook.write(out);
      return out.toByteArray();
    } catch (IOException exception) {
      throw new ApiException(500, "Export could not be built", null);
    }
  }

  private static Map<Long, List<CourseNode>> childrenMap(List<CourseNode> all) {
    Map<Long, List<CourseNode>> children = new HashMap<>();
    for (CourseNode node : all) {
      if (node.getParent() != null) {
        children.computeIfAbsent(node.getParent().getId(), key -> new ArrayList<>()).add(node);
      }
    }
    return children;
  }

  private static List<CourseNode> roots(List<CourseNode> all) {
    List<CourseNode> roots = new ArrayList<>();
    for (CourseNode node : all) {
      if (node.getParent() == null) {
        roots.add(node);
      }
    }
    return roots;
  }

  private Course requireCourse(Long courseId) {
    return courses
        .findById(courseId)
        .filter(course -> course.getDeletedAt() == null)
        .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
  }

  private static DataValidation listValidation(
      DataValidationHelper helper, int firstRow, int lastRow, int col, String range) {
    DataValidationConstraint constraint = helper.createFormulaListConstraint(range);
    CellRangeAddressList address = new CellRangeAddressList(firstRow, lastRow, col, col);
    DataValidation validation = helper.createValidation(constraint, address);
    validation.setShowErrorBox(true);
    return validation;
  }

  static final class PathIndex {
    private final Map<String, Long> byPath = new LinkedHashMap<>();
    private final Map<String, Long> slugOwners = new HashMap<>();

    static PathIndex of(List<CourseNode> rows) {
      PathIndex index = new PathIndex();
      Map<Long, List<CourseNode>> children = childrenMap(rows);
      for (List<CourseNode> list : children.values()) {
        list.sort((left, right) -> Integer.compare(left.getSortOrder(), right.getSortOrder()));
      }
      List<CourseNode> roots = roots(rows);
      roots.sort((left, right) -> Integer.compare(left.getSortOrder(), right.getSortOrder()));
      index.walk(roots, children, "");
      return index;
    }

    private void walk(
        List<CourseNode> siblings, Map<Long, List<CourseNode>> children, String parentPath) {
      for (CourseNode node : siblings) {
        String key = pathKey(node);
        String path = parentPath.isBlank() ? key : parentPath + "." + key;
        byPath.put(path, node.getId());
        String slugKey = (parentPath.isBlank() ? "" : parentPath) + "\0" + node.getSlug();
        slugOwners.put(slugKey, node.getId());
        walk(children.getOrDefault(node.getId(), List.of()), children, path);
      }
    }

    Map<String, Long> byPath() {
      return byPath;
    }

    boolean contains(String path) {
      return byPath.containsKey(path);
    }

    boolean slugTaken(String parentPath, String slug) {
      return slugOwners.containsKey(parentPath + "\0" + slug);
    }

    boolean slugOwner(String parentPath, String slug, Long id) {
      Long owner = slugOwners.get(parentPath + "\0" + slug);
      return owner != null && owner.equals(id);
    }
  }

  record ParsedRow(
      int rowNumber,
      String moduleNumber,
      String parentNumber,
      String sortOrderRaw,
      String numberMode,
      String customNumber,
      String title,
      String slug,
      String summary,
      String status,
      String estimatedMinutesRaw,
      String mediaType,
      String provider,
      String sourceUrl,
      String videoId,
      String videoTitle,
      String videoStartSecondsRaw,
      String notes,
      String linkNote) {}

  record ParsedFile(List<ParsedRow> rows, List<String> warnings) {}

  record RowPlan(
      int rowNumber,
      String moduleNumber,
      String parentNumber,
      String title,
      String slug,
      String summary,
      String status,
      String numberMode,
      String customNumber,
      Integer sortOrder,
      Integer estimatedMinutes,
      String mediaType,
      String sourceUrl,
      String videoTitle,
      Integer videoStartSeconds,
      String notes,
      VideoUrls.Parsed parsedVideo,
      String action,
      List<String> errors,
      int depth,
      Long existingId) {}

  record Summary(
      int newCount, int updateCount, int skipCount, int errorCount, List<String> quizzesToCreate) {}

  record Plan(
      String mode,
      String fileName,
      List<String> warnings,
      Summary summary,
      List<RowPlan> rows,
      Map<String, Long> existingIds) {
    Map<String, Object> body(boolean confirmResult) {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("mode", mode);
      body.put("fileName", fileName);
      body.put("warnings", warnings);
      body.put(
          "summary",
          Map.of(
              "newCount", summary.newCount(),
              "updateCount", summary.updateCount(),
              "skipCount", summary.skipCount(),
              "errorCount", summary.errorCount(),
              "quizzesToCreate", summary.quizzesToCreate()));
      List<Map<String, Object>> rowViews = new ArrayList<>();
      for (RowPlan row : rows) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("rowNumber", row.rowNumber());
        view.put("moduleNumber", row.moduleNumber());
        view.put("parentNumber", row.parentNumber());
        view.put("title", row.title());
        view.put("action", row.action());
        view.put("errors", row.errors());
        view.put("depth", row.depth());
        rowViews.add(view);
      }
      body.put("rows", rowViews);
      body.put("canImport", summary.errorCount() == 0);
      if (confirmResult) {
        body.put("created", summary.newCount());
        body.put("updated", summary.updateCount());
        body.put("skipped", summary.skipCount());
      }
      return body;
    }
  }
}