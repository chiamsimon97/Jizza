package com.jizza.platform.usecase.cato.structure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.cato.CatoRecords;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.orchestrator.UiAction;
import com.jizza.engine.api.structure.SlotWriteResult;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.records.CatoField;
import com.jizza.platform.usecase.cato.records.CatoRecordsUseCase;
import com.jizza.platform.usecase.cato.records.CatoTable;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saves one fact into Cato's Work record with the record's own rules (spec 4.4): it finds the row
 * the fact is about by its match keys, changes only the fields the user stated, and keeps what
 * those fields held before so Undo can put them back. Used for facts from any chat (Agent
 * Structures) and by Cato's {@code cato_save} tool.
 *
 * <p>Jobs follow two rules: a new job somewhere else, with a start month, ends the job that was
 * still open the month before; a new title at the same employer is a step inside that job (a child
 * row) and ends the previous title the month before. One Undo reverses both changes.
 *
 * <p>Pay is never saved from chat: it becomes a form the user saves.
 */
@Service
public class CatoWriter {

  public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
  public static final String FORM_ACTION = "cato_form";

  /** The kinds a fact can be, in slot order. */
  public static final List<CatoTable> KINDS = List.of(CatoTable.PROFILE, CatoTable.POSITION,
      CatoTable.COMPENSATION, CatoTable.EDUCATION, CatoTable.SKILL, CatoTable.CERTIFICATION,
      CatoTable.PROJECT, CatoTable.ACHIEVEMENT, CatoTable.GOAL, CatoTable.LEARNING, CatoTable.REVIEW,
      CatoTable.CONTACT, CatoTable.APPLICATION, CatoTable.APPLICATION_EVENT, CatoTable.CONTACT_TOUCH,
      CatoTable.MEETING);

  private static final Set<String> COMPANY_WORDS = Set.of("pvt", "private", "ltd", "limited", "inc",
      "llp", "llc", "corp", "corporation", "co", "plc", "gmbh");

  private final CatoRecords records;
  private final CatoRecordsUseCase useCase;
  private final AuditLog audit;

  public CatoWriter(CatoRecords records, CatoRecordsUseCase useCase, AuditLog audit) {
    this.records = records;
    this.useCase = useCase;
    this.audit = audit;
  }

  private org.springframework.beans.factory.ObjectProvider<com.jizza.platform.usecase.cato.config.CatoConfigService> config;

  /** The user's own choice, per kind, of saving straight away or asking first. */
  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setConfig(org.springframework.beans.factory.ObjectProvider<com.jizza.platform.usecase.cato.config.CatoConfigService> config) {
    this.config = config;
  }

  private boolean asksFirst(UUID user, CatoTable t) {
    var c = config == null ? null : config.getIfAvailable();
    return c == null ? t == CatoTable.COMPENSATION : c.asksFirst(user, t);
  }

  /** Where rows this thread writes come from: chat, or an import the user confirmed. */
  private static final ThreadLocal<String> SOURCE = ThreadLocal.withInitial(() -> "chat");

  /** Saves one confirmed import row with the record's own matching rules, marked as imported. */
  public SlotWriteResult saveImported(UUID user, CatoTable t, ObjectNode values, String sourceRef) {
    SOURCE.set("import");
    try {
      return save(user, t, values, sourceRef, true);
    } finally {
      SOURCE.remove();
    }
  }

  /** The slot name of a table: {@code certification} for cato_certification. */
  public static String slotName(CatoTable t) {
    if (t == CatoTable.LEARNING) return "learning";
    if (t == CatoTable.MEETING) return "meeting_note";
    return t.table.substring("cato_".length());
  }

  /** The slot's full id, e.g. {@code professional.skill}. */
  public static String slotId(CatoTable t) {
    return CatoStructure.AGENT_KEY + "." + slotName(t);
  }

  public static Optional<CatoTable> bySlotName(String name) {
    return KINDS.stream().filter(t -> slotName(t).equals(name)).findFirst();
  }

