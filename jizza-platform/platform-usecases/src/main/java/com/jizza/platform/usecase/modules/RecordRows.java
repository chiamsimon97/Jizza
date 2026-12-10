package com.jizza.platform.usecase.modules;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.modules.ModuleStore;
import com.jizza.engine.api.modules.ModuleStore.Module;
import com.jizza.engine.api.modules.ModuleStore.RecordType;
import com.jizza.engine.api.modules.ModuleStore.Row;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.util.Hashing;
import com.jizza.engine.api.util.Json;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Record types (what a row of data is) and the rows Jizza keeps for those that come from no tool.
 * A record type is how Jizza understands a page's data: its fields, their kinds and units, the
 * fields that make a row unique, and shared tags such as {@code instrument.symbol}.
 */
@Service
public class RecordRows {

  /** Every row Jizza keeps carries its id under this name, so a button can update or delete it. */
  public static final String ID = "_id";

  public static final Set<String> KINDS = Set.of("text", "longtext", "number", "money", "percent", "date",
      "datetime", "boolean", "choice", "email", "phone", "url", "person", "reference", "file", "location", "list",
      "object", "empty");

  public static final Set<String> CLASSIFICATIONS = Set.of("PUBLIC", "INTERNAL", "CONFIDENTIAL", "RESTRICTED");

  public record TypeView(UUID id, UUID agentId, String agentName, String name, String description, JsonNode fields,
                         JsonNode keyFields, JsonNode tags, String classification, JsonNode source,
                         boolean storesRows, int rows, Instant updatedAt) {}

  public record SaveType(UUID agentId, String name, String description, JsonNode fields, JsonNode keyFields,
                         JsonNode tags, String classification, JsonNode source, Boolean storesRows) {}

  private final ModuleStore store;
  private final AgentDirectory agents;
  private final AuditLog audit;

  public RecordRows(ModuleStore store, AgentDirectory agents, AuditLog audit) {
    this.store = store;
    this.agents = agents;
    this.audit = audit;
  }

