package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.enums.NotificationKind;
import com.jizza.engine.api.notification.NotificationBus;
import com.jizza.engine.api.notification.NotificationContext;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.chat.history.ChatHistoryToolProvider;
import com.jizza.engine.notifications.bus.DefaultNotificationBus;
import com.jizza.engine.persistence.repository.NotificationRepository;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Phase 1 of the personal-agent plan against a real database: searching past chats, merging repeat
 * notes, answering from a reminder email, and the Health view.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class PersonalAgentPhaseOneE2eTest extends E2eSupport {

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AgentDirectory agents;
  @Autowired private ChatHistoryToolProvider history;
  @Autowired private NotificationBus bus;
  @Autowired private NotificationRepository notifications;
  @Autowired private AuditLog audit;

  private record Person(ApiClient api, UUID id) {}

  private Person signUp() {
    ApiClient c = new ApiClient(port);
    c.prime();
    String email = "phase1-" + UUID.randomUUID() + "@jizza.local";
    assertThat(c.post("/api/auth/register", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    assertThat(c.post("/api/auth/login", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    return new Person(c, jdbc.queryForObject("select id from users where email = ?", UUID.class, email));
  }

  private UUID chat(UUID userId, String title, String... lines) {
    UUID id = jdbc.queryForObject("insert into conversations (user_id, title) values (?, ?) returning id",
        UUID.class, userId, title);
    for (int i = 0; i < lines.length; i++) {
      jdbc.update("insert into messages (conversation_id, role, content) values (?, ?, ?)",
          id, i % 2 == 0 ? "user" : "assistant", lines[i]);
    }
    return id;
  }

  @Test
  void pastChatsAreSearchedForTheirOwnerOnly() {
    Person me = signUp();
    Person other = signUp();
    UUID mine = chat(me.id(), "Holiday plans", "Book the Goa trip for March", "I found three hotels in Goa.");
    chat(other.id(), "Someone else", "Goa trip for my team");
    chat(me.id(), "Groceries", "Buy rice and milk");

    UUID jizza = agents.orchestrator(me.id()).id();
    var result = history.invoke(jizza, new ToolCall("chat_history_search",
        Json.obj().put("query", "goa trip")));
    assertThat(result.ok()).as(String.valueOf(result.error())).isTrue();
    String out = result.output().toString();
    assertThat(out).contains("Holiday plans").contains("/chat?conversationId=" + mine)
        .doesNotContain("Someone else").doesNotContain("Groceries");
  }

  @Test
  void theSameNoteAgainIsMergedInTheInbox() {
    Person me = signUp();
    UUID jizza = agents.orchestrator(me.id()).id();
    var first = bus.raise(NotificationKind.INFO, jizza, NotificationContext.info(me.id(), "Build 41 failed"));
    var again = bus.raise(NotificationKind.INFO, jizza, NotificationContext.info(me.id(), "Build 42 failed"));
    assertThat(again.id()).isEqualTo(first.id());
    assertThat(again.context().path("repeats").asInt()).isEqualTo(2);
    assertThat(jdbc.queryForObject("select count(*) from notifications where user_id = ?", Integer.class, me.id()))
        .isEqualTo(1);
  }

  @Test
  void aReminderEmailLinkShowsWhoIsWaitingAndCanDecline() {
    Person me = signUp();
    UUID jizza = agents.orchestrator(me.id()).id();
    var asked = bus.raise(NotificationKind.PERMISSION_REQUEST, jizza, NotificationContext.forTask(me.id(),
        "May I pay the electricity bill?", Json.obj().put("tool", "pay_bill"), null));
    var entity = notifications.findById(asked.id()).orElseThrow();
    String secret = DefaultNotificationBus.issueEmailLink(entity);
    notifications.save(entity);

    ApiClient stranger = new ApiClient(port);
    stranger.prime();
    var wrong = stranger.get("/api/public/answer-links/" + asked.id() + "?t=nope");
    assertThat(wrong.status()).isEqualTo(404);
    var view = stranger.get("/api/public/answer-links/" + asked.id() + "?t=" + secret);
    assertThat(view.ok()).as(view.body()).isTrue();
    assertThat(view.json().path("state").asText()).isEqualTo("waiting");
    assertThat(view.json().path("canDecline").asBoolean()).isTrue();
    assertThat(view.body()).doesNotContain("electricity").doesNotContain("pay_bill");

    var declined = stranger.post("/api/public/answer-links/" + asked.id() + "/decline",
        Map.of("t", secret, "reason", "Not this month"));
    assertThat(declined.ok()).as(declined.body()).isTrue();
    assertThat(declined.json().path("state").asText()).isEqualTo("answered");
    assertThat(jdbc.queryForObject("select status from notifications where id = ?", String.class, asked.id()))
        .isEqualTo("denied");
  }

  @Test
  void theHealthViewListsWhatWentWrongThisWeek() {
    Person me = signUp();
    UUID jizza = agents.orchestrator(me.id()).id();
    audit.record(me.id(), ActorType.AGENT, jizza, "tool.result.error", "mcp_jira__create_issue",
        Json.obj().put("error", "401 Unauthorized"));
    audit.record(me.id(), ActorType.AGENT, jizza, "tool.result.error", "mcp_jira__create_issue",
        Json.obj().put("error", "401 Unauthorized"));
    UUID task = jdbc.queryForObject("""
        insert into scheduled_tasks (user_id, agent_id, title, schedule_type, status, last_run_at, last_result)
        values (?, ?, 'Morning summary', 'recurring', 'pending', now(), 'Failed: mail server down') returning id""",
        UUID.class, me.id(), jizza);
    UUID workflow = jdbc.queryForObject("""
        insert into workflows (user_id, name, graph, origin) values (?, 'Pay rent', '{}'::jsonb, 'user_built') returning id""",
        UUID.class, me.id());
    jdbc.update("insert into workflow_runs (user_id, workflow_id, version, status) values (?, ?, 1, 'failed')",
        me.id(), workflow);
    jdbc.update("""
        insert into notifications (user_id, source_agent_id, kind, body, status, created_at)
        values (?, ?, 'permission_request', 'May I send the invoice?', 'expired', now() - interval '2 hours')""",
        me.id(), jizza);

    var health = me.api().get("/api/activity/health");
    assertThat(health.ok()).as(health.body()).isTrue();
    var h = health.json();
    assertThat(h.path("tools").path("total").asInt()).isEqualTo(2);
    assertThat(h.path("tools").path("items").get(0).path("title").asText()).isEqualTo("mcp_jira__create_issue");
    assertThat(h.path("tools").path("items").get(0).path("times").asInt()).isEqualTo(2);
    assertThat(h.path("tools").path("items").get(0).path("detail").asText()).isEqualTo("401 Unauthorized");
    assertThat(h.path("schedules").path("items").get(0).path("detail").asText()).isEqualTo("mail server down");
    assertThat(h.path("schedules").path("items").get(0).path("link").asText()).endsWith(task.toString());
    assertThat(h.path("runs").path("items").get(0).path("title").asText()).isEqualTo("Pay rent");
    assertThat(h.path("waiting").path("items").get(0).path("detail").asText()).isEqualTo("Ran out of time");
    assertThat(h.path("total").asInt()).isEqualTo(5);

    var someoneElse = signUp().api().get("/api/activity/health").json();
    assertThat(someoneElse.path("total").asInt()).isZero();
  }
}
