package com.jizza.platform.usecase.cato.jobs;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.cato.CatoRecords;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.finance.StatementFiles;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.records.CatoRecordsUseCase;
import com.jizza.platform.usecase.cato.records.CatoTable;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Work documents (offer letters, relieving letters, certificates, CVs): the file goes to the user's
 * encrypted files, the row keeps its title, kind and links. Removing the row removes the file.
 */
@Service
public class CatoDocumentUseCase {

  /** Largest file Cato keeps. */
  public static final int MAX_BYTES = 10 * 1024 * 1024;
  static final Set<String> TYPES = Set.of("application/pdf", "image/png", "image/jpeg",
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document");

  private final CatoRecordsUseCase records;
  private final CatoRecords store;
  private final StatementFiles files;
  private final AuditLog audit;

  public CatoDocumentUseCase(CatoRecordsUseCase records, CatoRecords store, StatementFiles files, AuditLog audit) {
    this.records = records;
    this.store = store;
    this.files = files;
    this.audit = audit;
  }

  public record Download(String filename, String contentType, byte[] bytes) {}

  /**
   * Keeps an uploaded file with its details.
   *
   * @param details title, kind, onDate, applicationId, positionId, certificationId, notes
   */
  @Transactional
  public ObjectNode upload(UUID user, String filename, String contentType, byte[] bytes, ObjectNode details) {
    if (!records.enabled()) throw new NotFoundException("Work record", "professional");
    if (bytes == null || bytes.length == 0) throw new ValidationException("The file is empty.");
    if (bytes.length > MAX_BYTES) throw new ValidationException("Files can be at most 10 MB.");
    // The declared type must be one we take, and the type kept is what the bytes say.
    String declared = contentType == null ? "" : contentType.toLowerCase(java.util.Locale.ROOT).split(";")[0].strip();
    String type = sniff(bytes);
    if (!TYPES.contains(declared) || type == null || !TYPES.contains(type)) {
      throw new ValidationException("Upload a PDF, PNG, JPEG or Word (.docx) file.");
    }
    if (details == null) details = Json.obj();
    if (!details.hasNonNull("title") || details.path("title").asText().isBlank()) {
      details.put("title", filename == null || filename.isBlank() ? "Document" : filename);
    }
    ObjectNode values = CatoRecordsUseCase.clean(CatoTable.DOCUMENT, details, true);
    records.checkRefs(user, values, null);
    UUID fileId = files.store(user, filename == null ? "document" : filename, type, bytes);
    values.put("fileId", fileId.toString()).put("contentType", type).put("sizeBytes", bytes.length)
        .put("source", "manual");
    ObjectNode row = store.insert(CatoTable.DOCUMENT.table, user, CatoRecordsUseCase.storable(values));
    audit.record(user, ActorType.USER, user, "cato.document.added", row.path("id").asText(), null);
    return row;
  }

  @Transactional(readOnly = true)
  public Download file(UUID user, UUID id) {
    ObjectNode row = records.get(user, CatoTable.DOCUMENT, id);
    byte[] bytes = files.read(user, UUID.fromString(row.path("fileId").asText()))
        .orElseThrow(() -> new NotFoundException("Document file", id));
    String ext = switch (row.path("contentType").asText()) {
      case "application/pdf" -> ".pdf";
      case "image/png" -> ".png";
      case "image/jpeg" -> ".jpg";
      default -> ".docx";
    };
    String name = row.path("title").asText("document").replaceAll("[^A-Za-z0-9 ._-]", "").strip();
    return new Download((name.isEmpty() ? "document" : name) + ext, row.path("contentType").asText(), bytes);
  }

  /** The type the first bytes say (PDF, PNG, JPEG, or a ZIP that holds a Word document), or null. */
  static String sniff(byte[] b) {
    if (b.length >= 4 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F') return "application/pdf";
    if (b.length >= 3 && (b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xD8 && (b[2] & 0xff) == 0xFF) return "image/jpeg";
    if (b.length >= 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
    if (b.length >= 4 && b[0] == 'P' && b[1] == 'K' && b[2] == 3 && b[3] == 4 && holdsWordDocument(b)) {
      return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    }
    return null;
  }

  private static boolean holdsWordDocument(byte[] zip) {
    try (var in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
      java.util.zip.ZipEntry e;
      int n = 0;
      while ((e = in.getNextEntry()) != null && n++ < 200) {
        if (e.getName().equals("word/document.xml")) return true;
      }
    } catch (java.io.IOException e) {
      return false;
    }
    return false;
  }

  /** Removes the row and its stored file. */
  @Transactional
  public void delete(UUID user, UUID id) {
    ObjectNode row = records.get(user, CatoTable.DOCUMENT, id);
    store.delete(CatoTable.DOCUMENT.table, user, id);
    files.delete(user, UUID.fromString(row.path("fileId").asText()));
    audit.record(user, ActorType.USER, user, "cato.document.removed", id.toString(), null);
  }

  /** Documents linked to one application, job or certification. */
  @Transactional(readOnly = true)
  public java.util.List<ObjectNode> linkedTo(UUID user, String field, UUID id) {
    return store.list(CatoTable.DOCUMENT.table, user, Map.of(field, id));
  }
}