  /**
   * Writes one fact. A value that does not pass, or a fact with nothing to save, comes back
   * {@code REJECTED}; a kind the user wants to check first (pay, by default) comes back as a form
   * ({@code NEEDS_CONFIRM}) unless {@code force}.
   */
  @Transactional
  public SlotWriteResult save(UUID user, CatoTable t, ObjectNode raw, String sourceRef, boolean force) {
    if (!useCase.enabled()) return SlotWriteResult.rejected("Cato's Work record is switched off");
    ObjectNode values = raw.deepCopy();
    values.remove("_about");
    Integer validYears = null;
    if (t == CatoTable.CERTIFICATION && values.has("validYears")) {
      JsonNode y = values.remove("validYears");
      if (y.canConvertToInt() && y.asInt() > 0 && y.asInt() <= 50) validYears = y.asInt();
    }
    values.remove("id");
    // Names that stand for rows: the company of an application, the person who referred.
    String company = t == CatoTable.APPLICATION_EVENT || t == CatoTable.COMPENSATION ? textOf(values.remove("company")) : null;
    String role = t == CatoTable.APPLICATION_EVENT ? textOf(values.remove("role")) : null;
    String referrer = t == CatoTable.APPLICATION ? textOf(values.remove("referrerName")) : null;
    // A touch names its person; a meeting names who was there, its day and its action items.
    String person = t == CatoTable.CONTACT_TOUCH ? textOf(values.remove("contactName")) : null;
    String personCompany = t == CatoTable.CONTACT_TOUCH ? textOf(values.remove("company")) : null;
    JsonNode with = t == CatoTable.MEETING ? values.remove("with") : null;
    JsonNode actions = t == CatoTable.MEETING ? values.remove("actionItems") : null;
    if (t == CatoTable.MEETING) {
      String day = textOf(values.remove("onDate"));
      if (!values.hasNonNull("startsAt")) {
        LocalDate d = today();
        try {
          if (day != null) d = LocalDate.parse(day);
        } catch (java.time.format.DateTimeParseException bad) {
          return SlotWriteResult.rejected("The meeting's day must be YYYY-MM-DD");
        }
        values.put("startsAt", d.equals(today()) ? java.time.LocalDateTime.now(ZONE).withSecond(0).withNano(0).toString()
            : d.atTime(9, 0).toString());
      }
    }
    if (t == CatoTable.CONTACT_TOUCH && !values.hasNonNull("contactId")) {
      if (person == null) return SlotWriteResult.rejected("A touch needs the person's name");
      values.put("contactId", contactNamed(user, person, personCompany, sourceRef).path("id").asText());
    }
    if (company != null) {
      Optional<ObjectNode> app = application(user, company, role);
      if (app.isEmpty() && t == CatoTable.APPLICATION_EVENT) return SlotWriteResult.rejected("No application at " + company);
      app.ifPresent(a -> values.put("applicationId", a.path("id").asText()));
      if (app.isPresent() && t == CatoTable.COMPENSATION && !values.has("kind")) values.put("kind", "offer");
    }
    ObjectNode clean;
    try {
      clean = CatoRecordsUseCase.clean(t, values, false);
    } catch (ValidationException bad) {
      return SlotWriteResult.rejected(bad.getMessage());
    }
    // A fact never clears a field: only values the user stated travel.
    clean.properties().removeIf(e -> e.getValue().isNull()
        || (e.getValue().isArray() && e.getValue().isEmpty()));
    if (validYears != null && clean.has("issuedOn") && !clean.has("expiresOn")) {
      clean.put("expiresOn", LocalDate.parse(clean.get("issuedOn").asText()).plusYears(validYears).toString());
    }
    if (clean.isEmpty()) return SlotWriteResult.rejected("Nothing to save");
    if (t == CatoTable.APPLICATION && referrer != null) {
      clean.put("referrerContactId", contact(user, referrer, clean, sourceRef).path("id").asText());
      if (!clean.has("channel")) clean.put("channel", "referral");
    }
    if (t == CatoTable.MEETING) {
      if (with != null) {
        ArrayNode people = Json.mapper().createArrayNode();
        List<ObjectNode> contacts = records.list(CatoTable.CONTACT.table, user, Map.of());
        List<String> names = new ArrayList<>();
        if (with.isArray()) with.forEach(n -> names.add(n.asText()));
        else for (String n : with.asText("").split(",")) names.add(n);
        for (String n : names) {
          if (n.isBlank() || people.size() >= 50) continue;
          ObjectNode a = people.addObject().put("name", n.strip());
          contacts.stream().filter(c -> norm(c.path("name").asText()).equals(norm(n)))
              .findFirst().ifPresent(c -> a.put("contactId", c.path("id").asText()));
        }
        if (!people.isEmpty()) clean.set("attendees", people);
      }
      if (actions != null) {
        ArrayNode items = Json.mapper().createArrayNode();
        List<String> texts = new ArrayList<>();
        if (actions.isArray()) actions.forEach(n -> texts.add(n.isObject() ? n.path("text").asText() : n.asText()));
        else texts.add(actions.asText());
        for (String x : texts) {
          if (x.isBlank() || items.size() >= 50) continue;
          items.addObject().put("id", UUID.randomUUID().toString()).put("text", x.strip().length() > 300 ? x.strip().substring(0, 300) : x.strip())
              .put("done", false);
        }
        if (!items.isEmpty()) clean.set("actionItems", items);
      }
    }
    if (!force && asksFirst(user, t)) {
      if (t == CatoTable.COMPENSATION && !clean.has("positionId") && !clean.has("applicationId")) {
        currentJobs(user).stream().findFirst().ifPresent(j -> clean.put("positionId", j.path("id").asText()));
      }
      return SlotWriteResult.confirm(formCard(user, t, clean, null, null, null), summary(t, clean));
    }
    return switch (t) {
      case PROFILE -> saveProfile(user, clean, sourceRef);
      case POSITION -> savePosition(user, clean, sourceRef);
      case SKILL -> saveMatched(user, t, clean, sourceRef,
          r -> r.path("normalizedName").asText().equals(CatoRecordsUseCase.normalize(clean.path("name").asText())));
      case EDUCATION -> saveMatched(user, t, clean, sourceRef,
          r -> same(r, clean, "institute") && sameOrMissing(r, clean, "degree"));
      case CERTIFICATION -> saveMatched(user, t, clean, sourceRef,
          r -> same(r, clean, "name") && sameOrMissing(r, clean, "issuer"));
      case COMPENSATION -> saveMatched(user, t, clean, sourceRef,
          r -> Objects.equals(text(r, "positionId"), text(clean, "positionId"))
              && Objects.equals(text(r, "kind"), Optional.ofNullable(text(clean, "kind")).orElse("ctc"))
              && Objects.equals(text(r, "effectiveFrom"), text(clean, "effectiveFrom")));
      case PROJECT -> saveMatched(user, t, clean, sourceRef, r -> same(r, clean, "name"));
      case ACHIEVEMENT -> {
        if (!clean.has("onDate")) clean.put("onDate", today().toString());
        yield saveMatched(user, t, clean, sourceRef,
            r -> same(r, clean, "title") && Objects.equals(text(r, "onDate"), text(clean, "onDate")));
      }
      case GOAL -> saveMatched(user, t, clean, sourceRef, r -> same(r, clean, "title"));
      case LEARNING -> saveMatched(user, t, clean, sourceRef, r -> same(r, clean, "title") && sameOrMissing(r, clean, "provider"));
      case REVIEW -> {
        if (!clean.has("onDate")) clean.put("onDate", today().toString());
        if (!clean.has("kind")) clean.put("kind", "feedback_received");
        yield saveMatched(user, t, clean, sourceRef,
            r -> Objects.equals(text(r, "kind"), text(clean, "kind")) && Objects.equals(text(r, "onDate"), text(clean, "onDate")));
      }
      case CONTACT -> saveMatched(user, t, clean, sourceRef,
          r -> same(r, clean, "name") && Objects.equals(company(text(r, "company")), company(text(clean, "company"))));
      case APPLICATION -> saveApplication(user, clean, sourceRef);
      case APPLICATION_EVENT -> {
        if (!clean.has("onDate")) clean.put("onDate", today().toString());
        if (!clean.has("kind")) clean.put("kind", clean.has("roundName") || clean.has("interviewer") ? "interview" : "note");
        yield saveMatched(user, t, clean, sourceRef,
            r -> Objects.equals(text(r, "applicationId"), text(clean, "applicationId"))
                && Objects.equals(text(r, "onDate"), text(clean, "onDate")) && Objects.equals(text(r, "kind"), text(clean, "kind")));
      }
      case CONTACT_TOUCH -> {
        if (!clean.has("onDate")) clean.put("onDate", today().toString());
        if (!clean.has("kind")) clean.put("kind", "meeting");
        SlotWriteResult res = saveMatched(user, t, clean, sourceRef,
            r -> Objects.equals(text(r, "contactId"), text(clean, "contactId"))
                && Objects.equals(text(r, "onDate"), text(clean, "onDate")) && Objects.equals(text(r, "kind"), text(clean, "kind")));
        if (res.status() == SlotWriteResult.Status.SAVED) useCase.touched(user, clean);
        yield res;
      }
      case MEETING -> saveMeeting(user, clean, sourceRef);
      default -> SlotWriteResult.rejected("Cato keeps " + t.noun.toLowerCase(Locale.ROOT) + " rows only from its page");
    };
  }

