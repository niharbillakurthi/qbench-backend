package com.qbitforce.learning.search;

import com.qbitforce.learning.config.Time;
import com.qbitforce.learning.content.tiptap.PlainTextExtractor;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

@Service
public class SearchIndexService {

  private final SearchDocumentRepository documents;

  public SearchIndexService(SearchDocumentRepository documents) {
    this.documents = documents;
  }

  @Transactional
  public void upsert(String docType, Long refId, String title, String plainText, String href) {
    SearchDocument doc =
        documents.findByDocTypeAndRefId(docType, refId).orElseGet(SearchDocument::new);
    doc.setDocType(docType);
    doc.setRefId(refId);
    doc.setTitle(title == null ? "" : title);
    doc.setPlainText(plainText == null ? "" : plainText);
    doc.setHref(href == null ? "" : href);
    doc.setUpdatedAt(Time.now());
    documents.save(doc);
  }

  @Transactional
  public void remove(String docType, Long refId) {
    documents.deleteByDocTypeAndRefId(docType, refId);
  }

  @Transactional
  public void indexBlocks(
      String docType, Long refId, String title, List<Map<String, Object>> blocks, String href) {
    upsert(docType, refId, title, PlainTextExtractor.fromBlocks(blocks), href);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> search(String q) {
    String query = q == null ? "" : q.trim();
    if (query.length() < 2 || query.length() > 100) {
      throw new com.qbitforce.learning.config.ApiException(
          400, "Search query must be 2 to 100 characters", "VALIDATION");
    }
    List<SearchDocument> rows = documents.fullText(query);
    Map<String, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
    grouped.put("Courses", new java.util.ArrayList<>());
    grouped.put("Modules", new java.util.ArrayList<>());
    grouped.put("Pages", new java.util.ArrayList<>());
    grouped.put("Keywords", new java.util.ArrayList<>());
    for (SearchDocument row : rows) {
      String bucket =
          switch (row.getDocType()) {
            case "COURSE" -> "Courses";
            case "MODULE" -> "Modules";
            case "PAGE" -> "Pages";
            case "KEYWORD" -> "Keywords";
            default -> null;
          };
      if (bucket == null) {
        continue;
      }
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("type", row.getDocType());
      item.put("id", row.getRefId());
      item.put("title", row.getTitle());
      item.put("href", row.getHref());
      item.put("snippet", snippet(row.getPlainText(), query));
      grouped.get(bucket).add(item);
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("q", query);
    body.put("groups", grouped);
    return body;
  }

  static String snippet(String plain, String q) {
    String text = plain == null ? "" : plain.replaceAll("\\s+", " ").trim();
    if (text.isEmpty()) {
      return "";
    }
    String lower = text.toLowerCase(Locale.ROOT);
    String needle = q.toLowerCase(Locale.ROOT);
    int at = lower.indexOf(needle);
    int start = at < 0 ? 0 : Math.max(0, at - 40);
    int end = Math.min(text.length(), (at < 0 ? 0 : at) + needle.length() + 80);
    String slice = text.substring(start, end);
    if (start > 0) {
      slice = "…" + slice;
    }
    if (end < text.length()) {
      slice = slice + "…";
    }
    String escaped = HtmlUtils.htmlEscape(slice);
    if (at >= 0) {
      String safeNeedle = HtmlUtils.htmlEscape(q);
      return escaped.replaceAll("(?i)" + java.util.regex.Pattern.quote(safeNeedle), "<mark>$0</mark>");
    }
    return escaped;
  }
}
