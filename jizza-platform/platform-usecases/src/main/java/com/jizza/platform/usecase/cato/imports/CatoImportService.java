package com.jizza.platform.usecase.cato.imports;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.cato.CatoRecords;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.structure.SlotWriteResult;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.records.CatoField;
import com.jizza.platform.usecase.cato.records.CatoRecordsUseCase;
import com.jizza.platform.usecase.cato.records.CatoTable;
import com.jizza.platform.usecase.cato.structure.CatoWriter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Imports into the Work record (spec 6): a file is read into rows the user reviews (keep or skip,
 * edit); only on Save do the kept rows enter the record, through the same matching rules as chat,
 * so importing the same file again adds nothing. The file itself is not kept.
 */
@Service
public class CatoImportService {

  public static final int MAX_BYTES = 10 * 1024 * 1024;
  static final Set<String> KINDS = Set.of("linkedin", "cv_file", "json_resume");
  /** The order rows are saved in: the profile, then jobs oldest first, then the rest. */
  static final List<CatoTable> ORDER = List.of(CatoTable.PROFILE, CatoTable.POSITION, CatoTable.EDUCATION,
      CatoTable.SKILL, CatoTable.CERTIFICATION, CatoTable.PROJECT, CatoTable.ACHIEVEMENT, CatoTable.CONTACT);

  private final CatoRecordsUseCase records;
  private final CatoRecords store;
  private final CatoWriter writer;
  private final CvFileReader cvReader;
  private final AuditLog audit;

  public CatoImportService(CatoRecordsUseCase records, CatoRecords store, CatoWriter writer, CvFileReader cvReader,
                           AuditLog audit) {
    this.records = records;
    this.store = store;
    this.writer = writer;
    this.cvReader = cvReader;
    this.audit = audit;
  }

  /** Reads a file into an import waiting for review. */
  @Transactional
  public ObjectNode upload(UUID user, String kind, String filename, String contentType, byte[] bytes, boolean connections) {
    if (!records.enabled()) throw new NotFoundException("Work record", "professional");
    if (!KINDS.contains(kind)) throw new ValidationException("Choose LinkedIn export, CV file or JSON Resume.");
    if (bytes == null || bytes.length == 0) throw new ValidationException("The file is empty.");
    if (bytes.length > MAX_BYTES) throw new ValidationException("Files can be at most 10 MB.");
    LinkedInExport.Read read = switch (kind) {
      case "linkedin" -> LinkedInExport.read(bytes, connections);
      case "json_resume" -> JsonResume.read(bytes);
      default -> cvReader.read(user, contentType, bytes);
    };
    List<String> notes = new ArrayList<>(read.notes());
    ArrayNode rows = Json.mapper().createArrayNode();
    ObjectNode profile = Json.obj();
    int n = 0;
    for (ImportRow r : read.rows()) {
      ObjectNode clean = tidy(r.table(), r.values(), notes);
      if (clean.isEmpty()) continue;
      if (r.table() == CatoTable.PROFILE) {
        clean.fields().forEachRemaining(e -> { if (!profile.has(e.getKey())) profile.set(e.getKey(), e.getValue()); });
        continue;
      }
      if (missingNeeded(r.table(), clean)) continue;
      rows.add(row("r" + (++n), r.table(), clean));
    }
    if (!profile.isEmpty()) rows.insert(0, row("r0", CatoTable.PROFILE, profile));
    markInRecord(user, rows);
    ObjectNode v = Json.obj().put("kind", kind).put("status", "review")
        .put("rows", rows.toString()).put("notes", Json.mapper().valueToTree(notes).toString());
    if (filename != null) v.put("filename", filename.length() > 200 ? filename.substring(0, 200) : filename);
    ObjectNode saved = store.insert("cato_import", user, v);
    audit.record(user, ActorType.USER, user, "cato.import.read", saved.path("id").asText(), null);
    return saved;
  }

  @Transactional(readOnly = true)
  public ObjectNode get(UUID user, UUID id) {
    return store.get("cato_import", user, id).orElseThrow(() -> new NotFoundException("Import", id));
  }

