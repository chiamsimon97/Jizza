package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.reach.ReachToolProvider;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Acceptance for the reach ladder (Organization mode, phase 1): an MCP server, an API connector and
 * a recording on the same app meet under one app, the ladder puts MCP first, a pin changes that, and
 * an agent can ask how to reach the app.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class AppReachE2eTest extends E2eSupport {

  private static final String PASSWORD = "Correct-Horse-92";

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AgentDirectory agents;
  @Autowired private ReachToolProvider reachTool;

  private ApiClient api;
  private UUID userId;

  @BeforeEach
  void setUp() {
    api = new ApiClient(port);
    api.prime();
    String email = "reach-" + UUID.randomUUID() + "@jizza.local";
    api.post("/api/auth/register", Map.of("email", email, "password", PASSWORD));
    userId = UUID.fromString(api.post("/api/auth/login",
        Map.of("email", email, "password", PASSWORD)).json().path("userId").asText());
    UUID workspace = jdbc.queryForObject(
        "select workspace_id from workspace_members where user_id = ? limit 1", UUID.class, userId);

    jdbc.update("""
        insert into mcp_servers (user_id, workspace_id, name, slug, url, status, tools)
        values (?, ?, 'Zoho MCP', 'zoho', 'https://mcp.zoho.com/mcp', 'connected',
                '[{"name":"find"},{"name":"list"}]'::jsonb)""", userId, workspace);
    jdbc.update("""
        insert into connections (user_id, workspace_id, service_name, slug, auth_scheme, base_url, status)
        values (?, ?, 'Zoho CRM', 'zoho_crm', 'api_key', 'https://api.zoho.com/crm/v2', 'connected')""",
        userId, workspace);
    jdbc.update("""
        insert into web_recordings (id, owner_id, workspace_id, name, start_url, status, step_count)
        values (gen_random_uuid(), ?, ?, 'Add a lead', 'https://www.zoho.com/crm/leads', 'saved', 7)""", userId, workspace);
    jdbc.update("""
        insert into web_recordings (id, owner_id, workspace_id, name, start_url, status, step_count)
        values (gen_random_uuid(), ?, ?, 'Book a ticket', 'https://www.irctc.co.in/nget', 'saved', 12)""", userId, workspace);
  }

  private JsonNode app(JsonNode inventory, String key) {
    for (JsonNode a : inventory.path("apps")) if (a.path("key").asText().equals(key)) return a;
    return null;
  }

  @Test
  void waysIntoOneAppLineUpMcpFirst() {
    var listed = api.get("/api/apps");
    assertThat(listed.ok()).as(listed.body()).isTrue();
    JsonNode zoho = app(listed.json(), "zoho.com");
    assertThat(zoho).as(listed.body()).isNotNull();
    assertThat(zoho.path("name").asText()).isEqualTo("Zoho MCP");
    assertThat(zoho.path("ways")).hasSize(3);
    assertThat(zoho.path("chosen").asText()).isEqualTo("MCP");
    assertThat(zoho.path("order").toString()).isEqualTo("[\"MCP\",\"API\"]");
    // A recording with no workflow to replay it is listed but not ready.
    assertThat(zoho.path("ways").get(2).path("method").asText()).isEqualTo("RPA");
    assertThat(zoho.path("ways").get(2).path("ready").asBoolean()).isFalse();
    assertThat(app(listed.json(), "irctc.co.in")).isNotNull();
  }

  @Test
  void aPinChangesTheOrderAndClearingItRestoresTheLadder() {
    var pinned = api.put("/api/apps/zoho.com/pin", Map.of("method", "API", "only", true));
    assertThat(pinned.ok()).as(pinned.body()).isTrue();
    assertThat(pinned.json().path("chosen").asText()).isEqualTo("API");
    assertThat(pinned.json().path("order").toString()).isEqualTo("[\"API\"]");
    assertThat(pinned.json().path("pin").path("only").asBoolean()).isTrue();

    var missing = api.put("/api/apps/irctc.co.in/pin", Map.of("method", "MCP"));
    assertThat(missing.status()).isEqualTo(400);

    var cleared = api.delete("/api/apps/zoho.com/pin");
    assertThat(cleared.ok()).as(cleared.body()).isTrue();
    assertThat(app(cleared.json(), "zoho.com").path("chosen").asText()).isEqualTo("MCP");
  }

  @Test
  void anAgentAsksHowToReachAnApp() {
    UUID jizza = agents.orchestrator(userId).id();
    assertThat(reachTool.toolsFor(jizza)).extracting(t -> t.name()).containsExactly(ReachToolProvider.WAYS_IN);

    var found = reachTool.invoke(jizza, new ToolCall("t1", ReachToolProvider.WAYS_IN,
        Json.obj().put("app", "zoho")));
    assertThat(found.ok()).isTrue();
    assertThat(found.output().path("apps").get(0).path("tryFirst").asText()).isEqualTo("MCP connector");

    var unknown = reachTool.invoke(jizza, new ToolCall("t2", ReachToolProvider.WAYS_IN,
        Json.obj().put("app", "Tally Prime")));
    assertThat(unknown.output().path("found").asBoolean()).isFalse();
    assertThat(unknown.output().path("next").asText()).contains("No RPA agent is paired yet");
  }
}
