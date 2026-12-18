package com.qbitforce.learning.quiz;

import com.qbitforce.learning.audit.AuditService;
import com.qbitforce.learning.config.ApiException;
import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.CourseNode;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.CourseRepository;
import com.qbitforce.learning.security.AuthUser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
public class QuizExcelService {

  private static final int MAX_ROWS = 1000;
  private static final int MAX_BYTES = 5 * 1024 * 1024;
  private static final byte[] XLSX_MAGIC = {0x50, 0x4B, 0x03, 0x04};

  private static final List<String> HEADERS =
      List.of(
          "module_number",
          "type",
          "difficulty",
          "text",
          "explanation",
          "status",
          "tags",
          "option_1",
          "option_1_correct",
          "option_2",
          "option_2_correct",
          "option_3",
          "option_3_correct",
          "option_4",
          "option_4_correct",
          "option_5",
          "option_5_correct",
          "option_6",
          "option_6_correct");

  private final QuestionRepository questions;
  private final QuestionOptionRepository options;
  private final CourseRepository courses;
  private final CourseNodeRepository nodes;
  private final QuizRepository quizzes;
  private final QuizService quizService;
  private final AuditService audit;

  public QuizExcelService(
      QuestionRepository questions,
      QuestionOptionRepository options,
      CourseRepository courses,
      CourseNodeRepository nodes,
      QuizRepository quizzes,
      QuizService quizService,
      AuditService audit) {
    this.questions = questions;
    this.options = options;
    this.courses = courses;
    this.nodes = nodes;
    this.quizzes = quizzes;
    this.quizService = quizService;
    this.audit = audit;
  }

  public byte[] buildTemplate() {
    try (XSSFWorkbook workbook = new XSSFWorkbook()) {
      Sheet sheet = workbook.createSheet("Questions");
      Row header = sheet.createRow(0);
      for (int i = 0; i < HEADERS.size(); i++) {
        header.createCell(i).setCellValue(HEADERS.get(i));
      }
      addExample(sheet, 1, "SINGLE", "EASY", "Sample single choice?", "A", "TRUE", "B", "FALSE");
      addExample(
          sheet,
          2,
          "MULTIPLE",
          "MEDIUM",
          "Pick two",
          "One",
          "TRUE",
          "Two",
          "TRUE",
          "Three",
          "FALSE");
      addExample(sheet, 3, "TRUE_FALSE", "HARD", "Sky is blue?", "True", "TRUE", "False", "FALSE");

      Sheet allowed = workbook.createSheet("AllowedValues");
      allowed.createRow(0).createCell(0).setCellValue("SINGLE");
      allowed.createRow(1).createCell(0).setCellValue("MULTIPLE");
      allowed.createRow(2).createCell(0).setCellValue("TRUE_FALSE");
      allowed.createRow(0).createCell(1).setCellValue("EASY");
      allowed.createRow(1).createCell(1).setCellValue("MEDIUM");
      allowed.createRow(2).createCell(1).setCellValue("HARD");
      allowed.createRow(0).createCell(2).setCellValue("ACTIVE");
      allowed.createRow(1).createCell(2).setCellValue("INACTIVE");
      allowed.createRow(0).createCell(3).setCellValue("TRUE");
      allowed.createRow(1).createCell(3).setCellValue("FALSE");
      workbook.setSheetHidden(workbook.getSheetIndex(allowed), true);

      DataValidationHelper helper = sheet.getDataValidationHelper();
      sheet.addValidationData(listValidation(helper, 1, 500, 1, "AllowedValues!$A$1:$A$3"));
      sheet.addValidationData(listValidation(helper, 1, 500, 2, "AllowedValues!$B$1:$B$3"));
      sheet.addValidationData(listValidation(helper, 1, 500, 5, "AllowedValues!$C$1:$C$2"));
      for (int col : List.of(8, 10, 12, 14, 16, 18)) {
        sheet.addValidationData(listValidation(helper, 1, 500, col, "AllowedValues!$D$1:$D$2"));
      }

      ByteArrayOutputStream out = new ByteArrayOutputStream();
      workbook.write(out);
      return out.toByteArray();
    } catch (IOException exception) {
      throw new ApiException(500, "Template could not be built", null);
    }
  }

  @Transactional(readOnly = true)
  public Map<String, Object> dryRun(Long courseId, Long quizId, byte[] bytes) {
    requireCourse(courseId);
    if (quizId != null) {
      quizService.requireQuizInCourse(courseId, quizId);
    }
    ParsedFile parsed = parse(bytes);
    TargetIndex index = targetIndex(courseId);
    List<Map<String, Object>> rows = new ArrayList<>();
    int ok = 0;
    int error = 0;
    for (ImportRow row : parsed.rows()) {
      Map<String, Object> preview = validateRow(courseId, quizId, index, row);
      rows.add(preview);
      if ("OK".equals(preview.get("status"))) {
        ok++;
      } else {
        error++;
      }
    }
    return Map.of(
        "okCount", ok,
        "errorCount", error,
        "rows", rows);
  }