  // ── Kinds ───────────────────────────────────────────────────────────────────

  private SlotWriteResult saveProfile(UUID user, ObjectNode values, String sourceRef) {
    Optional<ObjectNode> current = records.list(CatoTable.PROFILE.table, user, Map.of()).stream().findFirst();
    if (current.isEmpty()) {
      ObjectNode row = insert(user, CatoTable.PROFILE, values, sourceRef);
      return SlotWriteResult.saved(ref(CatoTable.PROFILE, row), summary(CatoTable.PROFILE, values));
    }
    // Lists in the profile grow: "I also speak Tamil" adds to the languages.
    for (CatoField f : CatoTable.PROFILE.fields.values()) {
      if (f.type() == CatoField.Type.LIST && values.has(f.name())) {
        Set<String> merged = new LinkedHashSet<>();
        current.get().path(f.name()).forEach(n -> merged.add(n.asText()));
        values.get(f.name()).forEach(n -> merged.add(n.asText()));
        ArrayNode arr = values.putArray(f.name());
        merged.forEach(arr::add);
      }
    }
    return change(user, CatoTable.PROFILE, current.get(), values, List.of(), false);
  }

  private SlotWriteResult savePosition(UUID user, ObjectNode values, String sourceRef) {
    String employer = text(values, "employer");
    if (employer == null) return SlotWriteResult.rejected("A job needs the employer");
    List<ObjectNode> jobs = records.list(CatoTable.POSITION.table, user, Map.of());
    String start = text(values, "startMonth");
    String title = text(values, "title");
    List<ObjectNode> here = jobs.stream().filter(j -> sameCompany(j.path("employer").asText(), employer)).toList();

    // The same job: same employer and start month, or same employer and title.
    for (ObjectNode j : here) {
      boolean sameStart = start != null && start.equals(text(j, "startMonth"));
      boolean sameTitle = title != null && norm(title).equals(norm(j.path("title").asText()))
          && (start == null || text(j, "startMonth") == null);
      if (sameStart || sameTitle) return change(user, CatoTable.POSITION, j, values, List.of(), false);
    }
    if (title == null) {
      // "I work at Zoho" with Zoho on file: nothing new.
      if (!here.isEmpty()) return change(user, CatoTable.POSITION, here.get(0), values, List.of(), false);
      return SlotWriteResult.rejected("A job needs a title");
    }

    List<ObjectNode> effects = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    boolean open = !values.has("endMonth");
    if (start != null && open) {
      YearMonth startYm = YearMonth.parse(start.substring(0, 7));
      String endBefore = startYm.minusMonths(1).atDay(1).toString();
      Optional<ObjectNode> parent = here.stream().filter(j -> !j.hasNonNull("endMonth")).findFirst();
      if (parent.isPresent()) {
        // A new title at the same employer is a step inside that job.
        String parentStart = text(parent.get(), "startMonth");
        if (parentStart != null && parentStart.compareTo(start) >= 0) {
          return SlotWriteResult.rejected("The new title starts before the job it follows");
        }
        values.put("parentPositionId", parent.get().path("id").asText());
        effects.add(endJob(parent.get(), endBefore));
        notes.add(parent.get().path("title").asText() + " ended " + label(endBefore));
        inherit(values, parent.get());
      } else {
        // A new employer ends the jobs still open elsewhere that started earlier.
        for (ObjectNode j : jobs) {
          String js = text(j, "startMonth");
          if (j.hasNonNull("endMonth") || js == null || js.compareTo(start) >= 0) continue;
          effects.add(endJob(j, endBefore));
          notes.add(j.path("employer").asText() + " ended " + label(endBefore));
        }
      }
    }
    List<ObjectNode> applied = new ArrayList<>();
    for (ObjectNode e : effects) {
      UUID id = UUID.fromString(e.path("id").asText());
      records.update(CatoTable.POSITION.table, user, id, Json.obj().put("endMonth", e.path("endMonth").asText()));
      applied.add(Json.obj().put("ref", "cato_position:" + id).set("before", Json.obj().putNull("endMonth")));
    }
    ObjectNode row = insert(user, CatoTable.POSITION, values, sourceRef);
    String summary = summary(CatoTable.POSITION, values) + (notes.isEmpty() ? "" : "; " + String.join("; ", notes));
    if (applied.isEmpty()) return SlotWriteResult.saved(ref(CatoTable.POSITION, row), summary);
    ObjectNode before = Json.obj().put("_created", true);
    before.set("_sideEffects", Json.mapper().valueToTree(applied));
    return new SlotWriteResult(SlotWriteResult.Status.SAVED, ref(CatoTable.POSITION, row), summary, before, null, null);
  }