  // ── Record types ────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public List<TypeView> types(UUID userId) {
    return store.recordTypes(userId).stream().map(this::view).toList();
  }

  @Transactional(readOnly = true)
  public TypeView type(UUID userId, UUID id) {
    return view(owned(userId, id));
  }

  @Transactional
  public TypeView save(UUID userId, UUID id, SaveType in) {
    RecordType before = id == null ? null : owned(userId, id);
    if (in.agentId() != null && agents.byId(in.agentId()).filter(a -> userId.equals(a.userId())).isEmpty()) {
      throw new ValidationException("That agent is not one of yours");
    }
    String name = in.name() == null || in.name().isBlank() ? (before == null ? null : before.name()) : in.name().strip();
    if (name == null) throw new ValidationException("Give the record type a name, such as Holding or Lead");
    if (name.length() > 80) name = name.substring(0, 80);
    ArrayNode fields = fields(in.fields() != null ? in.fields() : before == null ? null : before.fields());
    ArrayNode keys = Json.mapper().createArrayNode();
    JsonNode keySrc = in.keyFields() != null ? in.keyFields() : before == null ? null : before.keyFields();
    if (keySrc != null) for (JsonNode k : keySrc) {
      if (names(fields).contains(k.asText())) keys.add(k.asText());
    }
    ArrayNode tags = Json.mapper().createArrayNode();
    JsonNode tagSrc = in.tags() != null ? in.tags() : before == null ? null : before.tags();
    if (tagSrc != null) for (JsonNode t : tagSrc) if (t.isTextual() && t.asText().length() <= 60) tags.add(t.asText());
    String cls = in.classification() == null ? (before == null ? "INTERNAL" : before.classification())
        : in.classification().toUpperCase(Locale.ROOT);
    if (!CLASSIFICATIONS.contains(cls)) throw new ValidationException("Classification is one of " + CLASSIFICATIONS);
    String description = in.description() != null ? clip(in.description(), 500) : before == null ? null : before.description();
    JsonNode source = in.source() != null ? in.source() : before == null ? null : before.source();
    // A type with no tool behind it is one Jizza keeps the rows for (decision D5).
    boolean stores = in.storesRows() != null ? in.storesRows()
        : before != null ? before.storesRows() : source == null || source.isNull() || source.isMissingNode();
    RecordType saved = store.saveRecordType(id, userId, in.agentId() != null ? in.agentId() : before == null ? null : before.agentId(),
        name, description, fields, keys, tags, cls, source, stores);
    audit.record(userId, ActorType.USER, userId, before == null ? "record_type.created" : "record_type.updated",
        saved.id().toString(), Json.obj().put("name", name));
    return view(saved);
  }

  @Transactional
  public void delete(UUID userId, UUID id) {
    owned(userId, id);
    store.deleteRecordType(id);
    audit.record(userId, ActorType.USER, userId, "record_type.deleted", id.toString(), Json.obj());
  }

  /** The fields of a record type, checked: a name, a label and a known kind each. */
  static ArrayNode fields(JsonNode in) {
    ArrayNode out = Json.mapper().createArrayNode();
    if (in == null) return out;
    if (!in.isArray()) throw new ValidationException("'fields' must be a list");
    if (in.size() > 80) throw new ValidationException("A record type holds 80 fields at most");
    List<String> seen = new ArrayList<>();
    for (JsonNode f : in) {
      String name = f.path("name").asText("").strip();
      if (name.isEmpty() || name.length() > 120 || name.equals(ID)) continue;
      if (seen.contains(name)) throw new ValidationException("Two fields are both called '" + name + "'");
      seen.add(name);
      ObjectNode o = out.addObject();
      o.put("name", name);
      o.put("label", clip(f.path("label").asText(RecordShapes.label(name)), 60));
      String kind = f.path("kind").asText("text");
      o.put("kind", KINDS.contains(kind) ? kind : "text");
      if (f.has("required")) o.put("required", f.path("required").asBoolean(false));
      if (f.hasNonNull("unit")) o.put("unit", clip(f.path("unit").asText(), 20));
      if (f.hasNonNull("currency")) o.put("currency", clip(f.path("currency").asText(), 3));
      if (f.hasNonNull("meaning")) o.put("meaning", clip(f.path("meaning").asText(), 200));
      if (f.hasNonNull("format")) o.put("format", clip(f.path("format").asText(), 20));
      if (f.path("options").isArray()) {
        ArrayNode opts = o.putArray("options");
        int n = 0;
        for (JsonNode x : f.path("options")) if (x.isValueNode() && n++ < 100) opts.add(clip(x.asText(), 60));
      }
      if (f.path("tags").isArray()) {
        ArrayNode t = o.putArray("tags");
        for (JsonNode x : f.path("tags")) if (x.isTextual()) t.add(clip(x.asText(), 60));
      }
    }
    return out;
  }

  // ── Rows ────────────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public ArrayNode listAsJson(UUID ownerId, UUID typeId) {
    RecordType t = owned(ownerId, typeId);
    ArrayNode out = Json.mapper().createArrayNode();
    if (!t.storesRows()) return out;
    for (Row r : store.rows(typeId, RecordShapes.MAX_ROWS)) out.add(withId(r));
    return out;
  }

  @Transactional
  public JsonNode add(UUID userId, UUID typeId, JsonNode data) {
    RecordType t = owned(userId, typeId);
    return withId(insert(userId, t, data));
  }

  @Transactional
  public JsonNode update(UUID userId, UUID typeId, UUID rowId, JsonNode data) {
    RecordType t = owned(userId, typeId);
    return withId(change(t, rowId, data));
  }

  @Transactional
  public void deleteRow(UUID userId, UUID typeId, UUID rowId) {
    owned(userId, typeId);
    if (!store.deleteRow(typeId, rowId)) throw new NotFoundException("Row", rowId);
  }

  /** A page's button on a record type of the module's owner; the viewer is who pressed it. */
  @Transactional
  JsonNode apply(UUID viewer, Module module, UUID typeId, String op, JsonNode sent, JsonNode row) {
    RecordType t = owned(module.userId(), typeId);
    if (!t.storesRows()) throw new ValidationException("Jizza does not keep rows for " + t.name());
    UUID rowId = null;
    String raw = sent.path(ID).asText(row == null ? "" : row.path(ID).asText(""));
    if (!raw.isBlank()) {
      try {
        rowId = UUID.fromString(raw);
      } catch (IllegalArgumentException e) {
        throw new ValidationException("That row can't be found");
      }
    }
    ObjectNode data = sent.deepCopy() instanceof ObjectNode o ? o : Json.obj();
    data.remove(ID);
    switch (op) {
      case "delete":
        if (rowId == null || !store.deleteRow(typeId, rowId)) throw new NotFoundException("Row", raw);
        return Json.obj().put(ID, rowId.toString());
      case "update":
        if (rowId == null) throw new ValidationException("Pick the row to change");
        return withId(change(t, rowId, data));
      default:
        return withId(insert(module.userId(), t, data));
    }
  }

  private Row insert(UUID userId, RecordType t, JsonNode data) {
    if (!t.storesRows()) throw new ValidationException("Jizza does not keep rows for " + t.name());
    if (store.countRows(t.id()) >= 20000) throw new ValidationException(t.name() + " holds 20,000 rows at most");
    ObjectNode clean = coerce(t, data, true);
    String key = keyHash(t, clean);
    if (key != null && store.rowByKey(t.id(), key).isPresent()) {
      Row existing = store.rowByKey(t.id(), key).get();
      ObjectNode merged = existing.data().deepCopy() instanceof ObjectNode o ? o : Json.obj();
      merged.setAll(clean);
      return store.updateRow(existing.id(), merged, key);
    }
    return store.insertRow(t.id(), userId, clean, key);
  }

  private Row change(RecordType t, UUID rowId, JsonNode data) {
    Row r = store.row(t.id(), rowId).orElseThrow(() -> new NotFoundException("Row", rowId));
    ObjectNode merged = r.data().deepCopy() instanceof ObjectNode o ? o : Json.obj();
    merged.setAll(coerce(t, data, false));
    return store.updateRow(rowId, merged, keyHash(t, merged));
  }

  /** Keeps only the type's fields, each turned into its kind. */
  static ObjectNode coerce(RecordType t, JsonNode data, boolean requireAll) {
    if (data == null || !data.isObject()) throw new ValidationException("A row must be an object");
    ObjectNode out = Json.obj();
    for (JsonNode f : t.fields()) {
      String name = f.path("name").asText();
      JsonNode v = data.get(name);
      boolean empty = v == null || v.isNull() || v.isTextual() && v.asText().isBlank();
      if (empty) {
        if (requireAll && f.path("required").asBoolean(false)) throw new ValidationException(f.path("label").asText(name) + " is needed");
        continue;
      }
      String kind = f.path("kind").asText("text");
      switch (kind) {
        case "number", "money", "percent" -> {
          try {
            out.put(name, new BigDecimal(v.asText().replace(",", "").replace("₹", "").replace("%", "").strip()));
          } catch (NumberFormatException e) {
            throw new ValidationException(f.path("label").asText(name) + " must be a number");
          }
        }
        case "boolean" -> out.put(name, v.isBoolean() ? v.asBoolean() : Set.of("true", "yes", "1", "on").contains(v.asText().toLowerCase(Locale.ROOT)));
        case "choice" -> {
          String s = v.asText();
          JsonNode opts = f.path("options");
          if (opts.isArray() && !opts.isEmpty()) {
            boolean ok = false;
            for (JsonNode o : opts) if (o.asText().equals(s)) ok = true;
            if (!ok) throw new ValidationException(f.path("label").asText(name) + " must be one of " + Json.write(opts));
          }
          out.put(name, s);
        }
        case "list", "object" -> out.set(name, v);
        default -> out.put(name, clip(v.asText(), 5000));
      }
    }
    return out;
  }

  private static String keyHash(RecordType t, JsonNode data) {
    if (t.keyFields() == null || t.keyFields().isEmpty()) return null;
    StringBuilder sb = new StringBuilder();
    for (JsonNode k : t.keyFields()) {
      JsonNode v = data.get(k.asText());
      if (v == null || v.isNull()) return null;
      sb.append(v.asText().toLowerCase(Locale.ROOT).strip()).append('\u0001');
    }
    return Hashing.sha256Hex(sb.toString());
  }

  private static ObjectNode withId(Row r) {
    ObjectNode o = Json.obj();
    o.put(ID, r.id().toString());
    if (r.data() != null) r.data().properties().forEach(e -> o.set(e.getKey(), e.getValue()));
    return o;
  }

  RecordType owned(UUID userId, UUID id) {
    RecordType t = store.recordType(id).orElseThrow(() -> new NotFoundException("Record type", id));
    if (!t.userId().equals(userId)) throw new NotFoundException("Record type", id);
    return t;
  }

  private TypeView view(RecordType t) {
    String agentName = t.agentId() == null ? null : agents.byId(t.agentId()).map(a -> a.name()).orElse(null);
    return new TypeView(t.id(), t.agentId(), agentName, t.name(), t.description(), t.fields(), t.keyFields(), t.tags(),
        t.classification(), t.source(), t.storesRows(), t.storesRows() ? store.countRows(t.id()) : 0, t.updatedAt());
  }

  private static List<String> names(JsonNode fields) {
    List<String> out = new ArrayList<>();
    fields.forEach(f -> out.add(f.path("name").asText()));
    return out;
  }

  private static String clip(String s, int max) {
    return s == null ? null : s.length() > max ? s.substring(0, max) : s;
  }
}
