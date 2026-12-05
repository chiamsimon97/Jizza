package com.jizza.platform.usecase.cato.records;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.cato.CatoRecords;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads and writes Cato's Work record for its owner (spec 4.3). Every value is checked against the
 * table's {@link CatoField}s; a field that is not listed cannot be written. The audit log records
 * what changed, never a value. Nothing here runs while {@code jizza.professional.enabled} is off.
 */
@Service
public class CatoRecordsUseCase {

  public static final Set<String> SOURCES = Set.of("manual", "chat", "import", "review");

  /** Fields whose column has a default and can't hold null: a null sent for them is ignored. */
  private static final Set<String> KEEP_DEFAULT = Set.of("employmentType", "skillGroup", "kind", "currency",
      "status", "top", "personal", "targetLevel", "onDate", "relation", "channel", "stage");

  /** REF fields and the table their id must name. */
  private static final Map<String, CatoTable> REFS = Map.of(
      "positionId", CatoTable.POSITION, "parentPositionId", CatoTable.POSITION,
      "projectId", CatoTable.PROJECT, "goalId", CatoTable.GOAL, "applicationId", CatoTable.APPLICATION,
      "cvVersionId", CatoTable.CV_VERSION, "referrerContactId", CatoTable.CONTACT, "contactId", CatoTable.CONTACT,
      "certificationId", CatoTable.CERTIFICATION, "meetingId", CatoTable.MEETING);

  /** Rows of one kind an account may hold. */
  public static final int MAX_ROWS = 500;

  private final CatoRecords records;
  private final AuditLog audit;
  private final boolean enabled;

  public CatoRecordsUseCase(CatoRecords records, AuditLog audit,
                            @Value("${jizza.professional.enabled:false}") boolean enabled) {
    this.records = records;
    this.audit = audit;
    this.enabled = enabled;
  }

  public boolean enabled() {
    return enabled;
  }

  private void requireOn() {
    if (!enabled) throw new NotFoundException("Work record", "professional");
  }

  // ── Reads ───────────────────────────────────────────────────────────────────

  /** The owner's rows: jobs newest first, the rest oldest first. */
  @Transactional(readOnly = true)
  public List<ObjectNode> list(UUID user, CatoTable t) {
    requireOn();
    List<ObjectNode> rows = new ArrayList<>(records.list(t.table, user, Map.of()));
    if (t == CatoTable.POSITION) rows.sort(NEWEST_JOB_FIRST);
    if (t == CatoTable.MEETING) rows.sort(Comparator.comparing((ObjectNode r) ->
        java.time.OffsetDateTime.parse(r.path("startsAt").asText()).toInstant()).reversed());
    if (t == CatoTable.SKILL) {
      rows.sort(Comparator.comparing((ObjectNode r) -> !r.path("top").asBoolean())
          .thenComparing(r -> r.path("normalizedName").asText()));
    }
    return rows;
  }

  /** Open jobs first, then by start month, newest first. */
  public static final Comparator<ObjectNode> NEWEST_JOB_FIRST = Comparator
      .comparing((ObjectNode r) -> r.hasNonNull("endMonth"))
      .thenComparing((ObjectNode r) -> r.path("startMonth").asText(""), Comparator.reverseOrder());

  @Transactional(readOnly = true)
  public ObjectNode get(UUID user, CatoTable t, UUID id) {
    requireOn();
    return records.get(t.table, user, id).orElseThrow(() -> new NotFoundException(t.noun, id));
  }

  @Transactional(readOnly = true)
  public Optional<ObjectNode> find(UUID user, CatoTable t, UUID id) {
    return records.get(t.table, user, id);
  }

  /** The profile, or an empty one (no id) before anything is saved. */
  @Transactional(readOnly = true)
  public ObjectNode profile(UUID user) {
    requireOn();
    return records.list(CatoTable.PROFILE.table, user, Map.of()).stream().findFirst()
        .orElseGet(() -> {
          ObjectNode empty = JsonNodeFactory.instance.objectNode();
          for (CatoField f : CatoTable.PROFILE.fields.values()) {
            if (f.type() == CatoField.Type.LIST) empty.putArray(f.name());
            else empty.putNull(f.name());
          }
          return empty;
        });
  }

  // ── Writes ──────────────────────────────────────────────────────────────────