  /** Recent imports, newest first. */
  @Transactional(readOnly = true)
  public List<ObjectNode> list(UUID user) {
    List<ObjectNode> all = new ArrayList<>(store.list("cato_import", user, Map.of()));
    all.sort(Comparator.comparing((ObjectNode r) -> r.path("createdAt").asText()).reversed());
    all.forEach(r -> r.put("rowCount", r.path("rows").size()).remove("rows"));
    return all.subList(0, Math.min(20, all.size()));
  }

  /** Keeps or skips one row, or changes its values (checked like a form). */
  @Transactional
  public ObjectNode updateRow(UUID user, UUID id, String key, JsonNode body) {
    ObjectNode imp = open(user, id);
    ArrayNode rows = (ArrayNode) imp.path("rows").deepCopy();
    ObjectNode row = null;
    for (JsonNode r : rows) if (key.equals(r.path("key").asText())) row = (ObjectNode) r;
    if (row == null) throw new NotFoundException("Import row", key);
    if (body.has("keep")) row.put("keep", body.path("keep").asBoolean());
    if (body.path("values").isObject()) {
      CatoTable t = CatoWriter.bySlotName(row.path("kind").asText()).orElseThrow();
      ObjectNode merged = ((ObjectNode) row.get("values")).deepCopy();
      body.get("values").fields().forEachRemaining(e -> merged.set(e.getKey(), e.getValue()));
      ObjectNode clean = CatoRecordsUseCase.clean(t, merged, false);
      clean.properties().removeIf(e -> e.getValue().isNull() || (e.getValue().isArray() && e.getValue().isEmpty()));
      if (missingNeeded(t, clean)) throw new ValidationException(t.noun + " needs its required fields.");
      row.set("values", clean);
      row.put("label", CatoWriter.summary(t, clean));
    }
    return store.update("cato_import", user, id, Json.obj().put("rows", rows.toString())).orElseThrow();
  }

  /** Saves the kept rows into the record with the record's own matching rules. */
  @Transactional
  public ObjectNode save(UUID user, UUID id) {
    ObjectNode imp = open(user, id);
    int saved = 0;
    int updated = 0;
    int same = 0;
    int skipped = 0;
    ArrayNode problems = Json.mapper().createArrayNode();
    List<JsonNode> kept = new ArrayList<>();
    for (JsonNode r : imp.path("rows")) {
      if (r.path("keep").asBoolean(true)) kept.add(r);
      else skipped++;
    }
    kept.sort(Comparator.comparingInt((JsonNode r) -> ORDER.indexOf(CatoWriter.bySlotName(r.path("kind").asText()).orElseThrow()))
        .thenComparing(r -> r.path("values").path("startMonth").asText("")));
    String ref = "import:" + id;
    for (JsonNode r : kept) {
      CatoTable t = CatoWriter.bySlotName(r.path("kind").asText()).orElseThrow();
      SlotWriteResult res;
      try {
        res = writer.saveImported(user, t, ((ObjectNode) r.path("values")).deepCopy(), ref);
      } catch (ValidationException bad) {
        problems.add(r.path("label").asText() + ": " + bad.getMessage());
        continue;
      }
      switch (res.status()) {
        case SAVED -> saved++;
        case UPDATED -> updated++;
        case DUPLICATE -> same++;
        default -> problems.add(r.path("label").asText() + ": " + (res.reason() == null ? "not saved" : res.reason()));
      }
    }
    ObjectNode result = Json.obj().put("saved", saved).put("updated", updated).put("same", same).put("skipped", skipped);
    result.set("problems", problems);
    audit.record(user, ActorType.USER, user, "cato.import.saved", id.toString(), null);
    return store.update("cato_import", user, id, Json.obj().put("status", "saved").put("result", result.toString())).orElseThrow();
  }

  @Transactional
  public ObjectNode discard(UUID user, UUID id) {
    open(user, id);
    return store.update("cato_import", user, id, Json.obj().put("status", "discarded").put("rows", "[]")).orElseThrow();
  }

