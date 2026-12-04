package com.jizza.platform.usecase.cato.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.autonomy.ActionTypeSource;
import com.jizza.engine.api.chat.ChatScope;
import com.jizza.engine.api.dto.AgentDto;
import com.jizza.engine.api.enums.ActionType;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.orchestrator.UiAction;
import com.jizza.engine.api.structure.SlotWriteResult;
import com.jizza.engine.api.structure.Structures;
import com.jizza.engine.api.tool.JsonSchemas;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.tool.ToolProvider;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.tool.ToolSpec;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.records.CatoField;
import com.jizza.platform.usecase.cato.records.CatoRecordsUseCase;
import com.jizza.platform.usecase.cato.records.CatoTable;
import com.jizza.platform.usecase.cato.structure.CatoStructure;
import com.jizza.platform.usecase.cato.structure.CatoWriter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Cato's own tools for the Work record (spec 7). Only the built-in agent with key
 * {@code professional} gets them, and only while {@code jizza.professional.enabled} is on.
 */
@Component
public class CatoToolProvider implements ToolProvider, ActionTypeSource {

  public static final String FIND = "cato_find";
  public static final String SAVE = "cato_save";
  public static final String SHOW_FORM = "cato_show_form";
  public static final String OPEN_SCREEN = "cato_open_screen";
  public static final String SKILL_GAP = "cato_skill_gap";
  public static final String APPRAISAL = "cato_appraisal_pack";
  public static final String SKILLS_MAP = "cato_skills_map";
  public static final String BUILD_CV = "cato_build_cv";
  public static final String PREPARE = "cato_prepare";
  public static final String MEETINGS = "cato_meetings";

  static final List<String> VIEWS = List.of("home", "profile", "experience", "education", "skills", "certifications",
      "projects", "goals", "reviews", "appraisal", "jobs", "cv", "people", "documents", "meetings", "import");

  static final Map<String, ActionType> TYPES = Map.of(FIND, ActionType.READ, SAVE, ActionType.DRAFT,
      SHOW_FORM, ActionType.DRAFT, OPEN_SCREEN, ActionType.DRAFT, SKILL_GAP, ActionType.READ,
      APPRAISAL, ActionType.READ, SKILLS_MAP, ActionType.READ, BUILD_CV, ActionType.DRAFT, PREPARE, ActionType.READ, MEETINGS, ActionType.READ);

  private final AgentDirectory agents;
  private final ObjectProvider<CatoRecordsUseCase> records;
  private final ObjectProvider<CatoWriter> writer;
  private final ObjectProvider<Structures> structures;
  private final ObjectProvider<com.jizza.platform.usecase.cato.insights.CatoInsightsUseCase> insights;
  private final boolean enabled;
  private final List<ToolSpec> specs;
  private ObjectProvider<com.jizza.platform.usecase.cato.jobs.CatoCvService> cv;
  private ObjectProvider<com.jizza.platform.usecase.cato.jobs.CatoPrepService> prep;
  private ObjectProvider<com.jizza.platform.usecase.cato.people.CatoMeetingService> meetings;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setMeetings(ObjectProvider<com.jizza.platform.usecase.cato.people.CatoMeetingService> meetings) {
    this.meetings = meetings;
  }

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setJobSearch(ObjectProvider<com.jizza.platform.usecase.cato.jobs.CatoCvService> cv,
                           ObjectProvider<com.jizza.platform.usecase.cato.jobs.CatoPrepService> prep) {
    this.cv = cv;
    this.prep = prep;
  }