  @Transactional
  public ObjectNode create(UUID user, CatoTable t, JsonNode body, String source, String sourceRef) {
    requireOn();
    if (t.single) return putProfile(user, body, source, sourceRef);
    if (t == CatoTable.DOCUMENT) throw new ValidationException("Upload the file to add a document.");
    if (records.list(t.table, user, Map.of()).size() >= MAX_ROWS) {
      throw new ValidationException("Your Work record can hold at most " + MAX_ROWS + " of these.");
    }
    ObjectNode values = clean(t, body, true);
    checkRefs(user, values, null);
    if (t == CatoTable.SKILL) {
      String norm = normalize(values.path("name").asText());
      if (skillNamed(user, norm).isPresent()) {
        throw new ValidationException(values.path("name").asText() + " is already in your skills.");
      }
      values.put("normalizedName", norm);
    }
    lifecycle(t, null, values);
    values.put("source", SOURCES.contains(source) ? source : "manual");
    if (sourceRef != null) values.put("sourceRef", cut(sourceRef, 120));
    if (t == CatoTable.CONTACT && contactNamed(user, values.path("name").asText(), values.path("company").asText(null)).isPresent()) {
      throw new ValidationException(values.path("name").asText() + " is already in your people.");
    }
    ObjectNode row = records.insert(t.table, user, storable(values));
    if (t == CatoTable.APPLICATION) stageEvent(user, null, row, source);
    if (t == CatoTable.CONTACT_TOUCH) touched(user, row);
    audit.record(user, actor(source), user, "cato." + t.name().toLowerCase(Locale.ROOT) + ".added",
        row.path("id").asText(), null);
    return row;
  }

  /** A contact with this name at this company (both compared without case). */
  public Optional<ObjectNode> contactNamed(UUID user, String name, String company) {
    String n = name == null ? "" : name.strip().toLowerCase(Locale.ROOT);
    String c = company == null ? "" : company.strip().toLowerCase(Locale.ROOT);
    return records.list(CatoTable.CONTACT.table, user, Map.of()).stream()
        .filter(r -> r.path("name").asText().strip().toLowerCase(Locale.ROOT).equals(n)
            && r.path("company").asText("").strip().toLowerCase(Locale.ROOT).equals(c))
        .findFirst();
  }

  /** A touch moves the contact's "last in touch" forward, never back. */
  public void touched(UUID user, ObjectNode touch) {
    String on = touch.path("onDate").asText(null);
    if (on == null) return;
    UUID contact = UUID.fromString(touch.path("contactId").asText());
    records.get(CatoTable.CONTACT.table, user, contact).ifPresent(c -> {
      String last = c.path("lastContactOn").asText(null);
      if (last == null || last.compareTo(on) < 0) {
        records.update(CatoTable.CONTACT.table, user, contact, com.jizza.engine.api.util.Json.obj().put("lastContactOn", on));
      }
    });
  }

  /** A stage change on an application leaves an update on its timeline. */
  public void stageEvent(UUID user, ObjectNode before, ObjectNode after, String source) {
    String was = before == null ? null : before.path("stage").asText(null);
    String now = after.path("stage").asText(null);
    if (now == null || now.equals(was)) return;
    ObjectNode e = com.jizza.engine.api.util.Json.obj().put("applicationId", after.path("id").asText())
        .put("kind", "stage_change").put("stage", now).put("source", SOURCES.contains(source) ? source : "manual");
    records.insert(CatoTable.APPLICATION_EVENT.table, user, e);
  }

  /** Changes the fields sent; a field sent as null is cleared unless the form needs it. */
  @Transactional
  public ObjectNode update(UUID user, CatoTable t, UUID id, JsonNode body, String source) {
    requireOn();
    ObjectNode current = get(user, t, id);
    ObjectNode values = clean(t, body, false);
    checkRefs(user, values, id);
    if (t == CatoTable.SKILL && values.has("name")) {
      String norm = normalize(values.path("name").asText());
      Optional<ObjectNode> other = skillNamed(user, norm);
      if (other.isPresent() && !other.get().path("id").asText().equals(id.toString())) {
        throw new ValidationException(values.path("name").asText() + " is already in your skills.");
      }
      values.put("normalizedName", norm);
    }
    checkDates(t, current, values);
    lifecycle(t, current, values);
    ObjectNode row = values.isEmpty() ? current
        : records.update(t.table, user, id, storable(values)).orElseThrow(() -> new NotFoundException(t.noun, id));
    if (t == CatoTable.APPLICATION) stageEvent(user, current, row, source);
    audit.record(user, actor(source), user, "cato." + t.name().toLowerCase(Locale.ROOT) + ".updated",
        id.toString(), null);
    return row;
  }

