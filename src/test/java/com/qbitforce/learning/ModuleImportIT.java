package com.qbitforce.learning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qbitforce.learning.content.CourseNodeRepository;
import com.qbitforce.learning.content.ModuleImportService;
import com.qbitforce.learning.content.ModuleNoteRepository;
import com.qbitforce.learning.qa.QaSupport;
import com.qbitforce.learning.quiz.QuizRepository;
import com.qbitforce.learning.users.RoleRepository;
import com.qbitforce.learning.users.User;
import com.qbitforce.learning.users.UserRepository;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ModuleImportIT {

  private static final String VIDEO = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired RoleRepository roles;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired CourseNodeRepository nodes;
  @Autowired ModuleNoteRepository notes;
  @Autowired QuizRepository quizzes;
  @Autowired ModuleImportService imports;

  private String adminToken;
  private User student;
  private String studentToken;
  private Long courseId;

  @BeforeEach
  void setUp() throws Exception {
    QaSupport.resetSuperAdmin(users, passwordEncoder, true);
    adminToken = QaSupport.tokenFor(mvc, json, QaSupport.superAdmin(users).getEmail());
    student =
        QaSupport.account(
            users, roles, passwordEncoder, "student-" + UUID.randomUUID() + "@example.com", "STUDENT");
    studentToken = QaSupport.tokenFor(mvc, json, student.getEmail());
    courseId = createCourse();
  }

  @Test
  void sampleImportAndReimportAndUpsert() throws Exception {
    byte[] file = sampleWorkbook();
    mvc.perform(
            multipart("/api/admin/courses/" + courseId + "/modules/import")
                .file(new MockMultipartFile("file", "modules.xlsx", null, file))
                .param("mode", "ADD_ONLY")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.created").value(12))
        .andExpect(jsonPath("$.skipped").value(0));

    assertEquals(12, nodes.countByCourseIdAndDeletedAtIsNull(courseId));
    long moduleQuizzes =
        quizzes.findByCourseIdOrderByIdAsc(courseId).stream()
            .filter(quiz -> quiz.getModuleId() != null)
            .count();
    assertEquals(3, moduleQuizzes);

    mvc.perform(
            multipart("/api/admin/courses/" + courseId + "/modules/import")
                .file(new MockMultipartFile("file", "modules.xlsx", null, file))
                .param("mode", "ADD_ONLY")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.created").value(0))
        .andExpect(jsonPath("$.skipped").value(12));

    byte[] updated = sampleWorkbookWithTitle("Module 1", "Module one renamed");
    mvc.perform(
            multipart("/api/admin/courses/" + courseId + "/modules/import")
                .file(new MockMultipartFile("file", "modules.xlsx", null, updated))
                .param("mode", "UPSERT")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.updated").value(1))
        .andExpect(jsonPath("$.skipped").value(11));

    var moduleOne =
        nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId).stream()
            .filter(node -> node.getParent() == null && node.getSortOrder() == 1)
            .findFirst()
            .orElseThrow();
    assertEquals("Module one renamed", moduleOne.getTitle());
    long lessonId =
        nodes.findByCourseIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(courseId).stream()
            .filter(node -> node.getParent() != null && node.getParent().getId().equals(moduleOne.getId()))
            .findFirst()
            .orElseThrow()
            .getId();
    byte[] contentBump =
        sampleWorkbookWithLessonNotes("1.1", "Updated lesson notes for version check.");
    mvc.perform(
            multipart("/api/admin/courses/" + courseId + "/modules/import")
                .file(new MockMultipartFile("file", "modules.xlsx", null, contentBump))
                .param("mode", "UPSERT")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.updated").value(1));
    String contentBody =
        mvc.perform(
                get("/api/admin/courses/" + courseId + "/modules/" + lessonId + "/content")
                    .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertTrue(contentBody.contains("Updated lesson notes for version check."));
  }

  @Test
  void dryRunErrorsAndImportValidOnly() throws Exception {
    byte[] bad = errorWorkbook();
    mvc.perform(
            multipart("/api/admin/courses/" + courseId + "/modules/import/dry-run")
                .file(new MockMultipartFile("file", "bad.xlsx", null, bad))
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canImport").value(false))
        .andExpect(jsonPath("$.summary.errorCount").isNumber());

    long before = nodes.countByCourseIdAndDeletedAtIsNull(courseId);
    byte[] mixed = mixedWorkbook();
    mvc.perform(
            multipart("/api/admin/courses/" + courseId + "/modules/import")
                .file(new MockMultipartFile("file", "mixed.xlsx", null, mixed))
                .param("importValidOnly", "false")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.created").value(0));
    assertEquals(before, nodes.countByCourseIdAndDeletedAtIsNull(courseId));

    mvc.perform(
            multipart("/api/admin/courses/" + courseId + "/modules/import")
                .file(new MockMultipartFile("file", "mixed.xlsx", null, mixed))
                .param("importValidOnly", "true")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.created").value(1));
  }

  @Test
  void rejectsBinaryRenamedXlsxTooManyRowsAndAcceptsCsvBom() throws Exception {
    byte[] exe = new byte[] {0x4D, 0x5A, 0x00, 0x01};
    mvc.perform(
            multipart("/api/admin/courses/" + courseId + "/modules/import/dry-run")
                .file(new MockMultipartFile("file", "fake.xlsx", null, exe))
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isBadRequest());

    byte[] huge = tooManyRowsWorkbook();
    mvc.perform(
            multipart("/api/admin/courses/" + courseId + "/modules/import/dry-run")
                .file(new MockMultipartFile("file", "many.xlsx", null, huge))
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isBadRequest());

    byte[] csv = csvWithBom(sampleCsvLine());
    mvc.perform(
            multipart("/api/admin/courses/" + courseId + "/modules/import/dry-run")
                .file(new MockMultipartFile("file", "one.csv", null, csv))
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.summary.newCount").value(1));
  }

  @Test
  void studentAndAnonymousCannotImport() throws Exception {
    byte[] file = sampleWorkbook();
    mvc.perform(
            multipart("/api/admin/courses/" + courseId + "/modules/import/dry-run")
                .file(new MockMultipartFile("file", "modules.xlsx", null, file)))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            multipart("/api/admin/courses/" + courseId + "/modules/import/dry-run")
                .file(new MockMultipartFile("file", "modules.xlsx", null, file))
                .header("Authorization", "Bearer " + studentToken))
        .andExpect(status().isForbidden());
  }

  @Test
  void writesDocsTemplate() throws Exception {
    byte[] bytes = imports.buildTemplate();
    Path out =
        Path.of(System.getProperty("user.dir"))
            .resolveSibling("docs")
            .resolve("modules-import-template.xlsx");
    if (Files.notExists(out.getParent())) {
      out = Path.of("..", "docs", "modules-import-template.xlsx");
    }
    Files.createDirectories(out.getParent());
    Files.write(out, bytes);
    assertTrue(Files.size(out) > 100);
  }

  private Long createCourse() throws Exception {
    String body =
        json.writeValueAsString(
            java.util.Map.of("title", "Import course " + UUID.randomUUID()));
    String response =
        mvc.perform(
                post("/api/admin/courses")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return json.readTree(response).get("id").asLong();
  }

  private byte[] sampleWorkbook() throws IOException {
    return sampleWorkbookWithTitle("Module 1", "Module 1");
  }

  private byte[] sampleWorkbookWithLessonNotes(String lessonNumber, String notes) throws IOException {
    List<String[]> rows = new ArrayList<>();
    for (int module = 1; module <= 3; module++) {
      rows.add(
          dataRow(
              String.valueOf(module),
              "",
              module,
              module == 1 ? "Module one renamed" : "Module " + module,
              "",
              ""));
      for (int lesson = 1; lesson <= 3; lesson++) {
        String id = module + "." + lesson;
        rows.add(
            dataRow(
                id,
                String.valueOf(module),
                lesson,
                "Lesson " + id,
                "VIDEO_URL",
                VIDEO,
                "",
                "",
                id.equals(lessonNumber) ? notes : ""));
      }
    }
    return toXlsx(rows);
  }

  private static String[] dataRow(
      String module,
      String parent,
      int sort,
      String title,
      String mediaType,
      String sourceUrl,
      String provider,
      String videoId,
      String notes) {
    String[] row = new String[ModuleImportService.HEADERS.size()];
    row[0] = module;
    row[1] = parent;
    row[2] = String.valueOf(sort);
    row[3] = "AUTO";
    row[5] = title;
    row[8] = "DRAFT";
    row[10] = mediaType;
    row[11] = provider;
    row[12] = sourceUrl;
    row[13] = videoId;
    row[16] = notes;
    return row;
  }

  private byte[] sampleWorkbookWithTitle(String moduleOneNumber, String moduleOneTitle)
      throws IOException {
    List<String[]> rows = new ArrayList<>();
    for (int module = 1; module <= 3; module++) {
      rows.add(
          dataRow(
              String.valueOf(module),
              "",
              module,
              module == 1 ? moduleOneTitle : "Module " + module,
              "",
              ""));
      for (int lesson = 1; lesson <= 3; lesson++) {
        rows.add(
            dataRow(
                module + "." + lesson,
                String.valueOf(module),
                lesson,
                "Lesson " + module + "." + lesson,
                "VIDEO_URL",
                VIDEO));
      }
    }
    return toXlsx(rows);
  }

  private byte[] errorWorkbook() throws IOException {
    List<String[]> rows = new ArrayList<>();
    rows.add(dataRow("1", "", 1, "", "", ""));
    rows.add(dataRow("1", "", 2, "Duplicate", "", ""));
    rows.add(dataRow("2", "9", 1, "Orphan", "", ""));
    rows.add(dataRow("3", "", 1, "Bad video", "VIDEO_URL", "https://evil.test/video.mp4"));
    rows.add(
        dataRow(
            "4",
            "",
            1,
            "Mismatch id",
            "VIDEO_URL",
            VIDEO,
            "YOUTUBE",
            "wrong-id"));
    return toXlsx(rows);
  }

  private byte[] mixedWorkbook() throws IOException {
    List<String[]> rows = new ArrayList<>();
    rows.add(dataRow("1", "", 1, "Good module", "", ""));
    rows.add(dataRow("2", "", 1, "", "", ""));
    return toXlsx(rows);
  }

  private byte[] tooManyRowsWorkbook() throws IOException {
    List<String[]> rows = new ArrayList<>();
    for (int i = 1; i <= 501; i++) {
      rows.add(dataRow(String.valueOf(i), "", 1, "Row " + i, "", ""));
    }
    return toXlsx(rows);
  }

  private static String sampleCsvLine() {
    return String.join(
            ",",
            ModuleImportService.HEADERS)
        + "\n"
        + "1,,1,AUTO,,CSV module,,DRAFT,,,,,,,,\n";
  }

  private static byte[] csvWithBom(String text) {
    byte[] body = text.getBytes(StandardCharsets.UTF_8);
    byte[] out = new byte[3 + body.length];
    out[0] = (byte) 0xEF;
    out[1] = (byte) 0xBB;
    out[2] = (byte) 0xBF;
    System.arraycopy(body, 0, out, 3, body.length);
    return out;
  }

  private static String[] dataRow(
      String module,
      String parent,
      int sort,
      String title,
      String mediaType,
      String sourceUrl) {
    return dataRow(module, parent, sort, title, mediaType, sourceUrl, "", "", "");
  }

  private static String[] dataRow(
      String module,
      String parent,
      int sort,
      String title,
      String mediaType,
      String sourceUrl,
      String provider,
      String videoId) {
    return dataRow(module, parent, sort, title, mediaType, sourceUrl, provider, videoId, "");
  }

  private static byte[] toXlsx(List<String[]> rows) throws IOException {
    try (XSSFWorkbook workbook = new XSSFWorkbook()) {
      Sheet sheet = workbook.createSheet("Modules");
      Row header = sheet.createRow(0);
      for (int i = 0; i < ModuleImportService.HEADERS.size(); i++) {
        header.createCell(i).setCellValue(ModuleImportService.HEADERS.get(i));
      }
      for (int r = 0; r < rows.size(); r++) {
        Row row = sheet.createRow(r + 1);
        String[] data = rows.get(r);
        for (int c = 0; c < data.length; c++) {
          if (data[c] != null) {
            row.createCell(c).setCellValue(data[c]);
          }
        }
      }
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      workbook.write(out);
      return out.toByteArray();
    }
  }
}