  public CatoToolProvider(AgentDirectory agents, ObjectProvider<CatoRecordsUseCase> records,
                          ObjectProvider<CatoWriter> writer, ObjectProvider<Structures> structures,
                          ObjectProvider<com.jizza.platform.usecase.cato.insights.CatoInsightsUseCase> insights,
                          @Value("${jizza.professional.enabled:false}") boolean enabled) {
    this.insights = insights;
    this.agents = agents;
    this.records = records;
    this.writer = writer;
    this.structures = structures;
    this.enabled = enabled;
    List<String> kinds = CatoWriter.KINDS.stream().map(CatoWriter::slotName).toList();
    StringBuilder fields = new StringBuilder("Fields by kind. ");
    for (CatoTable t : CatoWriter.KINDS) {
      fields.append(CatoWriter.slotName(t)).append(": ");
      fields.append(String.join(", ", t.fields.values().stream()
          .filter(f -> f.type() != CatoField.Type.REF || t == CatoTable.COMPENSATION)
          .map(f -> f.name() + " (" + f.hint() + ")").toList()));
      if (t == CatoTable.CERTIFICATION) fields.append(", validYears (whole number of years)");
      if (t == CatoTable.APPLICATION) fields.append(", referrerName (who referred them)");
      if (t == CatoTable.APPLICATION_EVENT) fields.append(", company, role (to find the application)");
      if (t == CatoTable.CONTACT_TOUCH) fields.append(", contactName, company (the person)");
      if (t == CatoTable.MEETING) fields.append(", onDate (YYYY-MM-DD), with (list of names), actionItems (list)");
      fields.append(". ");
    }
    ObjectNode kind = enumOf("Which kind of row", kinds);
    this.specs = List.of(
        new ToolSpec(FIND, "Read the user's Work record: their profile, jobs (newest first, with ids), "
            + "pay, education, skills or certifications, exactly as stored. Optional text filters rows "
            + "by any word. Quote what it holds; never add facts of your own.",
            JsonSchemas.object(props("kind", kind, "text", JsonSchemas.string("Optional words to look for")),
                List.of("kind")), false, false),
        new ToolSpec(SAVE, "Save one row the user told you about into their Work record, with the "
            + "record's own rules: it matches an existing row (same employer and start month, same "
            + "skill name, same certificate and issuer) and changes only what they stated; a new job "
            + "ends the open one the month before; a new title at the same employer is a promotion "
            + "step. Pay is never saved here: it comes back as a form for the user to save. Fill only "
            + "values the user stated. The user sees a chip with Undo. " + fields,
            JsonSchemas.object(props("kind", kind,
                "values", JsonSchemas.objectSchema("The row's values, by field")), List.of("kind", "values")),
            false, false),
        new ToolSpec(SHOW_FORM, "Put a Work form in the chat, filled in with what you know, for the user "
            + "to check and save: use it for pay, or when the user wants to fill a row in themselves. "
            + "Give rowId (from cato_find) to change an existing row. Nothing is saved until they press "
            + "Save. Say in a sentence what to check, then end your turn.",
            JsonSchemas.object(props("kind", kind,
                "rowId", JsonSchemas.string("Optional: the row to change"),
                "title", JsonSchemas.string("Optional heading"),
                "values", JsonSchemas.objectSchema("What you know, by field")), List.of("kind")), false, false),
        new ToolSpec(OPEN_SCREEN, "Give the user a link card to a view of the Work page. Changes nothing.",
            JsonSchemas.object(props("view", enumOf("The view to open", VIEWS)), List.of("view")), false, false),
        new ToolSpec(SKILLS_MAP, "The user's skills with months of use counted from the jobs and projects that "
            + "list them (overlaps counted once), last used, and where. Quote the numbers; never estimate your own.",
            JsonSchemas.object(props(), List.of()), false, false),
        new ToolSpec(SKILL_GAP, "For one career goal (its id from cato_find kind goal): each skill it needs as "
            + "have, partial or missing against the user's skills and where they used them, with learning that "
            + "covers it. Suggest learning only as ideas the user may add; never claim what employers want "
            + "without a source.",
            JsonSchemas.object(props("goalId", JsonSchemas.string("The goal's id")), List.of("goalId")), false, false),
        new ToolSpec(APPRAISAL, "The appraisal pack for a period: achievements, projects, certificates, learning "
            + "finished, feedback and goals met, from the record only, with a plain-text version. Use it for "
            + "self-reviews and brag documents; add nothing that is not in it.",
            JsonSchemas.object(props("from", JsonSchemas.string("Start date, YYYY-MM-DD"),
                "to", JsonSchemas.string("End date, YYYY-MM-DD")), List.of("from", "to")), false, false),
        new ToolSpec(BUILD_CV, "Build and keep a CV version from the Work record only, ordered for a job when "
            + "the user gives its description. Every line comes from the record; the result also lists which "
            + "requirement lines the record backs and which it does not. Never add a skill, number or line the "
            + "record does not hold: tell the user what is not backed instead. The user edits it on the Work page.",
            JsonSchemas.object(props("target", JsonSchemas.string("Optional: the role or company it is for"),
                "description", JsonSchemas.string("Optional: the pasted job description"),
                "name", JsonSchemas.string("Optional: a name for this version")), List.of()), false, false),
        new ToolSpec(PREPARE, "Prep from the record. With applicationId (from cato_find kind application): "
            + "interview prep, requirement lines backed or not, STAR outlines from the user's own projects and wins "
            + "(parts marked Add are missing; ask the user, never fill them in), rounds so far, people they know "
            + "there. With meetingId (from cato_meetings): who is coming with their last note, open action items "
            + "with them, the linked project.",
            JsonSchemas.object(props("applicationId", JsonSchemas.string("An application's id"),
                "meetingId", JsonSchemas.string("A meeting's id")), List.of()), false, false),
        new ToolSpec(MEETINGS, "The user's work meetings from today for a week: reads their calendar connector "
            + "first (times, titles and attendees only), then lists meetings with ids and whether notes exist. "
            + "Never accept, decline or change a calendar event.",
            JsonSchemas.object(props(), List.of()), false, false));
  }

