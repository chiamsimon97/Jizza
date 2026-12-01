package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.dto.AgentDto;
import com.jizza.engine.api.enums.DataClassification;
import com.jizza.engine.api.memory.Actor;
import com.jizza.engine.api.enums.MemoryCategory;
import com.jizza.engine.api.memory.MemoryDraft;
import com.jizza.engine.api.memory.MemoryScope;
import com.jizza.engine.api.memory.MemoryStore;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.organization.BlueprintToolProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Organization Blueprints, Phase 5 part 1: "When a job reaches me", the agent tools under the
 * person's own guardrails, and the memory rules of 2.12 (Fixture G, item 6). Runs start after the
 * assignment commits, so every check polls.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class OrgPersonalE2eTest extends OrgJobsSupport {

  @Autowired private JdbcTemplate jdbc;
  @Autowired private BlueprintToolProvider tools;
  @Autowired private AgentDirectory agentDirectory;
  @Autowired private MemoryStore memory;

  private String featureId;
  private String workflowId;
  private ApiClient priyaPersonal;
  private UUID priyaAgent;
  private UUID priyaUser;

  private static final String WORKFLOW = "Priya's PM helper";

  @BeforeAll
  void setUp() {
    acme = new AcmeApi(port).build().staff();
    featureId = publish(acme.anita, Map.of("name", "Feature idea", "kind", "company", "numberPrefix", "JOB",
        "allowConfidential", true,
        "startRule", Map.of("positions", List.of(acme.positions.get("CEO"), acme.positions.get("Delivery Manager"),
            acme.positions.get("PM Head"), acme.positions.get("Engineering Head")))),
        BlueprintJson.featureGraph(acme, null, true), BlueprintJson.featureStartForm(), BlueprintJson.featureHandBack());
    priyaPersonal = acme.individual("Priya Nair");
    priyaUser = UUID.fromString(acme.userIds.get("Priya Nair"));
    priyaAgent = agentOf(priyaPersonal);
    String graph = """
        {"nodes":[{"id":"start","type":"TRIGGER"},
          {"id":"read","type":"ORG_JOB","config":{"action":"read"}},
          {"id":"fill","type":"ORG_JOB","config":{"action":"fill","arguments":{"fields":{"priority":"P2","target_release":"2027.1"}}}},
          {"id":"hand","type":"ORG_JOB","config":{"action":"hand_back"}},
          {"id":"end","type":"END"}],
         "edges":[{"from":"start","to":"read"},{"from":"read","to":"fill"},{"from":"fill","to":"hand"},{"from":"hand","to":"end"}]}""";
    var saved = priyaPersonal.post("/api/workflows", Map.of("name", WORKFLOW, "graph", Json.read(graph),
        "triggerConfig", Map.of("kind", "org_job_reaches_me", "organizationId", acme.workspace.toString(),
            "blueprintId", featureId, "stage", "PM")));
    assertThat(saved.ok()).as(saved.body()).isTrue();
    workflowId = saved.json().path("id").asText();
    var on = priyaPersonal.put("/api/workflows/" + workflowId + "/enabled", Map.of("enabled", true));
    assertThat(on.ok()).as(on.body()).isTrue();
    acme.stepUp(priyaPersonal);
  }

  private UUID agentOf(ApiClient client) {
    for (JsonNode a : client.get("/api/agents").json()) {
      if (a.path("orchestrator").asBoolean(false)) return UUID.fromString(a.path("id").asText());
    }
    return UUID.fromString(client.get("/api/agents").json().get(0).path("id").asText());
  }

  private static boolean until(Supplier<Boolean> condition) {
    long end = System.currentTimeMillis() + 20_000;
    while (System.currentTimeMillis() < end) {
      if (condition.get()) return true;
      try {
        Thread.sleep(250);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return false;
      }
    }
    return condition.get();
  }

  private List<JsonNode> events(String job, String kind) {
    List<JsonNode> out = new ArrayList<>();
    for (JsonNode e : job(acme.anita, job).path("events")) if (kind.equals(e.path("kind").asText())) out.add(e);
    return out;
  }

  private String diagnostics(String job) {
    return jdbc.queryForList("select r.status, r.error, r.current_node from workflow_runs r where r.workflow_id = ?::uuid",
        workflowId).toString() + " steps=" + jdbc.queryForList(
        "select s.node_id, s.status, s.error from workflow_run_steps s join workflow_runs r on r.id = s.run_id where r.workflow_id = ?::uuid",
        workflowId) + " events=" + job(acme.anita, job).path("events");
  }

  private void pause(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private String postIdea(String title, Map<String, Object> extra) {
    return post(who("Sanjay Iyer"), featureId, title, idea(title), extra).path("id").asText();
  }

  // ══════════════════════════════════════════════════════════════════════════
  // The trigger and the default guardrails
  // ══════════════════════════════════════════════════════════════════════════

  @Test
  @Order(1)
  void theWorkflowStartsOnceOnClaimFillsTheReturnsAndAsksBeforeHandBack() {
    String id = postIdea("Autopay", Map.of());
    // The PM stage waits in a queue: nothing starts until somebody claims it.
    pause(1_500);
    assertThat(events(id, "workflow_started")).isEmpty();

    claim(who("Priya Nair"), "Product management", id, "pm");
    boolean filled = until(() -> !events(id, "draft_saved").isEmpty());
    assertThat(filled).as("the run filled the returns: " + diagnostics(id)).isTrue();
    assertThat(events(id, "workflow_started")).hasSize(1);
    JsonNode saved = events(id, "draft_saved").get(0);
    assertThat(saved.path("actorName").asText()).isEqualTo("Priya Nair's workflow " + WORKFLOW);

    // Hand back asks by default: the stage is still hers and nothing was handed back.
    pause(1_500);
    assertThat(events(id, "handed_back")).isEmpty();
    assertThat(stage(job(acme.anita, id), "pm").path("status").asText()).isIn("waiting", "active");

    // A repeated claim does not start it again.
    var again = who("Priya Nair").post("/api/organization/jobs/" + id + "/stages/"
        + stage(job(acme.anita, id), "pm").path("id").asText() + "/claim", Map.of());
    assertThat(again.ok()).isTrue();
    pause(1_000);
    assertThat(events(id, "workflow_started")).hasSize(1);
    assertThat(events(id, "draft_saved")).hasSize(1);
  }

  @Test
  @Order(2)
  void theTriggerCarriesIdsAndNamesAndNoField() {
    List<String> runs = jdbc.queryForList("select id::text from workflow_runs where workflow_id = ?::uuid",
        String.class, workflowId);
    assertThat(runs).isNotEmpty();
    String context = priyaPersonal.get("/api/runs/" + runs.get(0)).json().path("context").path("nodes")
        .path("start").toString();
    assertThat(context).contains("org_job_reaches_me").contains("JOB-");
    assertThat(context).doesNotContain("Autopay").doesNotContain("Customers ask for it");
  }

  @Test
  @Order(3)
  void withHandBackSetToAllowItHandsBackOnItsOwnAndBothEventsNameTheWorkflow() {
    var rule = priyaPersonal.put("/api/guardrails/rules", Map.of("agentId", priyaAgent.toString(),
        "toolRef", BlueprintToolProvider.STAGE_HAND_BACK, "rule", "ALLOW", "precedence", 1,
        "workflowId", workflowId));
    assertThat(rule.ok()).as(rule.body()).isTrue();

    String id = postIdea("Wallet top-up", Map.of());
    claim(who("Priya Nair"), "Product management", id, "pm");
    assertThat(until(() -> !events(id, "handed_back").isEmpty())).as("the run handed the stage back").isTrue();
    String actor = "Priya Nair's workflow " + WORKFLOW;
    assertThat(events(id, "draft_saved").get(0).path("actorName").asText()).isEqualTo(actor);
    assertThat(events(id, "handed_back").get(0).path("actorName").asText()).isEqualTo(actor);
    assertThat(stage(job(acme.anita, id), "pm").path("status").asText()).isEqualTo("done");
  }

  @Test
  @Order(4)
  void aConfidentialJobStartsNothing() {
    String id = postIdea("Reorg plan", Map.of("confidential", true));
    var queue = who("Priya Nair").get("/api/organization/units/" + acme.units.get("Product management") + "/queue");
    JsonNode item = null;
    for (JsonNode q : queue.json()) if (q.path("jobId").asText().equals(id)) item = q;
    if (item != null) {
      who("Priya Nair").post("/api/organization/jobs/" + id + "/stages/" + item.path("runId").asText() + "/claim", Map.of());
    }
    pause(2_000);
    assertThat(events(id, "workflow_started")).isEmpty();
    assertThat(events(id, "draft_saved")).isEmpty();
  }

  // ══════════════════════════════════════════════════════════════════════════
  // The tools
  // ══════════════════════════════════════════════════════════════════════════

  private com.jizza.engine.api.tool.ToolResult call(UUID agent, String tool, Map<String, Object> args) {
    return tools.invoke(agent, new ToolCall(UUID.randomUUID().toString(), tool, Json.toNode(args)));
  }

  @Test
  @Order(5)
  void theToolsReadAndFillAsThePersonAndRefuseConfidentialJobsAndStrangers() {
    // Switched off, so the tools' own results are the ones under test.
    assertThat(priyaPersonal.put("/api/workflows/" + workflowId + "/enabled", Map.of("enabled", false)).ok()).isTrue();
    String id = postIdea("Dark mode", Map.of());
    claim(who("Priya Nair"), "Product management", id, "pm");

    var mine = call(priyaAgent, BlueprintToolProvider.MY_WORK, Map.of());
    assertThat(mine.ok()).as(mine.error()).isTrue();
    assertThat(mine.output().path("items").findValuesAsText("job")).anyMatch(n -> n.startsWith("JOB-"));

    var read = call(priyaAgent, BlueprintToolProvider.JOB_READ, Map.of("jobId", id));
    assertThat(read.ok()).as(read.error()).isTrue();
    assertThat(read.output().path("level").asText()).isEqualTo("full");

    var filled = call(priyaAgent, BlueprintToolProvider.STAGE_FILL, Map.of("jobId", id, "fields", Map.of("priority", "P1")));
    assertThat(filled.ok()).as(filled.error()).isTrue();
    assertThat(events(id, "draft_saved").stream().map(e -> e.path("actorName").asText()))
        .contains("Priya Nair's agent");

    // Meera has no stage on this job: the use case refuses, as it does on the screens.
    UUID karan = agentOf(acme.individual("Meera Joshi"));
    var refused = call(karan, BlueprintToolProvider.JOB_READ, Map.of("jobId", id));
    assertThat(refused.ok()).isFalse();

    // A confidential job is refused to agents whoever asks.
    String secret = postIdea("Layoffs", Map.of("confidential", true));
    var confidential = call(priyaAgent, BlueprintToolProvider.JOB_READ, Map.of("jobId", secret));
    assertThat(confidential.ok()).isFalse();

    // A person who is not a member of any organization gets nothing.
    ApiClient stranger = acme.signUp("stranger-" + UUID.randomUUID() + "@acme.test", Map.of());
    UUID strangerAgent = agentOf(stranger);
    assertThat(tools.toolsFor(strangerAgent)).isEmpty();
    var nothing = call(strangerAgent, BlueprintToolProvider.JOB_READ, Map.of("jobId", id));
    assertThat(nothing.ok()).isFalse();
    assertThat(nothing.error()).startsWith("not allowed by");
    assertThat(priyaPersonal.put("/api/workflows/" + workflowId + "/enabled", Map.of("enabled", true)).ok()).isTrue();
  }

  @Test
  @Order(6)
  void theToolsRefuseWhenTheAccountSwitchesAgentReadingOff() {
    var off = acme.anita.put("/api/organization/settings", Map.of("membersAgentsMayRead", false));
    assertThat(off.ok()).as(off.body()).isTrue();
    try {
      var read = call(priyaAgent, BlueprintToolProvider.MY_WORK, Map.of());
      assertThat(read.ok()).isFalse();
      assertThat(read.error()).startsWith("not allowed by Acme Soft");
    } finally {
      assertThat(acme.anita.put("/api/organization/settings", Map.of("membersAgentsMayRead", true)).ok()).isTrue();
    }
    assertThat(call(priyaAgent, BlueprintToolProvider.MY_WORK, Map.of()).ok()).isTrue();
  }

  // ══════════════════════════════════════════════════════════════════════════
  // Memory (spec 2.12, Fixture G item 6)
  // ══════════════════════════════════════════════════════════════════════════

  @Test
  @Order(7)
  void whoseMemoryIsWhoseCountsOnlyTheCallersOwnAndOpensNobodyElses() {
    UUID ws = acme.workspace;
    memory.remember(priyaUser, new MemoryDraft(MemoryCategory.PREFERENCE, "Prefers quarterly planning zebracornflake",
        null, null, null, null, null, null, "org:" + ws + ";job:x", null, List.of(), null, null), Actor.system());
    memory.remember(priyaUser, MemoryDraft.of(MemoryCategory.PREFERENCE, "Likes green tea"), Actor.system());

    JsonNode mine = priyaPersonal.get("/api/me/org-memory").json();
    JsonNode acmeEntry = null;
    for (JsonNode a : mine.path("accounts")) if (a.path("workspaceId").asText().equals(ws.toString())) acmeEntry = a;
    assertThat(acmeEntry).isNotNull();
    assertThat(acmeEntry.path("memories").asInt()).isEqualTo(1);
    assertThat(acmeEntry.path("agentsMayRemember").asBoolean()).isFalse();
    assertThat(acmeEntry.path("agentsMayRead").asBoolean()).isTrue();
    assertThat(mine.toString()).doesNotContain("zebracornflake");

    // Nobody else sees Priya's memory: not in their count, not in the memory routes, not with the Owner's session.
    for (String other : new String[] {"Karan Mehta", "Meera Joshi"}) {
      JsonNode theirs = acme.individual(other).get("/api/me/org-memory").json();
      for (JsonNode a : theirs.path("accounts")) assertThat(a.path("memories").asInt()).isZero();
      assertThat(acme.individual(other).get("/api/memory").body()).doesNotContain("zebracornflake");
    }
    assertThat(acme.anita.get("/api/memory").body()).doesNotContain("zebracornflake");
    // Asking for another account's forget is a 404, and a stranger sees no accounts.
    ApiClient stranger = acme.signUp("stranger2-" + UUID.randomUUID() + "@acme.test", Map.of());
    assertThat(stranger.get("/api/me/org-memory").json().path("accounts")).isEmpty();
    assertThat(stranger.post("/api/me/org-memory/" + ws + "/forget", Map.of()).status()).isEqualTo(404);
  }

  @Test
  @Order(8)
  void insideAnOrganizationRunRestrictedAndHealthMemoriesAreNotReturned() {
    memory.remember(priyaUser, new MemoryDraft(MemoryCategory.PREFERENCE, "Knee surgery in March yakmarker",
        null, null, DataClassification.HEALTH, null, null, null, null, null, List.of(), null, null), Actor.system());
    memory.remember(priyaUser, MemoryDraft.of(MemoryCategory.PREFERENCE, "Plain note yakmarker"), Actor.system());
    var normal = memory.search(priyaUser, "yakmarker", MemoryScope.everyDomain(), 10);
    assertThat(normal).hasSize(2);
    var inRun = memory.search(priyaUser, "yakmarker", MemoryScope.everyDomain().withoutSensitive(), 10);
    assertThat(inRun).extracting(m -> m.content()).containsExactly("Plain note yakmarker");
  }

  // ══════════════════════════════════════════════════════════════════════════
  // Leaving
  // ══════════════════════════════════════════════════════════════════════════

  @Test
  @Order(9)
  void whenTheMembershipEndsTheWorkflowIsSwitchedOffAndWhatWasLearnedIsForgotten() {
    acme.stepUp(who("Priya Nair"));
    var left = who("Priya Nair").delete("/api/workspaces/current/membership");
    assertThat(left.ok()).as(left.body()).isTrue();

    JsonNode after = null;
    for (JsonNode w : priyaPersonal.get("/api/workflows").json()) if (w.path("id").asText().equals(workflowId)) after = w;
    assertThat(after).isNotNull();
    assertThat(after.path("enabled").asBoolean()).isFalse();
    assertThat(memory.list(priyaUser, com.jizza.engine.api.memory.MemoryFilter.all(1000)))
        .extracting(m -> m.content()).noneMatch(c -> c.contains("zebracornflake")).anyMatch(c -> c.contains("green tea"));
    assertThat(priyaPersonal.get("/api/notifications").body()).contains("You left Acme Soft");
  }

  @Test
  @Order(10)
  void theTriggerIsSetFromTheApiKeptOnResaveAndRefusedForAnOrganizationTheyLeft() {
    var resaved = priyaPersonal.post("/api/workflows", Map.of("id", workflowId, "name", WORKFLOW,
        "graph", Json.read("{\"nodes\":[{\"id\":\"start\",\"type\":\"TRIGGER\"},{\"id\":\"end\",\"type\":\"END\"}],"
            + "\"edges\":[{\"from\":\"start\",\"to\":\"end\"}]}")));
    assertThat(resaved.ok()).as(resaved.body()).isTrue();
    assertThat(resaved.json().path("triggerConfig").path("kind").asText()).isEqualTo("org_job_reaches_me");

    var refused = priyaPersonal.put("/api/me/org-work/workflow-trigger/" + workflowId,
        Map.of("organizationId", acme.workspace.toString()));
    assertThat(refused.status()).isEqualTo(404);
    var stranger = who("Karan Mehta").put("/api/me/org-work/workflow-trigger/" + workflowId, Map.of());
    assertThat(stranger.status()).isEqualTo(404);

    var cleared = priyaPersonal.put("/api/me/org-work/workflow-trigger/" + workflowId, Map.of());
    assertThat(cleared.ok()).as(cleared.body()).isTrue();
    assertThat(cleared.json().path("triggerConfig").isNull() || cleared.json().path("triggerConfig").isMissingNode()).isTrue();
  }
}