  @Transactional
  public void delete(UUID user, CatoTable t, UUID id, String source) {
    requireOn();
    if (!records.delete(t.table, user, id)) throw new NotFoundException(t.noun, id);
    audit.record(user, actor(source), user, "cato." + t.name().toLowerCase(Locale.ROOT) + ".removed",
        id.toString(), null);
  }

  /** Saves the fields sent into the one profile row, creating it the first time. */
  @Transactional
  public ObjectNode putProfile(UUID user, JsonNode body, String source, String sourceRef) {
    requireOn();
    CatoTable t = CatoTable.PROFILE;
    Optional<ObjectNode> current = records.list(t.table, user, Map.of()).stream().findFirst();
    ObjectNode values = clean(t, body, current.isEmpty());
    ObjectNode row;
    if (current.isPresent()) {
      UUID id = UUID.fromString(current.get().path("id").asText());
      row = values.isEmpty() ? current.get()
          : records.update(t.table, user, id, storable(values)).orElseThrow();
    } else {
      values.put("source", SOURCES.contains(source) ? source : "manual");
      if (sourceRef != null) values.put("sourceRef", cut(sourceRef, 120));
      row = records.insert(t.table, user, storable(values));
    }
    audit.record(user, actor(source), user, "cato.profile.updated", row.path("id").asText(), null);
    return row;
  }

  /** Writes stored values back as they were (Undo of a chat save); fields are not re-checked. */
  @Transactional
  public Optional<ObjectNode> restore(UUID user, CatoTable t, UUID id, ObjectNode before) {
    ObjectNode values = JsonNodeFactory.instance.objectNode();
    for (String f : t.fields.keySet()) if (before.has(f)) values.set(f, before.get(f));
    for (String extra : List.of("normalizedName", "metOn", "startedOn", "finishedOn")) {
      if (before.has(extra) && (extra.equals("metOn") ? t == CatoTable.GOAL
          : extra.equals("normalizedName") ? t == CatoTable.SKILL : t == CatoTable.LEARNING)) {
        values.set(extra, before.get(extra));
      }
    }
    if (values.isEmpty()) return records.get(t.table, user, id);
    return records.update(t.table, user, id, storable(values));
  }

  /** Removes a row with no audit of its own (Undo); false when it was already gone. */
  @Transactional
  public boolean remove(UUID user, CatoTable t, UUID id) {
    return records.delete(t.table, user, id);
  }

  // ── Checks ──────────────────────────────────────────────────────────────────

  /** The body's known fields, checked; an unknown field is refused. */
  public static ObjectNode clean(CatoTable t, JsonNode body, boolean creating) {
    if (body == null || !body.isObject()) throw new ValidationException("Send the fields as an object.");
    ObjectNode out = JsonNodeFactory.instance.objectNode();
    Iterator<Map.Entry<String, JsonNode>> it = body.fields();
    while (it.hasNext()) {
      var e = it.next();
      if (e.getKey().equals("id") || e.getKey().startsWith("_")) continue;
      CatoField f = t.fields.get(e.getKey());
      if (f == null) throw new ValidationException(t.noun + " has no field " + e.getKey() + ".");
      JsonNode v = f.clean(e.getValue());
      if (v.isNull() && (creating || KEEP_DEFAULT.contains(f.name()))) continue;
      if (v.isNull() && f.type() == CatoField.Type.LIST) v = JsonNodeFactory.instance.arrayNode();
      out.set(f.name(), v);
    }
    if (creating) {
      for (CatoField f : t.fields.values()) {
        if (f.required() && !out.has(f.name())) throw new ValidationException(f.label() + " is needed.");
      }
    }
    checkDates(t, null, out);
    return out;
  }