  @Override
  public List<ToolSpec> toolsFor(UUID agentId) {
    return cato(agentId).isPresent() ? specs : List.of();
  }

  @Override
  public boolean supports(UUID agentId, String toolName) {
    return TYPES.containsKey(toolName) && cato(agentId).isPresent();
  }

  @Override
  public boolean redactArguments(String toolName) {
    return true;
  }

  @Override
  public Optional<ActionType> actionTypeOf(UUID agentId, String toolRef) {
    return Optional.ofNullable(TYPES.get(toolRef));
  }

  @Override
  public ToolResult invoke(UUID agentId, ToolCall call) {
    Optional<AgentDto> cato = cato(agentId);
    if (cato.isEmpty()) return ToolResult.error("Only Cato has the Work record tools");
    UUID user = cato.get().userId();
    JsonNode args = call.args() == null ? Json.obj() : call.args();
    try {
      return switch (call.name()) {
        case FIND -> ToolResult.ok(find(user, table(args), args.path("text").asText("")));
        case SAVE -> save(user, table(args), args.path("values"));
        case SHOW_FORM -> showForm(user, table(args), args);
        case OPEN_SCREEN -> ToolResult.ok(openScreen(args.path("view").asText("home")));
        case SKILLS_MAP -> ToolResult.ok(insights.getObject().skillsMap(user));
        case SKILL_GAP -> ToolResult.ok(insights.getObject().gap(user, goalId(args)));
        case APPRAISAL -> ToolResult.ok(insights.getObject().appraisal(user, args.path("from").asText(null),
            args.path("to").asText(null)));
        case BUILD_CV -> ToolResult.ok(buildCv(user, args));
        case PREPARE -> ToolResult.ok(args.hasNonNull("meetingId")
            ? meetings.getObject().prep(user, id(args, "meetingId"))
            : prep.getObject().prepare(user, id(args, "applicationId")));
        case MEETINGS -> ToolResult.ok(meetings(user));
        default -> ToolResult.error("Unknown tool " + call.name());
      };
    } catch (ValidationException | com.jizza.engine.api.error.NotFoundException bad) {
      return ToolResult.error(bad.getMessage());
    }
  }