  @Transactional
  public Map<String, Object> commitImport(
      AuthUser actor, Long courseId, Long quizId, byte[] bytes, String ip) {
    requireCourse(courseId);
    if (quizId != null) {
      quizService.requireQuizInCourse(courseId, quizId);
    }
    ParsedFile parsed = parse(bytes);
    TargetIndex index = targetIndex(courseId);
    int inserted = 0;
    for (ImportRow row : parsed.rows()) {
      Map<String, Object> preview = validateRow(courseId, quizId, index, row);
      if (!"OK".equals(preview.get("status"))) {
        continue;
      }
      Long targetQuiz = ((Number) preview.get("quizId")).longValue();
      insertRow(actor.id(), courseId, targetQuiz, row);
      inserted++;
    }
    audit.record(
        actor.id(),
        actor.email(),
        "QUIZ_IMPORT",
        "question",
        String.valueOf(courseId),
        null,
        Map.of("inserted", inserted, "quizId", quizId),
        ip);
    return Map.of("inserted", inserted);
  }

  private void insertRow(Long actorId, Long courseId, Long quizId, ImportRow row) {
    Question q = new Question();
    q.setCourseId(courseId);
    q.setQuizId(quizId);
    q.setType(row.type());
    q.setDifficulty(row.difficulty());
    q.setText(row.text());
    q.setExplanation(row.explanation());
    q.setStatus(row.status());
    q.setTags(row.tags());
    q.setVersion(0);
    q.setCreatedBy(actorId);
    q.setUpdatedBy(actorId);
    LocalDateTime now = Time.now();
    q.setCreatedAt(now);
    q.setUpdatedAt(now);
    questions.save(q);
    int order = 0;
    for (ImportOption opt : row.options()) {
      QuestionOption option = new QuestionOption();
      option.setQuestionId(q.getId());
      option.setLabel(opt.label());
      option.setCorrect(opt.correct());
      option.setSortOrder(order++);
      options.save(option);
    }
  }

  private Map<String, Object> validateRow(
      Long courseId, Long fixedQuizId, TargetIndex index, ImportRow row) {
    Map<String, Object> preview = new LinkedHashMap<>();
    preview.put("row", row.rowNumber());
    preview.put("text", row.text());
    List<String> errors = new ArrayList<>();
    Long targetQuiz = fixedQuizId;
    if (targetQuiz == null) {
      if (row.moduleNumber() == null || row.moduleNumber().isBlank()) {
        errors.add("module_number is required for course import");
      } else {
        targetQuiz = index.resolve(row.moduleNumber().trim());
        if (targetQuiz == null) {
          errors.add("Unknown module_number: " + row.moduleNumber());
        }
      }
    }
    if (targetQuiz != null) {
      preview.put("quizId", targetQuiz);
    }
    try {
      List<QuestionBankService.OptionDraft> drafts =
          row.options().stream()
              .map(o -> new QuestionBankService.OptionDraft(o.label(), o.correct(), 0))
              .toList();
      QuestionBankService.validateOptions(row.type(), drafts);
    } catch (ApiException ex) {
      errors.add(ex.getMessage());
    }
    preview.put("status", errors.isEmpty() ? "OK" : "ERROR");
    preview.put("errors", errors);
    return preview;
  }

