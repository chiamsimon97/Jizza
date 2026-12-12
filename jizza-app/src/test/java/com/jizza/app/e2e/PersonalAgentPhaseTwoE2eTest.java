package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.enums.ActionType;
import com.jizza.engine.api.enums.NotificationKind;
import com.jizza.engine.api.enums.NotificationPriority;
import com.jizza.engine.api.knowledge.WorkingNotesProvider;
import com.jizza.engine.api.llm.LlmResponse;
import com.jizza.engine.api.mcp.McpServerDto;
import com.jizza.engine.api.mcp.McpServers;
import com.jizza.engine.api.mcp.McpToolDto;
import com.jizza.engine.api.mcp.McpTriggers;
import com.jizza.engine.api.notification.NotificationBus;
import com.jizza.engine.api.notification.NotificationContext;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workflow.WorkflowEngine;
import com.jizza.engine.mcp.triggers.McpTriggerService;
import com.jizza.engine.persistence.repository.ChatJobRepository;
import com.jizza.engine.persistence.repository.MessageRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Phase 2 of the personal-agent plan against a real database: continuing after a restart, MCP
 * "when something new arrives" checks, the morning brief, check-ins, the diary and recipes.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class PersonalAgentPhaseTwoE2eTest extends E2eSupport {

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AgentDirectory agents;
  @Autowired private NotificationBus bus;
  @Autowired private ChatJobRepository jobs;
  @Autowired private MessageRepository messages;
  @Autowired private com.jizza.engine.persistence.repository.NotificationRepository notificationRows;
  @Autowired private TransactionTemplate tx;
  @Autowired private E2eSupport.ScriptedLlmClient model;
  @Autowired private WorkingNotesProvider workingNotes;

  private record Person(ApiClient api, UUID id) {}

  private Person signUp() {
    ApiClient c = new ApiClient(port);
    c.prime();
    String email = "phase2-" + UUID.randomUUID() + "@jizza.local";
    assertThat(c.post("/api/auth/register", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    assertThat(c.post("/api/auth/login", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    return new Person(c, jdbc.queryForObject("select id from users where email = ?", UUID.class, email));
  }

  @Test
  void aReplyCutOffByARestartIsContinuedOnce() {
    Person me = signUp();
    UUID conversation = jdbc.queryForObject("insert into conversations (user_id, title) values (?, 'Trip') returning id",
        UUID.class, me.id());
    UUID asked = jdbc.queryForObject("insert into messages (conversation_id, role, content) values (?, 'user', 'Book the Goa trip') returning id",
        UUID.class, conversation);
    UUID job = jdbc.queryForObject("""
        insert into jobs (user_id, conversation_id, origin, status, user_message_id, started_at)
        values (?, ?, 'chat', 'running', ?, now()) returning id""", UUID.class, me.id(), conversation, asked);
    UUID reply = jdbc.queryForObject("""
        insert into messages (conversation_id, role, content, status, job_id) values (?, 'assistant', 'Looking', 'streaming', ?)
        returning id""", UUID.class, conversation, job);
    jdbc.update("update jobs set assistant_message_id = ? where id = ?", reply, job);
    jdbc.update("insert into job_events (job_id, seq, type, payload) values (?, 1, 'tool.call', ?::jsonb)", job,
        "{\"id\":\"c1\",\"tool\":\"search_hotels\",\"label\":\"Search hotels\",\"state\":\"done\"}");

    // What happens at startup after a restart.
    tx.executeWithoutResult(s -> { jobs.failAbandoned(Instant.now()); messages.failAbandoned(); });
    assertThat(jdbc.queryForObject("select metadata->>'interrupted' from messages where id = ?", String.class, reply))
        .isEqualTo("true");

    model.reset();
    var first = me.api().post("/api/chat/jobs/" + job + "/continue", Map.of());
    assertThat(first.status()).as(first.body()).isEqualTo(202);
    String resumed = first.json().path("jobId").asText();
    for (int i = 0; i < 200 && "running".equals(me.api().get("/api/chat/jobs/" + resumed).json().path("status").asText()); i++) {
      try { Thread.sleep(50); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
    assertThat(model.everythingTheModelSaw()).contains("Search hotels: finished").contains("Book the Goa trip");
    var again = me.api().post("/api/chat/jobs/" + job + "/continue", Map.of());
    assertThat(again.status()).isEqualTo(409);
    assertThat(jdbc.queryForObject("select metadata->>'interrupted' from messages where id = ?", String.class, reply))
        .isEqualTo("continued");
    assertThat(signUp().api().post("/api/chat/jobs/" + job + "/continue", Map.of()).status()).isEqualTo(404);
  }

  @Test
  @SuppressWarnings("unchecked")
  void anMcpCheckStartsItsWorkflowOncePerNewItem() {
    Person me = signUp();
    UUID server = jdbc.queryForObject("""
        insert into mcp_servers (user_id, workspace_id, name, slug, url, status, tools)
        values (?, (select workspace_id from workspace_members where user_id = ? limit 1), 'Mail', ?, 'https://mail.test/mcp',
                'connected', '[]'::jsonb) returning id""",
        UUID.class, me.id(), me.id(), "mail_" + UUID.randomUUID().toString().substring(0, 8));
    McpServers servers = mock(McpServers.class);
    McpServerDto dto = new McpServerDto(server, me.id(), null, "Mail", "mail", "https://mail.test/mcp", null, null,
        false, true, true, List.of("*"), false, "connected", null, null, null,
        List.of(new McpToolDto("list_messages", "mcp_mail__list_messages", null, null, null, true, ActionType.READ,
            false, null, null, null)), null, null, null, null);
    when(servers.find(server)).thenReturn(Optional.of(dto));
    AtomicReference<String> inbox = new AtomicReference<>("{\"messages\":[{\"id\":\"m1\",\"from\":\"a\"}]}");
    when(servers.call(eq(server), eq("list_messages"), any())).thenAnswer(i -> ToolResult.ok(Json.read(inbox.get())));
    WorkflowEngine engine = mock(WorkflowEngine.class);
    ObjectProvider<WorkflowEngine> engines = mock(ObjectProvider.class);
    when(engines.getIfAvailable()).thenReturn(engine);
    McpTriggerService triggers = new McpTriggerService(jdbc, servers, engines, false);

    var t = triggers.create(me.id(), server, new McpTriggers.Settings("New client mail", "list_messages",
        Json.obj().put("folder", "inbox"), null, null, 5, true));
    UUID workflow = jdbc.queryForObject("""
        insert into workflows (user_id, name, graph, origin, status) values (?, 'Answer clients', '{}'::jsonb, 'user_built', 'approved')
        returning id""", UUID.class, me.id());
    triggers.setWorkflowTrigger(me.id(), workflow, t.id());

    var baseline = triggers.check(t.id());
    assertThat(baseline.fresh()).as("the first check only takes note").isZero();
    inbox.set("{\"messages\":[{\"id\":\"m1\"},{\"id\":\"m2\",\"from\":\"client\"}]}");
    var next = triggers.check(t.id());
    assertThat(next.fresh()).isEqualTo(1);
    assertThat(next.runsStarted()).isEqualTo(1);
    Mockito.verify(engine).start(eq(workflow), anyInt(), any(JsonNode.class), eq("trigger:mcp:" + t.id()));
    assertThat(triggers.check(t.id()).fresh()).as("an item counts once").isZero();
    assertThat(triggers.list(me.id()).get(0).workflowIds()).containsExactly(workflow);

    // It appears among the workflow's "Starts when" choices.
    var choices = me.api().get("/api/service-triggers");
    assertThat(choices.body()).contains(t.id().toString()).contains("\"kind\":\"mcp\"");
  }

  @Test
  void notesSavedForTheBriefArriveTogetherWithLinks() {
    Person me = signUp();
    UUID jizza = agents.orchestrator(me.id()).id();
    var low = bus.raise(NotificationKind.INFO, jizza, new NotificationContext(me.id(), "Your weekly spend is steady",
        null, null, null, null, null, NotificationPriority.LOW));
    assertThat(low.status().name()).isEqualTo("READ");
    assertThat(low.context().path("brief").asText()).isEqualTo("held");
    var normal = bus.raise(NotificationKind.INFO, jizza, NotificationContext.info(me.id(), "Build failed"));
    assertThat(normal.context() == null || !normal.context().has("brief")).isTrue();

    var sent = me.api().post("/api/me/proactive/brief", Map.of());
    assertThat(sent.ok()).as(sent.body()).isTrue();
    String id = sent.json().path("notificationId").asText();
    var digest = notificationRows.findById(UUID.fromString(id)).orElseThrow();
    assertThat(digest.getProactive()).isEqualTo("digest");
    assertThat(digest.getContext().toString()).contains("\"brief\":\"digest\"").contains(low.id().toString())
        .contains("/notifications?focus=");
    assertThat(digest.getBody()).contains("Your weekly spend is steady");
    var kept = notificationRows.findById(low.id()).orElseThrow();
    assertThat(kept.getProactive()).isEqualTo("sent");
    assertThat(kept.getContext().path("brief").asText()).isEqualTo("sent");

    var routine = me.api().put("/api/me/proactive", Map.of("routineToBrief", true, "briefAt", "07:30"));
    assertThat(routine.json().path("routineToBrief").asBoolean()).isTrue();
    var held = bus.raise(NotificationKind.INFO, jizza, NotificationContext.info(me.id(), "Daily sync done"));
    assertThat(held.context().path("brief").asText()).isEqualTo("held");
    assertThat(me.api().put("/api/me/proactive", Map.of("briefAt", "7 am")).status()).isEqualTo(400);
  }

  @Test
  void aCheckInSpeaksWithAReasonAndStopsAtTheLimit() {
    Person me = signUp();
    UUID jizza = agents.orchestrator(me.id()).id();
    assertThat(me.api().put("/api/me/proactive", Map.of("checkInsEnabled", true)).ok()).isTrue();
    var quiet = me.api().post("/api/me/proactive/check-in", Map.of()).json();
    assertThat(quiet.path("spoke").asBoolean()).isFalse();
    assertThat(quiet.path("why").asText()).isEqualTo("Nothing was waiting");

    bus.raise(NotificationKind.PERMISSION_REQUEST, jizza, NotificationContext.forTask(me.id(),
        "May I pay rent?", Json.obj().put("tool", "pay"), null));
    model.reset();
    model.script(LlmResponse.text("{\"speak\":true,\"level\":\"now\",\"message\":\"Kai is still waiting on the rent question.\",\"why\":\"A question is waiting\"}"));
    var spoke = me.api().post("/api/me/proactive/check-in", Map.of()).json();
    assertThat(spoke.path("spoke").asBoolean()).as(spoke.toString()).isTrue();
    assertThat(model.everythingTheModelSaw()).contains("May I pay rent?");
    var told = notificationRows.findByUserIdOrderByCreatedAtDesc(me.id()).stream()
        .filter(n -> "check-in".equals(n.getProactive())).toList();
    assertThat(told).hasSize(1);
    assertThat(told.get(0).getContext().path("why").asText()).isEqualTo("A question is waiting");

    assertThat(me.api().put("/api/me/proactive", Map.of("checkInMonthlyLimit", 0)).ok()).isTrue();
    var paused = me.api().post("/api/me/proactive/check-in", Map.of()).json();
    assertThat(paused.path("ran").asBoolean()).isFalse();
    assertThat(paused.path("why").asText()).isEqualTo("Monthly limit reached");
  }

  @Test
  void eachDayGetsADiaryEntryThatAnEditKeeps() {
    Person me = signUp();
    UUID conversation = jdbc.queryForObject("insert into conversations (user_id, title) values (?, 'Plans') returning id",
        UUID.class, me.id());
    jdbc.update("insert into messages (conversation_id, role, content) values (?, 'user', 'Plan my week')", conversation);
    model.reset();
    model.script(LlmResponse.text("- You asked Jizza to plan your week."));

    var written = me.api().post("/api/memory/days/write?day=" + LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")), Map.of());
    assertThat(written.ok()).as(written.body()).isTrue();
    assertThat(written.json().path("day").path("text").asText()).isEqualTo("- You asked Jizza to plan your week.");
    String id = written.json().path("day").path("id").asText();

    var edited = me.api().patch("/api/memory/days/" + id, Map.of("text", "- Planned the week. Goa trip next."));
    assertThat(edited.json().path("edited").asBoolean()).isTrue();
    model.script(LlmResponse.text("- Something else"));
    me.api().post("/api/memory/days/write?day=" + LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")), Map.of());
    assertThat(me.api().get("/api/memory/days").json().get(0).path("text").asText()).isEqualTo("- Planned the week. Goa trip next.");

    UUID jizza = agents.orchestrator(me.id()).id();
    assertThat(workingNotes.contextFor(me.id(), jizza, "hello").rendered()).contains("Recent days").contains("Goa trip next");
    assertThat(signUp().api().delete("/api/memory/days/" + id).status()).isEqualTo(404);
    assertThat(me.api().delete("/api/memory/days/" + id).ok()).isTrue();
  }

  @Test
  void theMatchingRecipeIsGivenToTheAgent() {
    Person me = signUp();
    UUID jizza = agents.orchestrator(me.id()).id();
    var created = me.api().post("/api/agents/" + jizza + "/recipes", Map.of("name", "Meeting brief",
        "whenToUse", "When I ask to prepare for a meeting or call", "steps", "1. Find the people\n2. Read past notes",
        "answerFormat", "Five bullets", "apps", List.of("Gmail", "Calendar")));
    assertThat(created.ok()).as(created.body()).isTrue();
    assertThat(me.api().post("/api/agents/" + jizza + "/recipes", Map.of("name", "x")).status()).isEqualTo(400);

    String notes = workingNotes.contextFor(me.id(), jizza, "Prepare me for the meeting with Acme").rendered();
    assertThat(notes).contains("Using your Meeting brief recipe").contains("Find the people").contains("Gmail, Calendar");
    assertThat(workingNotes.contextFor(me.id(), jizza, "What's the weather").rendered()).doesNotContain("Meeting brief");
    assertThat(me.api().get("/api/agents/" + jizza + "/recipes").json().get(0).path("uses").asInt()).isEqualTo(1);
    assertThat(signUp().api().get("/api/agents/" + jizza + "/recipes").status()).isEqualTo(404);
  }

  @Test
  void recipeChangesAreVersionsThatCanBeRestoredAndLocked() {
    Person me = signUp();
    UUID jizza = agents.orchestrator(me.id()).id();
    var created = me.api().post("/api/agents/" + jizza + "/recipes", Map.of("name", "Weekly report",
        "whenToUse", "When I ask for my weekly report", "steps", "1. List what I finished"));
    String id = created.json().path("id").asText();
    assertThat(created.json().path("version").asInt()).isEqualTo(1);
    assertThat(created.json().path("source").asText()).isEqualTo("person");

    var edited = me.api().patch("/api/recipes/" + id, Map.of("steps", "1. List what I finished\n2. Add what is next"));
    assertThat(edited.json().path("version").asInt()).isEqualTo(2);
    // Switching it off is not a new version of the text.
    assertThat(me.api().patch("/api/recipes/" + id, Map.of("enabled", false)).json().path("version").asInt()).isEqualTo(2);

    var versions = me.api().get("/api/recipes/" + id + "/versions").json();
    assertThat(versions.size()).isEqualTo(2);
    assertThat(versions.get(0).path("version").asInt()).isEqualTo(2);

    var restored = me.api().post("/api/recipes/" + id + "/restore", Map.of("version", 1));
    assertThat(restored.ok()).as(restored.body()).isTrue();
    assertThat(restored.json().path("version").asInt()).isEqualTo(3);
    assertThat(restored.json().path("steps").asText()).isEqualTo("1. List what I finished");
    assertThat(me.api().get("/api/recipes/" + id + "/versions").json().get(0).path("reason").asText()).contains("Restored version 1");

    var locked = me.api().patch("/api/recipes/" + id, Map.of("locked", true));
    assertThat(locked.json().path("locked").asBoolean()).isTrue();
    assertThat(signUp().api().get("/api/recipes/" + id + "/versions").status()).isEqualTo(404);
  }
}
