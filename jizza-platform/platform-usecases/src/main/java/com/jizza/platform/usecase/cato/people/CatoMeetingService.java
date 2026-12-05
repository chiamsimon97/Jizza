package com.jizza.platform.usecase.cato.people;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.cato.CatoRecords;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.mcp.McpServerDto;
import com.jizza.engine.api.mcp.McpServers;
import com.jizza.engine.api.mcp.McpToolDto;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.scheduler.SchedulerService;
import com.jizza.engine.api.scheduler.TaskSpec;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import com.jizza.platform.usecase.cato.records.CatoField;
import com.jizza.platform.usecase.cato.records.CatoRecordsUseCase;
import com.jizza.platform.usecase.cato.records.CatoTable;
import com.jizza.platform.usecase.cato.structure.CatoStructure;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Work meetings (spec 4.2 item 12, 5.5, 6.4): the week's events from the user's own calendar
 * connector (times, title and attendees only; Cato never accepts, declines or changes an event),
 * attendees matched to contacts, meeting prep, and action items the user can turn into tasks.
 */
@Service
public class CatoMeetingService {

  private static final Logger log = LoggerFactory.getLogger(CatoMeetingService.class);
  static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
  /** How far ahead a sync reads. */
  static final int DAYS_AHEAD = 7;
  static final int MAX_ITEMS = 50;

  private final CatoRecordsUseCase records;
  private final CatoRecords store;
  private final McpServers servers;
  private final WorkspaceDirectory workspaces;
  private final SchedulerService scheduler;
  private final AgentDirectory agents;

  public CatoMeetingService(CatoRecordsUseCase records, CatoRecords store, McpServers servers,
                            WorkspaceDirectory workspaces, SchedulerService scheduler, AgentDirectory agents) {
    this.records = records;
    this.store = store;
    this.servers = servers;
    this.workspaces = workspaces;
    this.scheduler = scheduler;
    this.agents = agents;
  }

  public record SyncResult(int calendars, int added, int updated, List<String> problems) {}

  // ── Calendar ────────────────────────────────────────────────────────────────

  /** Reads today and the next week from each of the user's calendar connectors. */
  @Transactional
  public SyncResult sync(UUID user, LocalDate from) {
    if (!records.enabled()) throw new NotFoundException("Work record", "professional");
    int calendars = 0;
    int added = 0;
    int updated = 0;
    List<String> problems = new ArrayList<>();
    List<ObjectNode> contacts = store.list(CatoTable.CONTACT.table, user, Map.of());
    for (McpServerDto s : ownServers(user)) {
      Optional<McpToolDto> tool = listTool(s);
      if (tool.isEmpty()) continue;
      calendars++;
      ObjectNode args = Json.obj()
          .put("startTime", from.atStartOfDay().toString())
          .put("endTime", from.plusDays(DAYS_AHEAD).atStartOfDay().toString())
          .put("timeZone", INDIA.getId()).put("pageSize", 100);
      ToolResult r;
      try {
        r = servers.call(s.id(), tool.get().name(), args);
      } catch (RuntimeException e) {
        log.warn("Calendar read failed for user {} server {}: {}", user, s.id(), e.getClass().getSimpleName());
        problems.add(s.name() + " didn't answer.");
        continue;
      }
      if (!r.ok()) {
        problems.add(s.name() + ": " + (r.error() == null ? "the calendar didn't answer." : r.error()));
        continue;
      }
      for (JsonNode e : events(parsed(r.output()))) {
        ObjectNode m = meetingOf(e, contacts);
        if (m == null) continue;
        String ext = m.remove("externalId").asText();
        Optional<ObjectNode> found = store.list(CatoTable.MEETING.table, user,
            Map.of("calendarSource", s.id().toString(), "externalId", ext)).stream().findFirst();
        if (found.isEmpty()) {
          m.put("calendarSource", s.id().toString()).put("externalId", ext).put("source", "import");
          store.insert(CatoTable.MEETING.table, user, CatoRecordsUseCase.storable(m));
          added++;
        } else {
          ObjectNode diff = Json.obj();
          ObjectNode cur = found.get();
          if (!m.path("title").asText().equals(cur.path("title").asText())) diff.set("title", m.get("title"));
          if (!sameInstant(m.path("startsAt").asText(null), cur.path("startsAt").asText(null))) diff.set("startsAt", m.get("startsAt"));
          if (!sameInstant(m.path("endsAt").asText(null), cur.path("endsAt").asText(null))) diff.set("endsAt", m.get("endsAt"));
          if (!m.path("attendees").equals(cur.path("attendees"))) diff.put("attendees", m.get("attendees").toString());
          if (!diff.isEmpty()) {
            store.update(CatoTable.MEETING.table, user, UUID.fromString(cur.path("id").asText()), diff);
            updated++;
          }
        }
      }
    }
    return new SyncResult(calendars, added, updated, problems);
  }