  /**
   * Dates that follow a status: a goal marked met gets today as its met date (and loses it when
   * it is open again); a learning item started or done gets today when no date was given.
   */
  public static void lifecycle(CatoTable t, ObjectNode current, ObjectNode values) {
    String today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).toString();
    if (t == CatoTable.GOAL && values.has("status")) {
      String status = values.get("status").asText();
      if ("met".equals(status) && (current == null || !current.hasNonNull("metOn"))) values.put("metOn", today);
      if (!"met".equals(status)) values.putNull("metOn");
    }
    if (t == CatoTable.LEARNING && values.has("status")) {
      String status = values.get("status").asText();
      boolean started = current != null && current.hasNonNull("startedOn") || values.hasNonNull("startedOn");
      boolean finished = current != null && current.hasNonNull("finishedOn") || values.hasNonNull("finishedOn");
      if (("doing".equals(status) || "done".equals(status)) && !started) values.put("startedOn", today);
      if ("done".equals(status) && !finished) {
        values.put("finishedOn", today);
        if (!values.has("progressPct")) values.put("progressPct", 100);
      }
    }
    if (t == CatoTable.APPLICATION) {
      String stage = values.has("stage") ? values.get("stage").asText() : current == null ? "applied" : null;
      boolean dated = values.hasNonNull("appliedOn") || (current != null && current.hasNonNull("appliedOn"));
      if (stage != null && !"saved".equals(stage) && !dated) values.put("appliedOn", today);
    }
    if (current == null && (t == CatoTable.GOAL || t == CatoTable.LEARNING) && values.has("metOn") && values.get("metOn").isNull()) {
      values.remove("metOn");
    }
  }

  private static void checkDates(CatoTable t, ObjectNode current, ObjectNode values) {
    String[][] pairs = {{"startMonth", "endMonth"}, {"issuedOn", "expiresOn"}, {"startYear", "endYear"},
        {"startedOn", "finishedOn"}, {"periodFrom", "periodTo"}, {"startsAt", "endsAt"}};
    for (String[] p : pairs) {
      if (!t.fields.containsKey(p[0])) continue;
      String a = pick(current, values, p[0]);
      String b = pick(current, values, p[1]);
      if (a == null || b == null) continue;
      boolean bad = p[0].endsWith("Year") ? Integer.parseInt(b) < Integer.parseInt(a)
          : p[0].endsWith("At") ? java.time.OffsetDateTime.parse(b).isBefore(java.time.OffsetDateTime.parse(a))
          : b.compareTo(a) < 0;
      if (bad) {
        throw new ValidationException(t.fields.get(p[1]).label() + " can't be before "
            + t.fields.get(p[0]).label().toLowerCase(Locale.ROOT) + ".");
      }
    }
  }

  private static String pick(ObjectNode current, ObjectNode values, String f) {
    if (values.has(f)) return values.get(f).isNull() ? null : values.get(f).asText();
    if (current != null && current.hasNonNull(f)) return current.get(f).asText();
    return null;
  }

  public void checkRefs(UUID user, ObjectNode values, UUID self) {
    for (var ref : REFS.entrySet()) {
      JsonNode v = values.get(ref.getKey());
      if (v == null || v.isNull()) continue;
      UUID id = UUID.fromString(v.asText());
      if (id.equals(self)) throw new ValidationException("A job can't follow itself.");
      if (records.get(ref.getValue().table, user, id).isEmpty()) {
        throw new ValidationException("That " + ref.getValue().noun.toLowerCase(Locale.ROOT) + " isn't in your record.");
      }
    }
  }

  /** LIST values travel to jsonb columns as JSON text. */
  public static ObjectNode storable(ObjectNode values) {
    ObjectNode out = values.deepCopy();
    out.fields().forEachRemaining(e -> {
      if (e.getValue().isArray() || e.getValue().isObject()) e.setValue(TextNode.valueOf(e.getValue().toString()));
    });
    return out;
  }

  public Optional<ObjectNode> skillNamed(UUID user, String normalized) {
    return records.list(CatoTable.SKILL.table, user, Map.of("normalizedName", normalized)).stream().findFirst();
  }

  /** "  Spring  Boot " and "spring boot" are one skill. */
  public static String normalize(String name) {
    String s = name == null ? "" : name.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    if (s.endsWith(".") && !s.endsWith("..")) s = s.substring(0, s.length() - 1);
    return cut(s, 80);
  }

  private static String cut(String s, int max) {
    return s.length() <= max ? s : s.substring(0, max);
  }

  private static ActorType actor(String source) {
    return "chat".equals(source) || "review".equals(source) ? ActorType.AGENT : ActorType.USER;
  }
}