  private SlotWriteResult saveApplication(UUID user, ObjectNode values, String sourceRef) {
    Optional<ObjectNode> found = application(user, values.path("company").asText(), text(values, "role"));
    if (found.isPresent()) {
      SlotWriteResult r = change(user, CatoTable.APPLICATION, found.get(), values, List.of("company", "role"), false);
      if (r.status() == SlotWriteResult.Status.UPDATED) {
        useCase.stageEvent(user, found.get(), records.get(CatoTable.APPLICATION.table, user,
            UUID.fromString(found.get().path("id").asText())).orElseThrow(), "chat");
      }
      return r;
    }
    if (!values.has("role")) return SlotWriteResult.rejected("An application needs the role");
    if (!values.has("stage")) values.put("stage", "applied");
    ObjectNode row = insert(user, CatoTable.APPLICATION, values, sourceRef);
    useCase.stageEvent(user, null, row, "chat");
    return SlotWriteResult.saved(ref(CatoTable.APPLICATION, row), summary(CatoTable.APPLICATION, values));
  }

  /** A meeting on the same day with the same title gets the new notes; its action items add up. */
  private SlotWriteResult saveMeeting(UUID user, ObjectNode values, String sourceRef) {
    String day = java.time.OffsetDateTime.parse(values.path("startsAt").asText()).atZoneSameInstant(ZONE).toLocalDate().toString();
    Optional<ObjectNode> found = records.list(CatoTable.MEETING.table, user, Map.of()).stream()
        .filter(m -> norm(m.path("title").asText()).equals(norm(values.path("title").asText()))
            && java.time.OffsetDateTime.parse(m.path("startsAt").asText()).atZoneSameInstant(ZONE).toLocalDate().toString().equals(day))
        .findFirst();
    if (found.isEmpty()) {
      ObjectNode row = insert(user, CatoTable.MEETING, values, sourceRef);
      return SlotWriteResult.saved(ref(CatoTable.MEETING, row), summary(CatoTable.MEETING, values));
    }
    ObjectNode cur = found.get();
    values.remove("startsAt");
    if (values.has("actionItems")) {
      ArrayNode merged = cur.path("actionItems").isArray() ? (ArrayNode) cur.get("actionItems").deepCopy() : Json.mapper().createArrayNode();
      List<String> have = new ArrayList<>();
      merged.forEach(i -> have.add(norm(i.path("text").asText())));
      for (JsonNode i : values.get("actionItems")) if (!have.contains(norm(i.path("text").asText()))) merged.add(i);
      values.set("actionItems", merged);
    }
    if (values.has("attendees") && cur.path("attendees").size() > 0) values.remove("attendees");
    return change(user, CatoTable.MEETING, cur, values, List.of("title"), false);
  }