  /** The record as a JSON Resume (spec 6.3). */
  @Transactional(readOnly = true)
  public ObjectNode jsonResume(UUID user) {
    if (!records.enabled()) throw new NotFoundException("Work record", "professional");
    Map<CatoTable, List<ObjectNode>> rec = new EnumMap<>(CatoTable.class);
    for (CatoTable t : List.of(CatoTable.POSITION, CatoTable.EDUCATION, CatoTable.SKILL, CatoTable.CERTIFICATION,
        CatoTable.PROJECT, CatoTable.ACHIEVEMENT)) {
      rec.put(t, records.list(user, t));
    }
    rec.put(CatoTable.PROFILE, List.of(records.profile(user)));
    return JsonResume.write(rec);
  }

  /** Every Work table as stored, for the user's own copy. */
  @Transactional(readOnly = true)
  public ObjectNode fullExport(UUID user) {
    if (!records.enabled()) throw new NotFoundException("Work record", "professional");
    ObjectNode out = Json.obj().put("exportedAt", java.time.Instant.now().toString());
    for (String table : store.tables()) {
      if (table.equals("cato_import")) continue;
      ArrayNode rows = out.putArray(table);
      store.list(table, user, Map.of()).forEach(r -> { r.remove("userId"); rows.add(r); });
    }
    return out;
  }

  // ── Helpers ─────────────────────────────────────────────────────────────────

  private ObjectNode open(UUID user, UUID id) {
    ObjectNode imp = get(user, id);
    if (!"review".equals(imp.path("status").asText())) throw new ValidationException("This import was already " + imp.path("status").asText() + ".");
    return imp;
  }

  private static ObjectNode row(String key, CatoTable t, ObjectNode values) {
    ObjectNode r = Json.obj().put("key", key).put("kind", CatoWriter.slotName(t)).put("label", CatoWriter.summary(t, values))
        .put("keep", true);
    r.set("values", values);
    return r;
  }

  /** Field by field: a value that does not pass is left out and said so. */
  static ObjectNode tidy(CatoTable t, ObjectNode values, List<String> notes) {
    ObjectNode out = Json.obj();
    values.fields().forEachRemaining(e -> {
      CatoField f = t.fields.get(e.getKey());
      if (f == null || f.type() == CatoField.Type.REF) return;
      try {
        JsonNode v = f.clean(e.getValue());
        if (!v.isNull() && !(v.isArray() && v.isEmpty())) out.set(f.name(), v);
      } catch (ValidationException bad) {
        if (notes.size() < 50) notes.add(t.noun + ": " + bad.getMessage());
      }
    });
    return out;
  }

  private static boolean missingNeeded(CatoTable t, ObjectNode v) {
    for (CatoField f : t.fields.values()) if (f.required() && f.type() != CatoField.Type.REF && !v.has(f.name())) return true;
    return false;
  }

  /** Marks rows the record already holds, so the review can say so (saving checks again). */
  private void markInRecord(UUID user, ArrayNode rows) {
    Map<CatoTable, List<ObjectNode>> cache = new EnumMap<>(CatoTable.class);
    for (JsonNode r : rows) {
      CatoTable t = CatoWriter.bySlotName(r.path("kind").asText()).orElseThrow();
      if (t == CatoTable.PROFILE) continue;
      List<ObjectNode> have = cache.computeIfAbsent(t, k -> store.list(k.table, user, Map.of()));
      JsonNode v = r.path("values");
      boolean in = have.stream().anyMatch(h -> switch (t) {
        case POSITION -> CatoWriter.sameCompany(h.path("employer").asText(), v.path("employer").asText())
            && Objects.equals(h.path("startMonth").asText(null), v.path("startMonth").asText(null));
        case SKILL -> h.path("normalizedName").asText().equals(CatoRecordsUseCase.normalize(v.path("name").asText()));
        case EDUCATION -> same(h, v, "institute");
        case CERTIFICATION, PROJECT -> same(h, v, "name");
        case ACHIEVEMENT -> same(h, v, "title");
        case CONTACT -> same(h, v, "name") && same(h, v, "company");
        default -> false;
      });
      ((ObjectNode) r).put("inRecord", in);
    }
  }

  private static boolean same(JsonNode a, JsonNode b, String f) {
    return a.path(f).asText("").strip().toLowerCase(Locale.ROOT).equals(b.path(f).asText("").strip().toLowerCase(Locale.ROOT));
  }
}