  private JsonNode meetings(UUID user) {
    var svc = meetings.getObject();
    java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
    var sync = svc.sync(user, today);
    ObjectNode out = Json.obj().put("calendarsRead", sync.calendars());
    if (sync.calendars() == 0) out.put("note", "No calendar connector with list_events is connected; only meetings added by hand show.");
    if (!sync.problems().isEmpty()) out.set("problems", Json.toNode(sync.problems()));
    ArrayNode rows = out.putArray("meetings");
    java.time.Instant from = today.atStartOfDay(java.time.ZoneId.of("Asia/Kolkata")).toInstant();
    for (ObjectNode m : svc.upcoming(user, from, 7)) {
      ObjectNode n = rows.addObject().put("id", m.path("id").asText()).put("title", m.path("title").asText())
          .put("startsAt", m.path("startsAt").asText()).put("hasNotes", m.hasNonNull("notes"));
      ArrayNode who = n.putArray("attendees");
      m.path("attendees").forEach(a -> who.add(a.path("name").asText(a.path("email").asText(""))));
    }
    return out;
  }

  private JsonNode buildCv(UUID user, JsonNode args) {
    ObjectNode row = cv.getObject().build(user, args, "cato");
    ObjectNode out = Json.obj().put("id", row.path("id").asText()).put("name", row.path("name").asText());
    JsonNode content = row.path("content");
    out.put("text", com.jizza.platform.usecase.cato.jobs.CatoCvService.plainText(content));
    if (content.has("match")) out.set("match", content.get("match"));
    out.put("url", "/career?view=cv&id=" + row.path("id").asText());
    out.put("note", "Saved as a CV version. Give the user the link to edit it; mention lines not backed.");
    return out;
  }

  private static UUID id(JsonNode args, String field) {
    try {
      return UUID.fromString(args.path(field).asText());
    } catch (IllegalArgumentException e) {
      throw new ValidationException(field + " must be an id from cato_find");
    }
  }

  private static UUID goalId(JsonNode args) {
    try {
      return UUID.fromString(args.path("goalId").asText());
    } catch (IllegalArgumentException e) {
      throw new ValidationException("goalId must be a goal's id from cato_find");
    }
  }

  private static CatoTable table(JsonNode args) {
    return CatoWriter.bySlotName(args.path("kind").asText())
        .orElseThrow(() -> new ValidationException("kind must be one of "
            + String.join(", ", CatoWriter.KINDS.stream().map(CatoWriter::slotName).toList())));
  }

  private JsonNode find(UUID user, CatoTable t, String text) {
    ObjectNode out = Json.obj().put("kind", CatoWriter.slotName(t));
    if (t.single) {
      out.set("profile", records.getObject().profile(user));
      return out;
    }
    String q = text.strip().toLowerCase(Locale.ROOT);
    ArrayNode rows = out.putArray("rows");
    for (ObjectNode r : records.getObject().list(user, t)) {
      if (!q.isEmpty() && !r.toString().toLowerCase(Locale.ROOT).contains(q)) continue;
      ObjectNode copy = r.deepCopy();
      copy.remove(List.of("userId", "createdAt", "normalizedName"));
      rows.add(copy);
    }
    if (rows.isEmpty()) out.put("note", "Nothing on file yet.");
    return out;
  }