  /** The contact by that name (and company, when given), made when new. */
  private ObjectNode contactNamed(UUID user, String name, String company, String sourceRef) {
    for (ObjectNode c : records.list(CatoTable.CONTACT.table, user, Map.of())) {
      if (norm(c.path("name").asText()).equals(norm(name))
          && (company == null || sameCompany(c.path("company").asText(""), company))) return c;
    }
    ObjectNode v = Json.obj().put("name", name.strip());
    if (company != null) v.put("company", company);
    return insert(user, CatoTable.CONTACT, v, sourceRef);
  }

  /** The open application at a company (and role, when given), newest first. */
  public Optional<ObjectNode> application(UUID user, String company, String role) {
    if (company == null || company.isBlank()) return Optional.empty();
    return records.list(CatoTable.APPLICATION.table, user, Map.of()).stream()
        .filter(a -> sameCompany(a.path("company").asText(), company))
        .filter(a -> role == null || norm(a.path("role").asText()).equals(norm(role)))
        .sorted(java.util.Comparator.comparing((ObjectNode a) -> a.path("createdAt").asText()).reversed())
        .findFirst();
  }

  /** The contact by that name, made when new (a referrer says where they work: the application's company). */
  private ObjectNode contact(UUID user, String name, ObjectNode app, String sourceRef) {
    String company = app.path("company").asText(null);
    for (ObjectNode c : records.list(CatoTable.CONTACT.table, user, Map.of())) {
      if (norm(c.path("name").asText()).equals(norm(name))) return c;
    }
    ObjectNode v = Json.obj().put("name", name.strip()).put("relation", "referrer");
    if (company != null) v.put("company", company);
    v.put("howMet", "Referred you to " + (company == null ? "a job" : company));
    return insert(user, CatoTable.CONTACT, v, sourceRef);
  }

  private static String textOf(JsonNode n) {
    return n == null || n.isNull() || n.asText().isBlank() ? null : n.asText().strip();
  }

  private static String company(String s) {
    return s == null ? "" : companyKey(s);
  }

  /** A title step keeps the job's place, type and way of working unless the user said otherwise. */
  private static void inherit(ObjectNode values, ObjectNode parent) {
    for (String f : List.of("location", "workMode", "employmentType", "team")) {
      if (!values.has(f) && parent.hasNonNull(f)) values.set(f, parent.get(f));
    }
  }

