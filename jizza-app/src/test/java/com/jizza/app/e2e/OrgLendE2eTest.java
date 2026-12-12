package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.tool.ToolSpec;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.organization.OrgLentToolProvider;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Organization mode, phase 3: the organization lends its own MCP server to a position; only the
 * Owner and Admins may lend; a member holding that position sees the tools in their own agent, and
 * a call must name a Job of the organization they are working on, which then records the use.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class OrgLendE2eTest extends OrgJobsSupport {

  @Autowired private JdbcTemplate jdbc;
  @Autowired private OrgLentToolProvider lent;
  @Autowired private AgentDirectory agents;

  private UUID serverId;
  private String lendId;
  private String featureId;

  @BeforeAll
  void setUp() {
    acme = new AcmeApi(port).build().staff();
    UUID anitaId = jdbc.queryForObject("select created_by_user_id from workspaces where id = ?", UUID.class, acme.workspace);
    serverId = jdbc.queryForObject("""
        insert into mcp_servers (user_id, workspace_id, name, slug, url, status, tools)
        values (?, ?, 'Acme Jira', 'acme_jira', 'https://jira.acme.test/mcp', 'connected',
                '[{"name":"create_issue","inputSchema":{"type":"object","properties":{"summary":{"type":"string"}}}},
                  {"name":"search"}]'::jsonb) returning id""", UUID.class, anitaId, acme.workspace);
    featureId = publish(acme.anita, Map.of("name", "Feature idea", "kind", "company", "numberPrefix", "JOB",
        "allowConfidential", true,
        "startRule", Map.of("positions", List.of(acme.positions.get("CEO"), acme.positions.get("Delivery Manager"),
            acme.positions.get("PM Head"), acme.positions.get("Engineering Head")))),
        BlueprintJson.featureGraph(acme, null, true), BlueprintJson.featureStartForm(), BlueprintJson.featureHandBack());
  }

  private UUID agentOf(String name) {
    return agents.orchestrator(UUID.fromString(acme.userIds.get(name))).id();
  }

  private List<String> toolsOf(String name) {
    return lent.toolsFor(agentOf(name)).stream().map(ToolSpec::name).toList();
  }

  @Test
  @Order(1)
  void onlyTheOwnerOrAnAdminLends() {
    var seen = who("Priya Nair").get("/api/organization/lends");
    assertThat(seen.ok()).as(seen.body()).isTrue();
    assertThat(seen.json().path("canLend").asBoolean()).isFalse();
    assertThat(seen.json().path("sources")).isEmpty();

    var refused = who("Priya Nair").post("/api/organization/lends", Map.of("kind", "mcp",
        "sourceId", serverId.toString(), "positionId", acme.positions.get("PM Head")));
    assertThat(refused.status()).as(refused.body()).isEqualTo(403);

    var overview = acme.anita.get("/api/organization/lends");
    assertThat(overview.json().path("canLend").asBoolean()).isTrue();
    assertThat(overview.json().path("sources").get(0).path("name").asText()).isEqualTo("Acme Jira");

    var unknownTool = acme.anita.post("/api/organization/lends", Map.of("kind", "mcp",
        "sourceId", serverId.toString(), "tools", List.of("delete_everything")));
    assertThat(unknownTool.status()).as(unknownTool.body()).isEqualTo(400);
  }

  @Test
  @Order(2)
  void aLendToAPositionReachesOnlyItsHolders() {
    assertThat(toolsOf("Priya Nair")).isEmpty();
    var lend = acme.anita.post("/api/organization/lends", Map.of("kind", "mcp", "sourceId", serverId.toString(),
        "positionId", acme.positions.get("PM Head"), "tools", List.of("create_issue"), "askFirst", true));
    assertThat(lend.status()).as(lend.body()).isEqualTo(201);
    lendId = lend.json().path("id").asText();
    assertThat(lend.json().path("positionName").asText()).isEqualTo("PM Head");

    List<ToolSpec> priya = lent.toolsFor(agentOf("Priya Nair"));
    assertThat(priya).hasSize(1);
    assertThat(priya.get(0).name()).startsWith("lent_").endsWith("__create_issue");
    assertThat(priya.get(0).inputSchema().path("required").toString()).contains("orgJobId");
    assertThat(priya.get(0).description()).contains("lent by Acme Soft");
    assertThat(lent.alwaysAsks(agentOf("Priya Nair"), priya.get(0).name())).isTrue();
    assertThat(lent.workspaceOf(agentOf("Priya Nair"), priya.get(0).name())).contains(acme.workspace);
    assertThat(toolsOf("Karan Mehta")).isEmpty();

    var mine = acme.individual("Priya Nair").get("/api/apps/lent");
    assertThat(mine.ok()).as(mine.body()).isTrue();
    assertThat(mine.json().get(0).path("sourceName").asText()).isEqualTo("Acme Jira");
    assertThat(mine.json().get(0).path("through").toString()).contains("PM Head");
    assertThat(mine.json().get(0).path("chosen").asBoolean()).isFalse();
    assertThat(mine.json().get(0).path("agentIds").toString()).contains(agentOf("Priya Nair").toString());
  }

  @Test
  @Order(3)
  void aLentAppIsForTheAgentsTheMemberChooses() {
    UUID priya = UUID.fromString(acme.userIds.get("Priya Nair"));
    UUID jizza = agentOf("Priya Nair");
    var other = agents.list(priya).stream().filter(a -> !a.orchestrator()).findFirst();
    org.junit.jupiter.api.Assumptions.assumeTrue(other.isPresent(), "Priya has only her Jizza");
    UUID specialist = other.get().id();
    // Until she chooses, only her Jizza may use it.
    assertThat(lent.toolsFor(specialist)).isEmpty();

    var chosen = acme.individual("Priya Nair").put("/api/apps/lent/agents", Map.of("orgId", acme.workspace.toString(),
        "kind", "mcp", "sourceId", serverId.toString(), "agentIds", List.of(specialist.toString())));
    assertThat(chosen.ok()).as(chosen.body()).isTrue();
    assertThat(chosen.json().path("chosen").asBoolean()).isTrue();
    assertThat(lent.toolsFor(specialist)).hasSize(1);
    assertThat(lent.toolsFor(jizza)).isEmpty();

    // Someone else's agent cannot be chosen.
    var foreign = acme.individual("Priya Nair").put("/api/apps/lent/agents", Map.of("orgId", acme.workspace.toString(),
        "kind", "mcp", "sourceId", serverId.toString(), "agentIds", List.of(agentOf("Karan Mehta").toString())));
    assertThat(foreign.status()).as(foreign.body()).isEqualTo(400);

    // Back to her Jizza, as the rest of these tests expect.
    var back = acme.individual("Priya Nair").put("/api/apps/lent/agents", Map.of("orgId", acme.workspace.toString(),
        "kind", "mcp", "sourceId", serverId.toString(), "agentIds", List.of(jizza.toString())));
    assertThat(back.ok()).as(back.body()).isTrue();
    assertThat(lent.toolsFor(jizza)).hasSize(1);
  }

  @Test
  @Order(4)
  void aCallMustBeForAJobTheMemberIsWorkingOn() {
    UUID priyaAgent = agentOf("Priya Nair");
    String tool = toolsOf("Priya Nair").get(0);
    var noJob = lent.invoke(priyaAgent, new ToolCall("c1", tool, Json.obj().put("summary", "x")));
    assertThat(noJob.ok()).isFalse();
    assertThat(noJob.error()).contains("orgJobId");

    String job = post(who("Sanjay Iyer"), featureId, "Saved carts", idea("Saved carts"), Map.of()).path("id").asText();
    var notMine = lent.invoke(priyaAgent, new ToolCall("c2", tool,
        Json.obj().put("summary", "x").put("orgJobId", job)));
    assertThat(notMine.ok()).isFalse();
    assertThat(notMine.error()).contains("not a Job of Acme Soft you are working on");

    claim(who("Priya Nair"), "Product management", job, "pm");
    // The server is not real, so the call fails, but it was made for the Job and is noted on it.
    // The turn that used the lent app is from then on held to the organization's memory rules.
    var events = new java.util.concurrent.CopyOnWriteArrayList<com.jizza.engine.api.activity.ActivityEvent>();
    com.jizza.engine.api.activity.ActivitySink sink = new com.jizza.engine.api.activity.ActivitySink() {
      @Override public void emit(com.jizza.engine.api.activity.ActivityEvent event) { events.add(event); }
      @Override public boolean cancelled() { return false; }
    };
    com.jizza.engine.api.activity.Activity.run(sink, () ->
        lent.invoke(priyaAgent, new ToolCall("c3", tool, Json.obj().put("summary", "x").put("orgJobId", job))));
    assertThat(events).anySatisfy(e -> {
      assertThat(e.type()).isEqualTo(com.jizza.engine.api.activity.ActivityTypes.ORG_CONTENT);
      assertThat(e.payload().path("workspaceId").asText()).isEqualTo(acme.workspace.toString());
    });
    boolean noted = false;
    for (JsonNode e : job(acme.anita, job).path("events")) {
      if ("app_used".equals(e.path("kind").asText())) noted = true;
    }
    assertThat(noted).as(job(acme.anita, job).path("events").toString()).isTrue();
  }

  @Test
  @Order(5)
  void theOverviewCountsLentUsesForInsightHoldersOnly() {
    var summary = acme.anita.get("/api/organization/reach-summary?days=7");
    assertThat(summary.ok()).as(summary.body()).isTrue();
    assertThat(summary.json().path("lentUses").asInt()).isGreaterThanOrEqualTo(1);
    assertThat(who("Karan Mehta").get("/api/organization/reach-summary").status()).isEqualTo(403);
  }

  @Test
  @Order(6)
  void takingALendBackRemovesTheTools() {
    var back = acme.anita.delete("/api/organization/lends/" + lendId);
    assertThat(back.status()).as(back.body()).isEqualTo(204);
    assertThat(toolsOf("Priya Nair")).isEmpty();
  }
}
