package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.memory.Actor;
import com.jizza.engine.api.structure.SlotWrite;
import com.jizza.engine.api.structure.SlotWriteResult;
import com.jizza.engine.api.structure.Structures;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.reminders.CatoReminderService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Cato's Work record, Phase 4 (spec 4.2 items 11-12, 5.5, 5.6, 6.4, fixtures C14-C15): work
 * contacts and times in touch, meetings read from a calendar connector, meeting prep, action
 * items as tasks, and the keep-in-touch reminder.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class CatoPeopleMeetingsE2eTest extends E2eSupport {

  private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
  private static final String PASSWORD = "Correct-Horse-92";

  @LocalServerPort private int port;
  @Autowired private Structures structures;
  @Autowired private CatoReminderService reminders;
  @Autowired private JdbcTemplate jdbc;

  private final java.util.List<StubMcpServer> stubs = new java.util.ArrayList<>();

  private record Account(ApiClient api, UUID id) {}

  private Account signUp() {
    ApiClient c = new ApiClient(port);
    c.prime();
    String email = "cato-people-" + UUID.randomUUID() + "@jizza.local";
    assertThat(c.post("/api/auth/register", Map.of("email", email, "password", PASSWORD)).ok()).isTrue();
    assertThat(c.post("/api/auth/login", Map.of("email", email, "password", PASSWORD)).ok()).isTrue();
    c.post("/api/auth/step-up", Map.of("password", PASSWORD));
    return new Account(c, jdbc.queryForObject("select id from users where email = ?", UUID.class, email));
  }

  @AfterEach
  void closeStubs() {
    stubs.forEach(StubMcpServer::close);
  }

  private static JsonNode ok(ApiClient.Result r) {
    assertThat(r.ok()).as(r.body()).isTrue();
    return r.json();
  }

  private SlotWriteResult write(Account a, String slot, JsonNode values) {
    return structures.write(a.id(), new SlotWrite("professional." + slot,
        (com.fasterxml.jackson.databind.node.ObjectNode) values, slot, null, false), Actor.system()).result();
  }

  private static LocalDate today() {
    return LocalDate.now(INDIA);
  }

  @Test
  void c14AMeetingFromTheCalendarShowsTheContactsLastNote() {
    Account a = signUp();
    String priya = ok(a.api().post("/api/cato/contacts", Map.of("name", "Priya Raman", "company", "Zoho",
        "relation", "manager", "email", "priya@zoho.example"))).path("id").asText();
    ok(a.api().post("/api/cato/contact-touches", Map.of("contactId", priya, "onDate", today().minusDays(10).toString(),
        "kind", "meeting", "note", "Wants the RFC before the planning review")));

    StubMcpServer cal = new StubMcpServer();
    stubs.add(cal);
    String day = today().plusDays(1).toString();
    cal.calendarEvents = Json.obj().set("events", Json.mapper().createArrayNode()
        .add(Json.obj().put("id", "evt-1").put("summary", "1:1 with Priya")
            .<com.fasterxml.jackson.databind.node.ObjectNode>set("start", Json.obj().put("dateTime", day + "T10:30:00+05:30"))
            .<com.fasterxml.jackson.databind.node.ObjectNode>set("end", Json.obj().put("dateTime", day + "T11:00:00+05:30"))
            .set("attendees", Json.mapper().createArrayNode()
                .add(Json.obj().put("email", "me@example.com").put("self", true))
                .add(Json.obj().put("email", "PRIYA@zoho.example").put("displayName", "Priya R"))
                .add(Json.obj().put("email", "someone@else.example"))))
        .add(Json.obj().put("id", "evt-2").put("summary", "Holiday")
            .set("start", Json.obj().put("date", day)))).toString();
    Map<String, Object> server = new HashMap<>();
    server.put("name", "Calendar");
    server.put("url", cal.url());
    server.put("authType", "NONE");
    ok(a.api().post("/api/mcp-servers", server));

    JsonNode sync = ok(a.api().post("/api/cato/meetings/sync", Map.of()));
    assertThat(sync.path("calendars").asInt()).isEqualTo(1);
    assertThat(sync.path("added").asInt()).as("the all-day event is left out").isEqualTo(1);
    assertThat(cal.calls).allMatch(c -> c.startsWith("list_events"));
    assertThat(cal.calls.get(0)).contains("\"startTime\":\"" + today() + "T00:00\"");
    // A second read changes nothing.
    assertThat(ok(a.api().post("/api/cato/meetings/sync", Map.of())).path("added").asInt()).isZero();

    JsonNode meeting = ok(a.api().get("/api/cato/meetings")).get(0);
    assertThat(meeting.path("calendarSource").asText()).isNotBlank();
    assertThat(java.time.OffsetDateTime.parse(meeting.path("startsAt").asText()).toInstant())
        .isEqualTo(java.time.OffsetDateTime.parse(day + "T10:30:00+05:30").toInstant());
    assertThat(meeting.path("attendees")).hasSize(2);
    assertThat(meeting.path("attendees").get(0).path("contactId").asText()).isEqualTo(priya);

    // The user's notes stay when the calendar is read again.
    ok(a.api().patch("/api/cato/meetings/" + meeting.path("id").asText(), Map.of("notes", "Ask about the platform team")));
    ok(a.api().post("/api/cato/meetings/sync", Map.of()));
    assertThat(ok(a.api().get("/api/cato/meetings")).get(0).path("notes").asText()).isEqualTo("Ask about the platform team");

    JsonNode prep = ok(a.api().get("/api/cato/meetings/" + meeting.path("id").asText() + "/prep"));
    JsonNode p = prep.path("people").get(0);
    assertThat(p.path("name").asText()).isEqualTo("Priya Raman");
    assertThat(p.path("relation").asText()).isEqualTo("manager");
    assertThat(p.path("lastNote").path("note").asText()).isEqualTo("Wants the RFC before the planning review");
    assertThat(prep.path("people").get(1).path("known").asBoolean()).isFalse();
  }

  @Test
  void c15AContactPastTheirCadenceIsRemindedOnce() {
    Account a = signUp();
    String arun = ok(a.api().post("/api/cato/contacts", Map.of("name", "Arun", "relation", "mentor",
        "cadenceDays", 30, "lastContactOn", today().minusDays(40).toString()))).path("id").asText();
    ok(a.api().post("/api/cato/contacts", Map.of("name", "Meera", "cadenceDays", 30,
        "lastContactOn", today().minusDays(5).toString())));
    assertThat(reminders.dailyFor(a.id(), today())).isEqualTo(1);
    assertThat(reminders.dailyFor(a.id(), today().plusDays(1))).as("once").isZero();
    JsonNode notes = ok(a.api().get("/api/notifications"));
    assertThat(notes.toString()).contains("Time to catch up with Arun").doesNotContain("Meera");

    // A touch from chat moves "last in touch" forward; the next lapse reminds again.
    var touch = write(a, "contact_touch", Json.obj().put("contactName", "arun").put("kind", "call")
        .put("note", "He is moving to Bengaluru"));
    assertThat(touch.status()).isEqualTo(SlotWriteResult.Status.SAVED);
    assertThat(ok(a.api().get("/api/cato/contacts/" + arun)).path("lastContactOn").asText()).isEqualTo(today().toString());
    assertThat(reminders.dailyFor(a.id(), today().plusDays(10))).isZero();
    assertThat(reminders.dailyFor(a.id(), today().plusDays(31))).as("Arun again, and Meera").isEqualTo(2);
  }

  @Test
  void aMeetingNoteFromChatKeepsActionItemsThatBecomeTasks() {
    Account a = signUp();
    ok(a.api().post("/api/cato/contacts", Map.of("name", "Priya", "relation", "manager")));
    var r = write(a, "meeting_note", Json.obj().put("title", "1:1 with Priya")
        .put("notes", "Decided I move to the platform team").<com.fasterxml.jackson.databind.node.ObjectNode>set("with",
            Json.mapper().createArrayNode().add("Priya"))
        .set("actionItems", Json.mapper().createArrayNode().add("Send the RFC")));
    assertThat(r.status()).isEqualTo(SlotWriteResult.Status.SAVED);
    JsonNode m = ok(a.api().get("/api/cato/meetings")).get(0);
    assertThat(m.path("attendees").get(0).path("contactId").asText()).isNotBlank();
    assertThat(m.path("actionItems")).hasSize(1);

    // The same meeting again adds the new item only.
    var again = write(a, "meeting_note", Json.obj().put("title", "1:1 with priya")
        .set("actionItems", Json.mapper().createArrayNode().add("Send the RFC").add("Book the design review")));
    assertThat(again.status()).isEqualTo(SlotWriteResult.Status.UPDATED);
    m = ok(a.api().get("/api/cato/meetings")).get(0);
    assertThat(ok(a.api().get("/api/cato/meetings"))).hasSize(1);
    assertThat(m.path("actionItems").findValuesAsText("text")).containsExactly("Send the RFC", "Book the design review");

    String mid = m.path("id").asText();
    String item = m.path("actionItems").get(0).path("id").asText();
    JsonNode tasked = ok(a.api().post("/api/cato/meetings/" + mid + "/action-items/" + item + "/task", Map.of()));
    String taskId = tasked.path("actionItems").get(0).path("taskId").asText();
    assertThat(taskId).isNotBlank();
    JsonNode task = ok(a.api().get("/api/tasks/" + taskId));
    assertThat(task.path("title").asText()).isEqualTo("Send the RFC");
    assertThat(a.api().post("/api/cato/meetings/" + mid + "/action-items/" + item + "/task", Map.of()).ok())
        .as("once").isFalse();

    JsonNode done = ok(a.api().patch("/api/cato/meetings/" + mid + "/action-items/" + item, Map.of("done", true)));
    assertThat(done.path("actionItems").get(0).path("done").asBoolean()).isTrue();
    JsonNode added = ok(a.api().post("/api/cato/meetings/" + mid + "/action-items", Map.of("text", "Share notes", "due", "2030-01-02")));
    assertThat(added.path("actionItems")).hasSize(3);
    assertThat(a.api().post("/api/cato/meetings", Map.of("title", "x", "startsAt", "2030-01-02T10:00", "endsAt", "2030-01-02T09:00")).ok())
        .as("ends before it starts").isFalse();
  }
}