  private static ObjectNode endJob(ObjectNode job, String endMonth) {
    return Json.obj().put("id", job.path("id").asText()).put("endMonth", endMonth);
  }

  private SlotWriteResult saveMatched(UUID user, CatoTable t, ObjectNode values, String sourceRef,
                                      java.util.function.Predicate<ObjectNode> match) {
    if (t == CatoTable.SKILL) values.put("normalizedName", CatoRecordsUseCase.normalize(values.path("name").asText()));
    for (CatoField f : t.fields.values()) {
      if (f.required() && !values.has(f.name())) return SlotWriteResult.rejected(f.label() + " is needed");
    }
    for (ObjectNode r : records.list(t.table, user, Map.of())) {
      if (match.test(r)) return change(user, t, r, values, List.of("name", "normalizedName"), true);
    }
    if (records.list(t.table, user, Map.of()).size() >= CatoRecordsUseCase.MAX_ROWS) {
      return SlotWriteResult.rejected("The record is full");
    }
    ObjectNode row = insert(user, t, values, sourceRef);
    return SlotWriteResult.saved(ref(t, row), summary(t, values));
  }

  /**
   * Updates the stated fields that differ; DUPLICATE when none do. {@code keep} fields are never
   * changed on a match (a skill's name as first written). {@code fillOnly} keeps a value already
   * on file and fills only empty fields... except level, status and dates, which the user updates.
   */
  private SlotWriteResult change(UUID user, CatoTable t, ObjectNode current, ObjectNode values,
                                 List<String> keep, boolean fillOnly) {
    ObjectNode diff = Json.obj();
    ObjectNode before = Json.obj();
    Iterator<Map.Entry<String, JsonNode>> it = values.fields();
    while (it.hasNext()) {
      var e = it.next();
      if (keep.contains(e.getKey()) || e.getKey().equals("parentPositionId")) continue;
      JsonNode now = current.get(e.getKey());
      if (equal(now, e.getValue())) continue;
      diff.set(e.getKey(), e.getValue());
      before.set(e.getKey(), now == null ? JsonNodeFactory.instance.nullNode() : now);
    }
    if (diff.isEmpty()) return SlotWriteResult.duplicate(ref(t, current), summary(t, current));
    CatoRecordsUseCase.lifecycle(t, current, diff);
    for (String f : List.of("metOn", "startedOn", "finishedOn", "progressPct")) {
      if (diff.has(f) && !before.has(f)) before.set(f, current.has(f) ? current.get(f) : JsonNodeFactory.instance.nullNode());
    }
    UUID id = UUID.fromString(current.path("id").asText());
    ObjectNode row = records.update(t.table, user, id, CatoRecordsUseCase.storable(diff)).orElseThrow();
    audit.record(user, ActorType.AGENT, user, "cato." + t.name().toLowerCase(Locale.ROOT) + ".updated",
        id.toString(), null);
    return SlotWriteResult.updated(ref(t, row), summary(t, row), before);
  }

  private ObjectNode insert(UUID user, CatoTable t, ObjectNode values, String sourceRef) {
    ObjectNode v = values.deepCopy();
    CatoRecordsUseCase.lifecycle(t, null, v);
    v.put("source", SOURCE.get());
    if (sourceRef != null) v.put("sourceRef", sourceRef.length() > 120 ? sourceRef.substring(0, 120) : sourceRef);
    ObjectNode row = records.insert(t.table, user, CatoRecordsUseCase.storable(v));
    audit.record(user, ActorType.AGENT, user, "cato." + t.name().toLowerCase(Locale.ROOT) + ".added",
        row.path("id").asText(), null);
    return row;
  }

  // ── Undo ────────────────────────────────────────────────────────────────────

  /**
   * Reverses one write: a row it created goes, a row it changed gets its fields back, and the
   * jobs it ended are open again.
   */
  @Transactional
  public void undo(UUID user, String recordRef, JsonNode before) {
    for (JsonNode e : before == null ? JsonNodeFactory.instance.arrayNode() : before.path("_sideEffects")) {
      Ref r = Ref.parse(e.path("ref").asText());
      if (r != null && e.path("before").isObject()) useCase.restore(user, r.table, r.id, (ObjectNode) e.get("before"));
    }
    Ref r = Ref.parse(recordRef);
    if (r == null) return;
    if (before == null || before.path("_created").asBoolean(false)) {
      useCase.remove(user, r.table, r.id);
    } else if (before.isObject()) {
      ObjectNode fields = ((ObjectNode) before).deepCopy();
      fields.properties().removeIf(e -> e.getKey().startsWith("_"));
      useCase.restore(user, r.table, r.id, fields);
    }
    audit.record(user, ActorType.USER, user, "cato.undo", r.id.toString(), null);
  }