  private ToolResult save(UUID user, CatoTable t, JsonNode values) {
    if (!values.isObject()) return ToolResult.error("values must be an object");
    Structures s = structures.getIfAvailable();
    String slot = CatoStructure.AGENT_KEY + "." + CatoWriter.slotName(t);
    if (s == null) return ToolResult.error("Saving is not available");
    var outcome = s.write(user, new com.jizza.engine.api.structure.SlotWrite(slot, (ObjectNode) values,
        CatoWriter.summary(t, values), null, false), com.jizza.engine.api.memory.Actor.system());
    SlotWriteResult r = outcome.result();
    ObjectNode out = Json.obj().put("status", r.status().name().toLowerCase(Locale.ROOT));
    if (r.summary() != null) out.put("summary", r.summary());
    switch (r.status()) {
      case SAVED, UPDATED -> {
        if (outcome.chip() != null) ChatScope.record(outcome.chip());
        out.put("note", "Saved. The user sees a chip with Undo; say what you saved in one line.");
      }
      case DUPLICATE -> out.put("note", "Already in the record; nothing changed.");
      case NEEDS_CONFIRM -> {
        ChatScope.record(r.form());
        out.put("note", "Shown as a form in the chat. It is saved only when the user presses Save.");
      }
      case REJECTED -> {
        out.put("reason", r.reason());
        return ToolResult.error("Not saved: " + r.reason());
      }
    }
    return ToolResult.ok(out);
  }

  private ToolResult showForm(UUID user, CatoTable t, JsonNode args) {
    if (ChatScope.current().isEmpty()) {
      return ToolResult.error("There is no chat to show a form in. Point the user to the Work page instead.");
    }
    UUID rowId = null;
    if (args.hasNonNull("rowId")) {
      try {
        rowId = UUID.fromString(args.get("rowId").asText());
      } catch (IllegalArgumentException e) {
        return ToolResult.error("rowId must be an id from cato_find");
      }
      records.getObject().get(user, t, rowId);
    }
    ObjectNode values = Json.obj();
    ArrayNode dropped = Json.mapper().createArrayNode();
    JsonNode given = args.path("values");
    if (given.isObject()) {
      given.fields().forEachRemaining(e -> {
        CatoField f = t.fields.get(e.getKey());
        if (f == null) {
          dropped.add(e.getKey() + ": not a field of this form");
          return;
        }
        try {
          JsonNode v = f.clean(e.getValue());
          if (!v.isNull()) values.set(f.name(), v);
        } catch (ValidationException bad) {
          dropped.add(bad.getMessage());
        }
      });
    }
    if (t == CatoTable.COMPENSATION && !values.has("positionId") && rowId == null) {
      writer.getObject().currentJobs(user).stream().findFirst()
          .ifPresent(j -> values.put("positionId", j.path("id").asText()));
    }
    UiAction card = writer.getObject().formCard(user, t, values, rowId,
        args.hasNonNull("title") ? args.get("title").asText() : null, null);
    ChatScope.record(card);
    ObjectNode out = Json.obj().put("shown", true).put("note", "The form is in the chat. Say in a sentence "
        + "what the user should check, then end your turn. It is saved only when they press Save.");
    if (!dropped.isEmpty()) out.set("leftOut", dropped);
    return ToolResult.ok(out);
  }

  private static JsonNode openScreen(String view) {
    if (!VIEWS.contains(view)) throw new ValidationException("view must be one of " + String.join(", ", VIEWS));
    return Json.obj().put("type", "link").put("label", "Open Work: " + view).put("url", "/career?view=" + view);
  }

  private Optional<AgentDto> cato(UUID agentId) {
    if (!enabled || agentId == null) return Optional.empty();
    return agents.byId(agentId).filter(a -> CatoStructure.AGENT_KEY.equals(a.key()));
  }

  private static Map<String, JsonNode> props(Object... pairs) {
    Map<String, JsonNode> map = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], (JsonNode) pairs[i + 1]);
    return map;
  }

  private static ObjectNode enumOf(String description, List<String> values) {
    ObjectNode node = JsonSchemas.string(description);
    ArrayNode allowed = node.putArray("enum");
    values.forEach(allowed::add);
    return node;
  }
}