  private TargetIndex targetIndex(Long courseId) {
    quizService.ensureCourseQuizzes(courseId);
    List<CourseNode> moduleNodes =
        nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId);
    return TargetIndex.of(moduleNodes, quizzes.findByCourseIdOrderByIdAsc(courseId));
  }

  private ParsedFile parse(byte[] bytes) {
    if (bytes == null || bytes.length == 0) {
      throw new ApiException(400, "Upload a file to import", "VALIDATION");
    }
    if (bytes.length > MAX_BYTES) {
      throw new ApiException(400, "File must be 5 MB or smaller", "VALIDATION");
    }
    if (!startsWithMagic(bytes)) {
      throw new ApiException(400, "Only Excel .xlsx files are supported", "VALIDATION");
    }
    try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
      Sheet sheet = workbook.getSheetAt(0);
      List<ImportRow> rows = new ArrayList<>();
      for (int i = 1; i <= sheet.getLastRowNum() && rows.size() < MAX_ROWS; i++) {
        Row row = sheet.getRow(i);
        if (row == null || blank(row)) {
          continue;
        }
        rows.add(readRow(i + 1, row));
      }
      return new ParsedFile(rows);
    } catch (IOException exception) {
      throw new ApiException(400, "That Excel file could not be read", "VALIDATION");
    }
  }

  private ImportRow readRow(int rowNumber, Row row) {
    String moduleNumber = cell(row, 0);
    String type = upper(cell(row, 1));
    String difficulty = upper(cell(row, 2));
    String text = cell(row, 3);
    String explanation = cell(row, 4);
    String status = upper(cell(row, 5));
    if (status.isBlank()) {
      status = "ACTIVE";
    }
    List<String> tags =
        cell(row, 6).isBlank()
            ? List.of()
            : List.of(cell(row, 6).split(",")).stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
    List<ImportOption> options = new ArrayList<>();
    for (int n = 0; n < 6; n++) {
      String label = cell(row, 7 + n * 2);
      String correctRaw = upper(cell(row, 8 + n * 2));
      if (label.isBlank()) {
        continue;
      }
      boolean correct = "TRUE".equals(correctRaw) || "YES".equals(correctRaw) || "1".equals(correctRaw);
      options.add(new ImportOption(label, correct));
    }
    return new ImportRow(
        rowNumber, moduleNumber, type, difficulty, text, explanation, status, tags, options);
  }

  private static boolean blank(Row row) {
    for (int i = 0; i < HEADERS.size(); i++) {
      if (!cell(row, i).isBlank()) {
        return false;
      }
    }
    return true;
  }

  private static String cell(Row row, int index) {
    if (row.getCell(index) == null) {
      return "";
    }
    return row.getCell(index).toString().trim();
  }

  private static String upper(String value) {
    return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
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

  private static DataValidation listValidation(
      DataValidationHelper helper, int firstRow, int lastRow, int col, String range) {
    DataValidationConstraint constraint = helper.createFormulaListConstraint(range);
    CellRangeAddressList address = new CellRangeAddressList(firstRow, lastRow, col, col);
    DataValidation validation = helper.createValidation(constraint, address);
    validation.setShowErrorBox(true);
    return validation;
  }

  private void addExample(
      Sheet sheet,
      int rowIndex,
      String type,
      String difficulty,
      String text,
      String... optionPairs) {
    Row row = sheet.createRow(rowIndex);
    row.createCell(1).setCellValue(type);
    row.createCell(2).setCellValue(difficulty);
    row.createCell(3).setCellValue(text);
    row.createCell(5).setCellValue("ACTIVE");
    for (int i = 0; i < optionPairs.length; i += 2) {
      row.createCell(7 + i).setCellValue(optionPairs[i]);
      row.createCell(8 + i).setCellValue(optionPairs[i + 1]);
    }
  }

  private void requireCourse(Long courseId) {
    courses
        .findById(courseId)
        .filter(course -> course.getDeletedAt() == null)
        .orElseThrow(() -> new ApiException(404, "That course does not exist", null));
  }

  record ImportRow(
      int rowNumber,
      String moduleNumber,
      String type,
      String difficulty,
      String text,
      String explanation,
      String status,
      List<String> tags,
      List<ImportOption> options) {}

  record ImportOption(String label, boolean correct) {}

  record ParsedFile(List<ImportRow> rows) {}

  static final class TargetIndex {
    private final Map<String, Long> byNumber = new LinkedHashMap<>();
    private Long finalQuizId;

    static TargetIndex of(List<CourseNode> rows, List<Quiz> quizzes) {
      TargetIndex index = new TargetIndex();
      Map<Long, Long> quizByModule = new LinkedHashMap<>();
      for (Quiz quiz : quizzes) {
        if (QuizService.KIND_FINAL.equals(quiz.getKind())) {
          index.finalQuizId = quiz.getId();
        } else if (quiz.getModuleId() != null) {
          quizByModule.put(quiz.getModuleId(), quiz.getId());
        }
      }
      Map<Long, List<CourseNode>> children = new LinkedHashMap<>();
      List<CourseNode> roots = new ArrayList<>();
      for (CourseNode node : rows) {
        if (node.getParent() == null) {
          roots.add(node);
        } else {
          children.computeIfAbsent(node.getParent().getId(), key -> new ArrayList<>()).add(node);
        }
      }
      index.number(roots, null, children, quizByModule);
      if (index.finalQuizId != null) {
        index.byNumber.put("final", index.finalQuizId);
        index.byNumber.put("FINAL", index.finalQuizId);
      }
      return index;
    }

    private void number(
        List<CourseNode> siblings,
        String parent,
        Map<Long, List<CourseNode>> children,
        Map<Long, Long> quizByModule) {
      int sequence = 0;
      for (CourseNode node : siblings) {
        sequence++;
        String place = parent == null ? String.valueOf(sequence) : parent + "." + sequence;
        String label =
            "CUSTOM".equals(node.getNumberMode())
                    && node.getCustomNumber() != null
                    && !node.getCustomNumber().isBlank()
                ? node.getCustomNumber().trim()
                : place;
        Long quizId = quizByModule.get(node.getId());
        if (quizId != null) {
          byNumber.put(label, quizId);
          byNumber.put(place, quizId);
        }
        number(children.getOrDefault(node.getId(), List.of()), place, children, quizByModule);
      }
    }

    Long resolve(String moduleNumber) {
      if ("final".equalsIgnoreCase(moduleNumber)) {
        return finalQuizId;
      }
      return byNumber.get(moduleNumber);
    }
  }
}