  public Optional<String> describe(UUID user, String recordRef) {
    Ref r = Ref.parse(recordRef);
    if (r == null) return Optional.empty();
    return records.get(r.table.table, user, r.id).map(row -> summary(r.table, row));
  }

  public record Ref(CatoTable table, UUID id) {
    public static Ref parse(String ref) {
      if (ref == null) return null;
      int colon = ref.indexOf(':');
      if (colon < 0) return null;
      Optional<CatoTable> t = CatoTable.byTable(ref.substring(0, colon));
      try {
        return t.map(table -> new Ref(table, UUID.fromString(ref.substring(colon + 1)))).orElse(null);
      } catch (IllegalArgumentException e) {
        return null;
      }
    }
  }

  // ── Forms ───────────────────────────────────────────────────────────────────

  /**
   * A Cato form card for the chat: the table's fields with what is known filled in. The client
   * saves it to {@code /api/cato/<path>} (or the row, when {@code rowId} is given) on Save.
   */
  public UiAction formCard(UUID user, CatoTable t, ObjectNode values, UUID rowId, String title, String intro) {
    ObjectNode p = Json.obj();
    p.put("id", UUID.randomUUID().toString());
    p.put("path", t.path);
    p.put("noun", t.noun);
    p.put("title", title != null ? title : (rowId == null ? "Add to Work: " : "Change in Work: ") + t.noun);
    if (intro != null) p.put("intro", intro);
    if (rowId != null) p.put("rowId", rowId.toString());
    p.put("single", t.single);
    p.set("values", values);
    p.set("fields", fieldsOf(t));
    return new UiAction(FORM_ACTION, p);
  }

  /** A table's form fields for the client: name, label, type, required, the choices of an enum. */
  public static ArrayNode fieldsOf(CatoTable t) {
    ArrayNode fields = Json.mapper().createArrayNode();
    for (CatoField f : t.fields.values()) {
      if (f.name().equals("parentPositionId")) continue;
      ObjectNode n = fields.addObject().put("name", f.name()).put("label", f.label())
          .put("type", f.type().name().toLowerCase(Locale.ROOT)).put("required", f.required());
      if (f.max() > 0) n.put("max", f.max());
      if (!f.values().isEmpty()) n.set("values", Json.mapper().valueToTree(f.values()));
    }
    return fields;
  }

  public List<ObjectNode> currentJobs(UUID user) {
    return records.list(CatoTable.POSITION.table, user, Map.of()).stream()
        .filter(j -> !j.hasNonNull("endMonth"))
        .sorted(CatoRecordsUseCase.NEWEST_JOB_FIRST).toList();
  }

  // ── Words ───────────────────────────────────────────────────────────────────

  /** One line for the chip: "Certifications: AWS Solutions Architect – Associate". */
  public static String summary(CatoTable t, JsonNode v) {
    String what = switch (t) {
      case PROFILE -> {
        List<String> parts = new ArrayList<>();
        v.fieldNames().forEachRemaining(f -> {
          CatoField field = CatoTable.PROFILE.fields.get(f);
          if (field != null && !v.get(f).isNull() && !(v.get(f).isArray() && v.get(f).isEmpty())) {
            parts.add(field.label().toLowerCase(Locale.ROOT));
          }
        });
        yield parts.isEmpty() ? "updated" : String.join(", ", parts);
      }
      case POSITION -> v.path("title").asText("Job") + " at " + v.path("employer").asText("?")
          + (text(v, "startMonth") == null ? "" : " (from " + label(text(v, "startMonth")) + ")");
      case COMPENSATION -> v.path("kind").asText("ctc").toUpperCase(Locale.ROOT) + " " + rupees(v.path("amount"));
      case EDUCATION -> join(v.path("degree").asText(""), v.path("institute").asText(""), ", ");
      case SKILL -> v.path("name").asText() + (text(v, "level") == null ? "" : " (" + text(v, "level") + ")");
      case CERTIFICATION -> v.path("name").asText()
          + (text(v, "expiresOn") == null ? "" : ", valid to " + text(v, "expiresOn"));
      case PROJECT -> v.path("name").asText();
      case ACHIEVEMENT -> v.path("title").asText() + (text(v, "onDate") == null ? "" : " (" + text(v, "onDate") + ")");
      case GOAL -> v.path("title").asText() + (text(v, "targetDate") == null ? "" : " by " + text(v, "targetDate"))
          + ("met".equals(text(v, "status")) ? " (met)" : "");
      case GOAL_MILESTONE -> v.path("title").asText();
      case GOAL_CHECKIN -> "check-in " + v.path("onDate").asText("");
      case LEARNING -> v.path("title").asText() + (text(v, "status") == null ? "" : " (" + text(v, "status") + ")");
      case CONTACT -> v.path("name").asText() + (text(v, "company") == null ? "" : " (" + text(v, "company") + ")");
      case APPLICATION -> v.path("role").asText() + " at " + v.path("company").asText()
          + (text(v, "stage") == null ? "" : ", " + text(v, "stage"));
      case CONTACT_TOUCH -> v.path("kind").asText("meeting") + " on " + v.path("onDate").asText("");
      case MEETING -> v.path("title").asText("Meeting");
      case APPLICATION_EVENT -> v.path("kind").asText("note").replace('_', ' ')
          + (text(v, "roundName") == null ? "" : " " + text(v, "roundName")) + " on " + v.path("onDate").asText("");
      case CV_VERSION -> v.path("name").asText();
      case DOCUMENT -> v.path("title").asText();
      case REVIEW -> v.path("kind").asText("feedback_received").replace('_', ' ')
          + (text(v, "personName") == null ? "" : " with " + text(v, "personName"))
          + (text(v, "onDate") == null ? "" : " on " + text(v, "onDate"));
    };
    return t.label + ": " + what;
  }

