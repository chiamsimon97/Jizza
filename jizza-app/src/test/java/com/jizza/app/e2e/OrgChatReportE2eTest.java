package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.chat.ChatScope;
import com.jizza.engine.api.memory.MemoryStore;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.orchestrator.UiAction;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.organization.BlueprintToolProvider;
import java.util.ArrayList;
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

/**
 * Organization Blueprints, Phase 5 part 2: the post card in chat that posts only on confirm, the
 * hand-back report, unit notes, and the Ad-hoc blueprint with "make a blueprint from this job".
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class OrgChatReportE2eTest extends OrgJobsSupport {

  @Autowired private BlueprintToolProvider tools;
  @Autowired private AgentDirectory agentDirectory;
  @Autowired private MemoryStore memory;

  private String featureId;
  private String adhocId;

  @BeforeAll
  void setUp() {
    acme = new AcmeApi(port).build().staff();
    featureId = publish(acme.anita, Map.of("name", "Feature idea", "kind", "company", "numberPrefix", "JOB",
        "allowConfidential", true,
        "startRule", Map.of("positions", List.of(acme.positions.get("CEO"), acme.positions.get("Delivery Manager"),
            acme.positions.get("PM Head"), acme.positions.get("Engineering Head")))),
        BlueprintJson.featureGraph(acme, null, true), BlueprintJson.featureStartForm(), BlueprintJson.featureHandBack());
    for (JsonNode b : acme.anita.get("/api/organization/blueprints").json()) {
      if ("adhoc".equals(b.path("kind").asText())) adhocId = b.path("id").asText();
    }
  }

  private UUID agentOf(ApiClient client) {
    for (JsonNode a : client.get("/api/agents").json()) {
      if (a.path("orchestrator").asBoolean(false)) return UUID.fromString(a.path("id").asText());
    }
    return UUID.fromString(client.get("/api/agents").json().get(0).path("id").asText());
  }

  private int jobCount(ApiClient by) {
    return by.get("/api/organization/jobs?status=all").json().path("items").size();
  }

  // ══════════════════════════════════════════════════════════════════════════
  // The card in chat
  // ══════════════════════════════════════════════════════════════════════════

  @Test
  @Order(1)
  void theCardPostsNothingUntilConfirmedAndDecliningPostsNothing() {
    ApiClient sanjay = acme.individual("Sanjay Iyer");
    UUID agent = agentOf(sanjay);
    int before = jobCount(who("Sanjay Iyer"));

    var offer = tools.invoke(agent, new ToolCall("1", BlueprintToolProvider.JOB_POST_DRAFT, Json.toNode(Map.of())));
    assertThat(offer.ok()).as(String.valueOf(offer.error())).isTrue();
    assertThat(offer.output().toString()).contains("Feature idea");

    var scope = ChatScope.Scope.main(UUID.fromString(acme.userIds.get("Sanjay Iyer")), UUID.randomUUID(), agent, false);
    var shown = ChatScope.run(scope, () -> tools.invoke(agent, new ToolCall("2", BlueprintToolProvider.JOB_POST_DRAFT,
        Json.toNode(Map.of("blueprintId", featureId, "title", "UPI autopay",
            "fields", Map.of("what", "UPI autopay", "why", "Customers ask", "product", "Checkout", "bogus", "x"))))));
    assertThat(shown.ok()).as(String.valueOf(shown.error())).isTrue();
    List<UiAction> cards = scope.actions().stream().filter(a -> BlueprintToolProvider.POST_CARD.equals(a.type())).toList();
    assertThat(cards).hasSize(1);
    JsonNode card = cards.get(0).payload();
    assertThat(card.path("title").asText()).isEqualTo("UPI autopay");
    assertThat(card.path("startValues").path("what").asText()).isEqualTo("UPI autopay");
    assertThat(card.path("startValues").has("bogus")).isFalse();
    assertThat(card.path("organizationId").asText()).isEqualTo(acme.workspace.toString());

    // The tool never posts; declining is a click in the browser and calls nothing.
    assertThat(jobCount(who("Sanjay Iyer"))).isEqualTo(before);

    // Confirm: the Post button posts as the person through the my-work route.
    var posted = sanjay.post("/api/me/org-work/" + acme.workspace + "/jobs", Map.of("blueprintId", featureId,
        "title", card.path("title").asText(), "startValues", card.path("startValues")));
    assertThat(posted.status()).as(posted.body()).isEqualTo(201);
    assertThat(jobCount(who("Sanjay Iyer"))).isEqualTo(before + 1);
    assertThat(posted.json().path("poster").path("name").asText()).isEqualTo("Sanjay Iyer");
  }

  // ══════════════════════════════════════════════════════════════════════════
  // The report
  // ══════════════════════════════════════════════════════════════════════════

  @Test
  @Order(2)
  void theReportListsTheFilledFieldsAndHidesWhatTheViewerMayNotSee() {
    ApiClient sanjay = who("Sanjay Iyer");
    JsonNode posted = post(sanjay, featureId, "Report check", idea("report"), Map.of());
    String id = posted.path("id").asText();
    assertThat(posted.path("report").isNull() || posted.path("report").isMissingNode()).as("no report while open").isTrue();
    claim(who("Priya Nair"), "Product management", id, "pm");
    handBack(who("Priya Nair"), id, "pm", Map.of("priority", "P1", "target_release", "2026.12"));
    handBackAsHolder(id, "ui", Map.of("screens", 4));
    handBackAsHolder(id, "ba", Map.of("user_stories", 6));
    JsonNode eng = stage(job(who("Vikram Shah"), id), "eng");
    act(who("Vikram Shah"), id, eng, "start", null);
    JsonNode done = handBack(who("Vikram Shah"), id, "eng",
        Map.of("build_link", "https://build.example/1", "release_version", "2026.12.1", "effort_days", 9));
    assertThat(done.path("status").asText()).isEqualTo("done");

    JsonNode report = job(sanjay, id).path("report");
    assertThat(report.path("filled").asInt()).isEqualTo(7);
    assertThat(report.path("total").asInt()).isEqualTo(8);
    List<String> empty = new ArrayList<>();
    for (JsonNode f : report.path("fields")) {
      if (f.path("value").isNull() || f.path("value").isMissingNode()) empty.add(f.path("key").asText());
    }
    assertThat(empty).containsExactly("known_limits");
    assertThat(report.path("stages").size()).isGreaterThanOrEqualTo(4);
    assertThat(report.path("reworkCount").asInt()).isZero();
    assertThat(report.path("summary").path("draft").asBoolean(false) || report.path("summary").isNull()
        || report.path("summary").has("text")).isTrue();

    // The hand-back notice says how complete the job came back.
    assertThat(sanjay.get("/api/notifications").body()).contains("7 of 8 fields filled");
  }

  // ══════════════════════════════════════════════════════════════════════════
  // Unit notes
  // ══════════════════════════════════════════════════════════════════════════

  @Test
  @Order(3)
  void aUnitNoteIsReadWithinTheUnitsScopeAndNotOutsideIt() {
    String unit = acme.units.get("Product management");
    var added = who("Priya Nair").post("/api/organization/units/" + unit + "/notes", Map.of("body", "PM works Tue to Sat this quarter"));
    // Priya holds a seat in the unit but is not its head: she may read, and writing needs the head or a managing scope.
    var asHead = acme.anita.post("/api/organization/units/" + unit + "/notes", Map.of("body", "Send requests to the PM Head first"));
    assertThat(asHead.status()).as(asHead.body()).isEqualTo(201);
    assertThat(added.status()).isIn(201, 403);

    var inside = who("Priya Nair").get("/api/organization/units/" + unit + "/notes");
    assertThat(inside.status()).as(inside.body()).isEqualTo(200);
    assertThat(inside.json().findValuesAsText("body")).contains("Send requests to the PM Head first");

    // Someone with no seat and no scope over the unit gets a 404, as for a unit that does not exist.
    var outside = who("Rahul Singh").get("/api/organization/units/" + unit + "/notes");
    assertThat(outside.status()).isEqualTo(404);
    assertThat(who("Rahul Singh").post("/api/organization/units/" + unit + "/notes", Map.of("body", "hi")).status()).isEqualTo(404);

    var tooLong = acme.anita.post("/api/organization/units/" + unit + "/notes", Map.of("body", "x".repeat(1001)));
    assertThat(tooLong.status()).isEqualTo(400);

    String noteId = asHead.json().path("id").asText();
    assertThat(who("Rahul Singh").delete("/api/organization/units/" + unit + "/notes/" + noteId).status()).isEqualTo(404);
    assertThat(acme.anita.delete("/api/organization/units/" + unit + "/notes/" + noteId).status()).isIn(200, 204);
  }

  // ══════════════════════════════════════════════════════════════════════════
  // Ad-hoc
  // ══════════════════════════════════════════════════════════════════════════

  @Test
  @Order(4)
  void theAdhocBlueprintExistsPublishedAndCannotBeEdited() {
    assertThat(adhocId).as("an Ad-hoc blueprint in every organization").isNotNull();
    var detail = acme.anita.get("/api/organization/blueprints/" + adhocId);
    assertThat(detail.status()).isEqualTo(200);
    assertThat(detail.json().path("summary").path("status").asText()).isEqualTo("published");
    assertThat(detail.json().path("summary").path("canEdit").asBoolean()).isFalse();
    assertThat(acme.anita.put("/api/organization/blueprints/" + adhocId, Map.of("name", "Mine")).status()).isEqualTo(403);
    assertThat(acme.anita.post("/api/organization/blueprints/" + adhocId + "/publish", Map.of()).status()).isEqualTo(403);
    assertThat(acme.anita.post("/api/organization/blueprints/" + adhocId + "/archive", Map.of()).status()).isIn(403, 404, 405);
  }

  @Test
  @Order(5)
  void anAdhocJobPassedThroughThreeUnitsBecomesADraftBlueprintWithThreeStages() {
    ApiClient sanjay = who("Sanjay Iyer");
    JsonNode posted = post(sanjay, adhocId, "Rework the invoice mail", Map.of("unit", acme.units.get("Product management"),
        "details", "The invoice email is confusing"), Map.of());
    String id = posted.path("id").asText();
    assertThat(stage(posted, "do_it").path("status").asText()).isEqualTo("waiting");

    // Unit one passes it to Engineering, Engineering passes it to the QA team, and the QA lead finishes it.
    String first = assignee(job(acme.anita, id), "do_it");
    JsonNode afterFirst = act(who(first), id, stage(job(who(first), id), "do_it"), "pass-on",
        Map.of("unitId", acme.units.get("Engineering"), "note", "Needs a developer's view"));
    assertThat(stage(afterFirst, "do_it").path("attempt").asInt()).isEqualTo(2);
    assertThat(stage(afterFirst, "do_it").path("unitName").asText()).isEqualTo("Engineering");
    String second = assignee(afterFirst, "do_it");
    assertThat(second).isNotEqualTo(first);

    // Only the holder may pass it on; a stranger to the stage is refused.
    var stranger = who("Rahul Singh").post("/api/organization/jobs/" + id + "/stages/"
        + stage(afterFirst, "do_it").path("id").asText() + "/pass-on", Map.of("unitId", acme.units.get("HR")));
    assertThat(stranger.status()).isIn(403, 404);
    // Both a unit and a seat, or neither, is a bad request, never a server error.
    var neither = who(second).post("/api/organization/jobs/" + id + "/stages/" + stage(afterFirst, "do_it").path("id").asText()
        + "/pass-on", Map.of());
    assertThat(neither.status()).isEqualTo(400);

    JsonNode afterSecond = act(who(second), id, stage(job(who(second), id), "do_it"), "pass-on",
        Map.of("unitId", acme.units.get("QA team")));
    String third = assignee(afterSecond, "do_it");
    assertThat(third).isNotEqualTo(second);
    JsonNode finished = handBack(who(third), id, "do_it", Map.of("outcome", "Rewritten and tested"));
    assertThat(finished.path("status").asText()).isEqualTo("done");
    assertThat(stages(finished, "do_it")).hasSize(3);

    // An unfinished job cannot be made into a blueprint.
    JsonNode open = post(sanjay, adhocId, "Still open", Map.of("unit", acme.units.get("HR")), Map.of());
    assertThat(who("Sanjay Iyer").post("/api/organization/jobs/" + open.path("id").asText() + "/to-blueprint", Map.of()).status())
        .isEqualTo(409);

    var made = who("Vikram Shah").post("/api/organization/jobs/" + id + "/to-blueprint", Map.of("name", "Invoice mail rework",
        "kind", "team", "ownerUnitId", acme.units.get("Engineering")));
    assertThat(made.status()).as(made.body()).isEqualTo(201);
    JsonNode draft = made.json().path("draft");
    assertThat(made.json().path("summary").path("status").asText()).as("never published for you").isNotEqualTo("published");
    long stages = 0;
    for (JsonNode n : draft.path("graph").path("nodes")) if ("stage".equals(n.path("kind").asText())) stages++;
    assertThat(stages).isEqualTo(3);
    JsonNode problems = draft.path("checkReport").path("problems");
    List<String> errors = new ArrayList<>();
    for (JsonNode p : problems) if ("ERROR".equals(p.path("severity").asText())) errors.add(p.path("code").asText());
    assertThat(errors).as("the structure checks pass").isEmpty();
  }

  @Test
  @Order(6)
  void tryingToPassOnAJobOfAnotherBlueprintIsRefused() {
    JsonNode posted = post(who("Sanjay Iyer"), featureId, "Not ad-hoc", idea("x"), Map.of());
    String id = posted.path("id").asText();
    claim(who("Priya Nair"), "Product management", id, "pm");
    JsonNode s = stage(job(who("Priya Nair"), id), "pm");
    var r = who("Priya Nair").post("/api/organization/jobs/" + id + "/stages/" + s.path("id").asText() + "/pass-on",
        Map.of("unitId", acme.units.get("HR")));
    assertThat(r.status()).isEqualTo(409);
  }

  @Test
  @Order(7)
  void aHiddenFieldIsNotInTheReportOfSomeoneOutsideItsStages() {
    Map<String, Object> hidden = BlueprintJson.field("effort_days", "number", true);
    hidden.put("onlyStages", List.of("eng"));
    List<Map<String, Object>> handBackFields = new ArrayList<>();
    for (Map<String, Object> f : BlueprintJson.featureHandBack()) {
      handBackFields.add("effort_days".equals(f.get("key")) ? hidden : f);
    }
    String bp = publish(acme.anita, Map.of("name", "Feature idea (private effort)", "kind", "company", "numberPrefix", "PRV",
        "startRule", Map.of("positions", List.of(acme.positions.get("Delivery Manager")))),
        BlueprintJson.featureGraph(acme, null, true), BlueprintJson.featureStartForm(), handBackFields);
    String id = post(who("Sanjay Iyer"), bp, "Private effort", idea("private"), Map.of()).path("id").asText();
    claim(who("Priya Nair"), "Product management", id, "pm");
    handBack(who("Priya Nair"), id, "pm", Map.of("priority", "P2", "target_release", "2027.1"));
    handBackAsHolder(id, "ui", Map.of("screens", 2));
    handBackAsHolder(id, "ba", Map.of("user_stories", 3));
    act(who("Vikram Shah"), id, stage(job(who("Vikram Shah"), id), "eng"), "start", null);
    handBack(who("Vikram Shah"), id, "eng", Map.of("build_link", "https://build.example/2", "release_version", "2027.1.1", "effort_days", 12));

    JsonNode poster = job(who("Sanjay Iyer"), id).path("report");
    assertThat(poster.path("fields").findValuesAsText("key")).doesNotContain("effort_days");
    assertThat(poster.toString()).doesNotContain("effort_days");
    JsonNode holder = job(who("Vikram Shah"), id).path("report");
    assertThat(holder.path("fields").findValuesAsText("key")).contains("effort_days");
  }
}