  private static boolean sameInstant(String a, String b) {
    if (a == null || b == null) return a == null && b == null;
    return java.time.OffsetDateTime.parse(a).isEqual(java.time.OffsetDateTime.parse(b));
  }

  /** The user's own enabled servers in their personal workspace. */
  private List<McpServerDto> ownServers(UUID user) {
    UUID ws = workspaces.personalWorkspaceOf(user);
    if (ws == null) return List.of();
    return servers.list(ws).stream().filter(s -> user.equals(s.userId()) && s.enabled()).toList();
  }

  /** A calendar's list-events tool (Google Calendar's list_events, or one named like it). */
  static Optional<McpToolDto> listTool(McpServerDto s) {
    if (s.tools() == null) return Optional.empty();
    return s.tools().stream().filter(McpToolDto::enabled)
        .filter(t -> t.name().equals("list_events") || t.name().endsWith("__list_events") || t.name().equals("list-events"))
        .findFirst();
  }

  static JsonNode parsed(JsonNode answer) {
    if (answer == null || !answer.isTextual()) return answer;
    try {
      return Json.mapper().readTree(answer.asText());
    } catch (Exception notJson) {
      return null;
    }
  }

  static List<JsonNode> events(JsonNode body) {
    List<JsonNode> out = new ArrayList<>();
    if (body == null) return out;
    JsonNode list = body.isArray() ? body : body.has("events") ? body.get("events") : body.path("items");
    list.forEach(out::add);
    return out;
  }

  /** One calendar event as a meeting row; null for all-day, cancelled or unreadable events. */
  static ObjectNode meetingOf(JsonNode e, List<ObjectNode> contacts) {
    String id = text(e, "id", "eventId");
    String title = text(e, "summary", "title");
    String start = time(e, "start", "startTime");
    if (id == null || start == null || "cancelled".equalsIgnoreCase(e.path("status").asText())) return null;
    String end = time(e, "end", "endTime");
    ObjectNode m = Json.obj().put("externalId", id.length() > 300 ? id.substring(0, 300) : id)
        .put("title", title == null ? "Meeting" : title.length() > 300 ? title.substring(0, 300) : title);
    try {
      m.put("startsAt", CatoField.instant("Starts", start));
      if (end != null) m.put("endsAt", CatoField.instant("Ends", end));
    } catch (ValidationException bad) {
      return null;
    }
    ArrayNode people = m.putArray("attendees");
    for (JsonNode a : e.path("attendees")) {
      if (a.path("self").asBoolean() || a.path("resource").asBoolean()) continue;
      String email = text(a, "email");
      String name = text(a, "displayName", "name");
      ObjectNode p = people.addObject();
      if (name != null) p.put("name", name);
      if (email != null) p.put("email", email);
      match(contacts, name, email).ifPresent(c -> p.put("contactId", c.path("id").asText()));
      if (people.size() >= 50) break;
    }
    return m;
  }

  /** A contact with this email, or else this name (without case). */
  static Optional<ObjectNode> match(List<ObjectNode> contacts, String name, String email) {
    if (email != null) {
      for (ObjectNode c : contacts) if (email.equalsIgnoreCase(c.path("email").asText())) return Optional.of(c);
    }
    if (name != null) {
      for (ObjectNode c : contacts) if (name.strip().equalsIgnoreCase(c.path("name").asText().strip())) return Optional.of(c);
    }
    return Optional.empty();
  }

  private static String time(JsonNode e, String obj, String flat) {
    JsonNode o = e.path(obj);
    if (o.isObject()) {
      if (o.hasNonNull("dateTime")) return o.get("dateTime").asText();
      return null; // all-day
    }
    if (o.isTextual() && o.asText().length() > 10) return o.asText();
    String f = text(e, flat);
    return f != null && f.length() > 10 ? f : null;
  }

  private static String text(JsonNode n, String... fields) {
    for (String f : fields) if (n.hasNonNull(f) && !n.get(f).asText().isBlank()) return n.get(f).asText().strip();
    return null;
  }