  private static String join(String a, String b, String sep) {
    if (a.isBlank()) return b;
    if (b.isBlank()) return a;
    return a + sep + b;
  }

  /** "2026-11-01" as "Nov 2026". */
  public static String label(String month) {
    YearMonth ym = YearMonth.parse(month.substring(0, 7));
    return ym.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH) + " " + ym.getYear();
  }

  /** 2400000 as "₹24,00,000". */
  public static String rupees(JsonNode amount) {
    if (amount == null || !amount.isNumber() && !amount.isTextual()) return "";
    java.math.BigDecimal d = new java.math.BigDecimal(amount.asText()).setScale(0, java.math.RoundingMode.HALF_UP);
    String s = d.toPlainString();
    if (s.length() <= 3) return "₹" + s;
    String last3 = s.substring(s.length() - 3);
    String rest = s.substring(0, s.length() - 3);
    StringBuilder sb = new StringBuilder();
    for (int i = rest.length(); i > 0; i -= 2) sb.insert(0, (i - 2 > 0 ? "," : "") + rest.substring(Math.max(0, i - 2), i));
    return "₹" + sb + "," + last3;
  }

  static String ref(CatoTable t, JsonNode row) {
    return t.table + ":" + row.path("id").asText();
  }

  private static String text(JsonNode v, String f) {
    JsonNode n = v.get(f);
    return n == null || n.isNull() || n.asText().isBlank() ? null : n.asText();
  }

  private static boolean same(JsonNode a, JsonNode b, String f) {
    return text(a, f) != null && text(b, f) != null && norm(text(a, f)).equals(norm(text(b, f)));
  }

  private static boolean sameOrMissing(JsonNode a, JsonNode b, String f) {
    return text(a, f) == null || text(b, f) == null || norm(text(a, f)).equals(norm(text(b, f)));
  }

  static String norm(String s) {
    return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}+#]+", " ").strip();
  }

  /** "Zoho Corporation Pvt. Ltd." and "Zoho" are one employer. */
  public static boolean sameCompany(String a, String b) {
    return companyKey(a).equals(companyKey(b));
  }

  private static String companyKey(String s) {
    List<String> words = new ArrayList<>(List.of(norm(s).split(" ")));
    while (words.size() > 1 && COMPANY_WORDS.contains(words.get(words.size() - 1))) words.remove(words.size() - 1);
    return String.join(" ", words);
  }

  private static boolean equal(JsonNode a, JsonNode b) {
    if (a == null || a.isNull()) return b == null || b.isNull();
    if (b == null || b.isNull()) return false;
    if (a.isNumber() && b.isNumber()) return a.decimalValue().compareTo(b.decimalValue()) == 0;
    if (a.isTextual() && b.isTextual()) {
      if (a.asText().equals(b.asText())) return true;
      if (a.asText().length() > 18 && a.asText().charAt(10) == 'T' && b.asText().length() > 18 && b.asText().charAt(10) == 'T') {
        try {
          return java.time.OffsetDateTime.parse(a.asText()).isEqual(java.time.OffsetDateTime.parse(b.asText()));
        } catch (java.time.format.DateTimeParseException notTimes) {
          return false;
        }
      }
      return false;
    }
    return a.equals(b);
  }

  public static LocalDate today() {
    return LocalDate.now(ZONE);
  }
}
