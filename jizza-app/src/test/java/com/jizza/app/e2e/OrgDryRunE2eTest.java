package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Organization Blueprints, Phase 3 part 4 on the server: a dry run of Feature idea names a person for every
 * stage, the same people the real run picks, and writes nothing; and the publish health check warns without
 * ever blocking.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OrgDryRunE2eTest extends OrgJobsSupport {

  @Autowired private JdbcTemplate jdbc;

  private String deliveryId;
  private String featureId;

  @BeforeAll
  void setUp() {
    acme = new AcmeApi(port).build().staff();
    deliveryId = publish(who("Vikram Shah"), Map.of("name", "Engineering delivery", "kind", "team", "ownerUnitId", acme.units.get("Engineering"),
        "numberPrefix", "ENG", "startRule", Map.of("positions", List.of(acme.positions.get("Engineering Head")))),
        BlueprintJson.deliveryGraph(acme), BlueprintJson.deliveryStartForm(), BlueprintJson.deliveryHandBack());
    featureId = publish(acme.anita, Map.of("name", "Feature idea", "kind", "company", "numberPrefix", "JOB",
        "startRule", Map.of("positions", List.of(acme.positions.get("CEO"), acme.positions.get("Delivery Manager"),
            acme.positions.get("PM Head"), acme.positions.get("Engineering Head")))),
        BlueprintJson.featureGraph(acme, deliveryId, true), BlueprintJson.featureStartForm(), BlueprintJson.featureHandBack());
    // Fixture A's load: Farah has three open stages and Rohit one, so least busy picks Rohit for BA.
    publishBusy("Busy Farah", "BZF", "Business analysis/BA Lead", 3);
    publishBusy("Busy Rohit", "BZR", "Business analysis/Business Analyst", 1);
  }

  private void publishBusy(String name, String prefix, String seat, int jobs) {
    String id = publish(acme.anita, Map.of("name", name, "kind", "company", "numberPrefix", prefix),
        BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"),
            BlueprintJson.stage("w", "Busy", Map.of("kind", "seat", "seatId", acme.seats.get(seat)), "seat_holder", List.of(), List.of()),
            BlueprintJson.simple("done", "hand_back", "Hand back")), BlueprintJson.chain("start", "w", "done")), List.of(), List.of());
    for (int i = 0; i < jobs; i++) post(acme.anita, id, name + " " + i, Map.of(), Map.of());
  }

  private Map<String, Long> counts() {
    Map<String, Long> out = new HashMap<>();
    for (String table : List.of("org_job", "org_stage_run", "org_job_event", "org_job_counter", "org_job_participant", "notifications", "audit_log")) {
      try {
        out.put(table, jdbc.queryForObject("select count(*) from " + table, Long.class));
      } catch (RuntimeException e) {
        // a table this build does not have
      }
    }
    out.put("org_job_numbers", jdbc.queryForObject("select coalesce(sum(next_number), 0) from org_job_counter", Long.class));
    return out;
  }

  private JsonNode step(JsonNode steps, String nodeId) {
    for (JsonNode s : steps) if (s.path("nodeId").asText().equals(nodeId)) return s;
    return null;
  }

  @Test
  void aDryRunOfFeatureIdeaNamesAPersonForEveryStageLikeTheRealRunAndWritesNothing() {
    var before = counts();
    var run = acme.anita.post("/api/organization/blueprints/" + featureId + "/dry-run", Map.of("priority", "high"));
    assertThat(run.status()).as(run.body()).isEqualTo(200);
    JsonNode r = run.json();
    assertThat(counts()).as("a dry run writes no row and advances no number").isEqualTo(before);
    assertThat(r.path("complete").asBoolean()).isTrue();
    JsonNode steps = r.path("steps");
    assertThat(step(steps, "pm").path("assigneeKind").asText()).as("the PM stage waits in a team queue").isEqualTo("queue");
    assertThat(step(steps, "ba").path("assignee").asText()).isEqualTo("Rohit Bansal");
    assertThat(step(steps, "ba").path("why").asText()).startsWith("Least busy:").contains("Rohit Bansal 1").contains("Farah Khan 3");
    assertThat(step(steps, "ui").path("assignee").asText()).isEqualTo("Arjun Das");
    assertThat(step(steps, "eng").path("assignee").asText()).isEqualTo("Vikram Shah");
    assertThat(step(steps, "eng").path("teamBlueprint").asText()).isEqualTo("Engineering delivery");
    JsonNode child = step(steps, "eng").path("childSteps");
    assertThat(child).as("the team blueprint's route runs too").isNotEmpty();
    assertThat(step(child, "triage").path("assignee").asText()).isEqualTo("Vikram Shah");
    assertThat(step(child, "frontend").path("assignee").asText()).isEqualTo("Neha Gupta");
    assertThat(step(child, "qa").path("assignee").asText()).isEqualTo("Divya Menon");
    assertThat(step(child, "backend").path("assigneeKind").asText()).isEqualTo("queue");
    for (JsonNode s : steps) {
      if (s.path("kind").asText().equals("stage") || s.path("kind").asText().equals("gate")) {
        assertThat(s.path("assigneeKind").asText().isEmpty()).isFalse();
        assertThat(s.path("assignee").asText()).as("a name for " + s.path("name").asText()).isNotBlank();
      }
      assertThat(s.path("needsMissing")).as("needs of " + s.path("name").asText()).isEmpty();
    }
    // The whole hand-back contract is covered, and says who fills each field.
    for (JsonNode c : r.path("coverage")) {
      if (c.path("required").asBoolean()) assertThat(c.path("covered").asBoolean()).as(c.path("key").asText()).isTrue();
    }
    assertThat(r.path("estimatePath")).isNotNull();

    // The real run picks the same people.
    JsonNode real = post(who("Sanjay Iyer"), featureId, "Same as the dry run", idea("x"), Map.of());
    claim(who("Priya Nair"), "Product management", real.path("id").asText(), "pm");
    JsonNode afterPm = handBack(who("Priya Nair"), real.path("id").asText(), "pm", Map.of("priority", "P1", "target_release", "2026.12"));
    assertThat(assignee(afterPm, "ba")).isEqualTo(step(steps, "ba").path("assignee").asText());
    assertThat(assignee(afterPm, "ui")).isEqualTo(step(steps, "ui").path("assignee").asText());
    // Round robin did not advance because of the dry run: the real UI stage went to the first designer.
    var rerun = acme.anita.post("/api/organization/blueprints/" + featureId + "/dry-run", Map.of());
    assertThat(step(rerun.json().path("steps"), "ui").path("assignee").asText()).isEqualTo("Isha Sen");

    // A stranger to the account cannot run it; the published or the draft version is chosen by name.
    ApiClient outsider = acme.signUp("dry-outsider-" + UUID.randomUUID() + "@jizza.local", Map.of());
    assertThat(outsider.post("/api/organization/blueprints/" + featureId + "/dry-run", Map.of()).status()).isEqualTo(404);
    assertThat(acme.anita.post("/api/organization/blueprints/" + featureId + "/dry-run", Map.of("priority", "galaxy")).status()).isEqualTo(400);
    assertThat(acme.anita.post("/api/organization/blueprints/" + UUID.randomUUID() + "/dry-run", Map.of()).status()).isEqualTo(404);
    assertThat(acme.anita.post("/api/organization/blueprints/" + featureId + "/dry-run", Map.of("version", "published")).json()
        .path("version").asText()).startsWith("v");
  }

  @Test
  void aDryRunShowsWhichNeedsNoEarlierStepReturnsAndWhichChoiceItTakes() {
    Map<String, Object> graph = BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"),
        BlueprintJson.stage("first", "First", BlueprintJson.unit(acme.units.get("Engineering")), "head_of_unit", List.of("zzz"), List.of(),
            BlueprintJson.choice("kind", "small", "large")),
        BlueprintJson.node("choose", "choose_path", "Size?", Map.of("cases", List.of(Map.of("id", "big", "condition", "record.kind == 'large'")))),
        BlueprintJson.stage("big", "Big work", BlueprintJson.unit(acme.units.get("Backend squad")), "head_of_unit", List.of(), List.of()),
        BlueprintJson.stage("small", "Small work", BlueprintJson.unit(acme.units.get("Frontend squad")), "head_of_unit", List.of(), List.of()),
        BlueprintJson.simple("done", "hand_back", "Hand back")),
        List.of(BlueprintJson.edge("start", "first"), BlueprintJson.edge("first", "choose"), BlueprintJson.edge("choose", "big", "big"),
            BlueprintJson.edge("choose", "small", "else"), BlueprintJson.edge("big", "done"), BlueprintJson.edge("small", "done")));
    var created = acme.anita.post("/api/organization/blueprints", Map.of("name", "Needs and choices", "kind", "company", "numberPrefix", "NAC"));
    String id = created.json().path("summary").path("id").asText();
    assertThat(acme.anita.put("/api/organization/blueprints/" + id, Map.of("graph", graph, "startForm", List.of(), "handBack", List.of())).ok()).isTrue();
    JsonNode small = acme.anita.post("/api/organization/blueprints/" + id + "/dry-run", Map.of("returns", Map.of("kind", "small"))).json();
    assertThat(step(small.path("steps"), "first").path("needsMissing").get(0).asText()).isEqualTo("zzz");
    assertThat(step(small.path("steps"), "first").path("note").asText()).contains("zzz");
    assertThat(step(small.path("steps"), "small").path("assignee").asText()).isEqualTo("Neha Gupta");
    assertThat(step(small.path("steps"), "big")).isNull();
    assertThat(small.path("notes").toString()).contains("else");
    JsonNode large = acme.anita.post("/api/organization/blueprints/" + id + "/dry-run", Map.of("returns", Map.of("kind", "large"))).json();
    assertThat(step(large.path("steps"), "big").path("assignee").asText()).isEqualTo("Ravi Kumar");
    assertThat(step(large.path("steps"), "small")).isNull();
  }

  @Test
  void thePublishHealthCheckWarnsOfWhatWouldGoWrongAndNeverBlocks() {
    // Stages: a vacant seat (QA Engineer), a one-seat unit with no stand-in (HR), and a gate the poster could reach (Engineering Head).
    Map<String, Object> gate = BlueprintJson.node("g", "gate", "Head approval", new java.util.LinkedHashMap<>(Map.of(
        "target", Map.of("kind", "seat", "seatId", acme.seats.get("Engineering/Engineering Head")), "rule", "seat_holder", "sendBackTo", List.of())));
    Map<String, Object> graph = BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"),
        BlueprintJson.stage("qa", "QA check", Map.of("kind", "seat", "seatId", acme.seats.get("QA team/QA Engineer")), "seat_holder", List.of(), List.of()),
        BlueprintJson.stage("hr", "HR step", BlueprintJson.unit(acme.units.get("HR")), "head_of_unit", List.of(), List.of()),
        gate, BlueprintJson.simple("done", "hand_back", "Hand back")), BlueprintJson.chain("start", "qa", "hr", "g", "done"));
    var created = acme.anita.post("/api/organization/blueprints", Map.of("name", "Needs attention", "kind", "company", "numberPrefix", "NAT",
        "startRule", Map.of("positions", List.of(acme.positions.get("Engineering Head")))));
    String id = created.json().path("summary").path("id").asText();
    assertThat(acme.anita.put("/api/organization/blueprints/" + id, Map.of("graph", graph, "startForm", List.of(), "handBack", List.of())).ok()).isTrue();
    var health = acme.anita.get("/api/organization/blueprints/" + id + "/health");
    assertThat(health.status()).as(health.body()).isEqualTo(200);
    List<String> codes = health.json().findValuesAsText("code");
    assertThat(codes).contains("vacant_seat", "single_seat", "gate_reaches_poster");
    var published = acme.anita.post("/api/organization/blueprints/" + id + "/publish", Map.of());
    assertThat(published.status()).as("warnings never block").isEqualTo(200);
    assertThat(published.json().path("summary").path("status").asText()).isEqualTo("published");
    assertThat(published.json().path("health").findValuesAsText("code")).contains("vacant_seat", "single_seat", "gate_reaches_poster");
    // Nobody may start a blueprint with no start rule.
    var closed = acme.anita.post("/api/organization/blueprints", Map.of("name", "Closed door", "kind", "company", "numberPrefix", "CLD"));
    String closedId = closed.json().path("summary").path("id").asText();
    assertThat(acme.anita.get("/api/organization/blueprints/" + closedId + "/health").json().findValuesAsText("code")).contains("nobody_may_start");
    assertThat(who("Rahul Singh").get("/api/organization/blueprints/" + id + "/health").status()).as("not his to see").isEqualTo(404);
  }
}