  /** Meetings from a moment for some days, soonest first. */
  @Transactional(readOnly = true)
  public List<ObjectNode> upcoming(UUID user, Instant from, int days) {
    Instant to = from.plus(java.time.Duration.ofDays(days));
    return records.list(user, CatoTable.MEETING).stream()
        .filter(m -> {
          Instant at = java.time.OffsetDateTime.parse(m.path("startsAt").asText()).toInstant();
          return !at.isBefore(from) && at.isBefore(to);
        })
        .sorted(Comparator.comparing((ObjectNode m) -> java.time.OffsetDateTime.parse(m.path("startsAt").asText()).toInstant()))
        .toList();
  }

  // ── Prep ────────────────────────────────────────────────────────────────────

  /** Who is coming (with their last note), open action items with them, and the linked project. */
  @Transactional(readOnly = true)
  public ObjectNode prep(UUID user, UUID meetingId) {
    ObjectNode m = records.get(user, CatoTable.MEETING, meetingId);
    List<ObjectNode> contacts = store.list(CatoTable.CONTACT.table, user, Map.of());
    List<ObjectNode> touches = store.list(CatoTable.CONTACT_TOUCH.table, user, Map.of());
    List<ObjectNode> meetings = store.list(CatoTable.MEETING.table, user, Map.of());
    ObjectNode out = Json.obj();
    out.putObject("meeting").put("id", m.path("id").asText()).put("title", m.path("title").asText())
        .put("startsAt", m.path("startsAt").asText());
    ArrayNode people = out.putArray("people");
    List<String> ids = new ArrayList<>();
    for (JsonNode a : m.path("attendees")) {
      Optional<ObjectNode> c = a.hasNonNull("contactId")
          ? contacts.stream().filter(x -> x.path("id").asText().equals(a.get("contactId").asText())).findFirst()
          : match(contacts, a.path("name").asText(null), a.path("email").asText(null));
      ObjectNode p = people.addObject().put("name", c.map(x -> x.path("name").asText()).orElse(a.path("name").asText(a.path("email").asText(""))));
      if (c.isEmpty()) {
        p.put("known", false);
        continue;
      }
      ObjectNode contact = c.get();
      String cid = contact.path("id").asText();
      ids.add(cid);
      p.put("known", true).put("contactId", cid);
      for (String f : List.of("company", "role", "relation", "lastContactOn")) if (contact.hasNonNull(f)) p.set(f, contact.get(f));
      touches.stream().filter(t -> cid.equals(t.path("contactId").asText()) && t.hasNonNull("note"))
          .max(Comparator.comparing((ObjectNode t) -> t.path("onDate").asText()).thenComparing(t -> t.path("createdAt").asText()))
          .ifPresentOrElse(t -> p.putObject("lastNote").put("on", t.path("onDate").asText()).put("note", t.path("note").asText()),
              () -> { if (contact.hasNonNull("notes")) p.putObject("lastNote").put("note", contact.get("notes").asText()); });
    }
    ArrayNode open = out.putArray("openActionItems");
    for (ObjectNode other : meetings) {
      if (other.path("id").asText().equals(m.path("id").asText())) continue;
      boolean shared = false;
      for (JsonNode a : other.path("attendees")) if (ids.contains(a.path("contactId").asText())) shared = true;
      if (!shared) continue;
      for (JsonNode i : other.path("actionItems")) {
        if (i.path("done").asBoolean()) continue;
        ObjectNode n = open.addObject().put("text", i.path("text").asText()).put("from", other.path("title").asText());
        if (i.hasNonNull("due")) n.set("due", i.get("due"));
      }
    }
    if (m.hasNonNull("projectId")) {
      store.get(CatoTable.PROJECT.table, user, UUID.fromString(m.get("projectId").asText())).ifPresent(pr -> {
        ObjectNode n = out.putObject("project").put("name", pr.path("name").asText());
        for (String f : List.of("role", "outcome", "endMonth")) if (pr.hasNonNull(f)) n.set(f, pr.get(f));
      });
    }
    return out;
  }

  // ── Action items ────────────────────────────────────────────────────────────

  @Transactional
  public ObjectNode addActionItem(UUID user, UUID meetingId, JsonNode body) {
    ObjectNode m = records.get(user, CatoTable.MEETING, meetingId);
    ArrayNode items = m.path("actionItems").isArray() ? (ArrayNode) m.get("actionItems").deepCopy() : Json.mapper().createArrayNode();
    if (items.size() >= MAX_ITEMS) throw new ValidationException("A meeting can hold at most " + MAX_ITEMS + " action items.");
    String text = body == null ? "" : body.path("text").asText("").strip();
    if (text.isEmpty()) throw new ValidationException("Write the action item.");
    if (text.length() > 300) throw new ValidationException("An action item can be at most 300 characters.");
    ObjectNode item = items.addObject().put("id", UUID.randomUUID().toString()).put("text", text).put("done", false);
    if (body.hasNonNull("due") && !body.get("due").asText().isBlank()) item.put("due", date(body.get("due").asText()));
    return save(user, meetingId, items);
  }

  /** Changes an item's text, due date or done mark. */
  @Transactional
  public ObjectNode updateActionItem(UUID user, UUID meetingId, String itemId, JsonNode body) {
    ObjectNode m = records.get(user, CatoTable.MEETING, meetingId);
    ArrayNode items = (ArrayNode) m.path("actionItems").deepCopy();
    ObjectNode item = item(items, itemId);
    if (body.has("text")) {
      String t = body.path("text").asText("").strip();
      if (t.isEmpty() || t.length() > 300) throw new ValidationException("An action item needs 1 to 300 characters.");
      item.put("text", t);
    }
    if (body.has("due")) {
      if (body.get("due").isNull() || body.get("due").asText().isBlank()) item.remove("due");
      else item.put("due", date(body.get("due").asText()));
    }
    if (body.has("done")) item.put("done", body.path("done").asBoolean());
    return save(user, meetingId, items);
  }

  @Transactional
  public ObjectNode removeActionItem(UUID user, UUID meetingId, String itemId) {
    ObjectNode m = records.get(user, CatoTable.MEETING, meetingId);
    ArrayNode items = (ArrayNode) m.path("actionItems").deepCopy();
    item(items, itemId);
    for (int i = 0; i < items.size(); i++) if (itemId.equals(items.get(i).path("id").asText())) items.remove(i--);
    return save(user, meetingId, items);
  }

  /**
   * Makes an action item a Jizza task: Cato reminds the user on its due date at 9 AM India time
   * (tomorrow when it has none or the date has passed). Once only.
   */
  @Transactional
  public ObjectNode makeTask(UUID user, UUID meetingId, String itemId) {
    ObjectNode m = records.get(user, CatoTable.MEETING, meetingId);
    ArrayNode items = (ArrayNode) m.path("actionItems").deepCopy();
    ObjectNode item = item(items, itemId);
    if (item.hasNonNull("taskId")) throw new ValidationException("This action item is already a task.");
    UUID cato = agents.byKey(user, CatoStructure.AGENT_KEY).map(a -> a.id())
        .orElseThrow(() -> new ValidationException("Turn on Cato in Agents first."));
    LocalDate today = LocalDate.now(INDIA);
    LocalDate due = item.hasNonNull("due") ? LocalDate.parse(item.get("due").asText()) : today.plusDays(1);
    if (!due.isAfter(today)) due = today.plusDays(1);
    Instant at = due.atTime(LocalTime.of(9, 0)).atZone(INDIA).toInstant();
    String title = item.path("text").asText();
    var task = scheduler.schedule(TaskSpec.oneTime(user, cato, title.length() > 120 ? title.substring(0, 120) : title,
        Json.obj().put("instruction", "Send me a short in-app reminder of this action item from the meeting \""
            + m.path("title").asText() + "\": " + title + ". Do not contact anyone or change anything else."),
        at, INDIA.getId()));
    item.put("taskId", task.id().toString());
    return save(user, meetingId, items);
  }

  private ObjectNode save(UUID user, UUID meetingId, ArrayNode items) {
    return store.update(CatoTable.MEETING.table, user, meetingId, Json.obj().put("actionItems", items.toString()))
        .orElseThrow(() -> new NotFoundException("Meeting", meetingId));
  }

  private static ObjectNode item(ArrayNode items, String itemId) {
    for (JsonNode i : items) if (itemId.equals(i.path("id").asText())) return (ObjectNode) i;
    throw new NotFoundException("Action item", itemId);
  }

  private static String date(String s) {
    try {
      return LocalDate.parse(s.strip()).toString();
    } catch (java.time.format.DateTimeParseException e) {
      throw new ValidationException("The due date must be YYYY-MM-DD.");
    }
  }

  /** Lower-cased for comparing names. */
  static String norm(String s) {
    return s == null ? "" : s.strip().toLowerCase(Locale.ROOT);
  }
}
