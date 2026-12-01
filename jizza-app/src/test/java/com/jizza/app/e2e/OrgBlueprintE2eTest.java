package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Organization Blueprints, Phase 2 part 1 through the API: drawing, saving and publishing the Feature
 * idea and Engineering delivery blueprints, the check refusing a hand-back field missing on a path,
 * versions that never change, and what each person may see and change.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class OrgBlueprintE2eTest extends E2eSupport {

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate jdbc;

  private static Map<String, Object> draft(Map<String, Object> graph, List<Map<String, Object>> start,
                                           List<Map<String, Object>> handBack) {
    Map<String, Object> body = new HashMap<>();
    body.put("graph", graph);
    body.put("startForm", start);
    body.put("handBack", handBack);
    return body;
  }

  private String createDelivery(AcmeApi acme, ApiClient by) {
    var created = by.post("/api/organization/blueprints", Map.of("name", "Engineering delivery", "kind", "team",
        "ownerUnitId", acme.units.get("Engineering"), "numberPrefix", "ENG", "allowConfidential", false,
        "startRule", Map.of("positions", List.of(acme.positions.get("Engineering Head")))));
    assertThat(created.status()).as(created.body()).isEqualTo(201);
    String id = created.json().path("summary").path("id").asText();
    var saved = by.put("/api/organization/blueprints/" + id, draft(BlueprintJson.deliveryGraph(acme),
        BlueprintJson.deliveryStartForm(), BlueprintJson.deliveryHandBack()));
    assertThat(saved.ok()).as(saved.body()).isTrue();
    assertThat(saved.json().path("report").path("problems").toString()).as("no errors").doesNotContain("\"ERROR\"");
    return id;
  }

  private String createFeature(AcmeApi acme, String team) {
    var created = acme.anita.post("/api/organization/blueprints", Map.of("name", "Feature idea", "kind", "company",
        "description", "From a manager's idea to a plan", "numberPrefix", "JOB", "allowConfidential", true,
        "startRule", Map.of("positions", List.of(acme.positions.get("CEO"), acme.positions.get("Delivery Manager"),
            acme.positions.get("PM Head"), acme.positions.get("Engineering Head")))));
    assertThat(created.status()).as(created.body()).isEqualTo(201);
    String id = created.json().path("summary").path("id").asText();
    var saved = acme.anita.put("/api/organization/blueprints/" + id, draft(BlueprintJson.featureGraph(acme, team, true),
        BlueprintJson.featureStartForm(), BlueprintJson.featureHandBack()));
    assertThat(saved.ok()).as(saved.body()).isTrue();
    return id;
  }

  @Test
  void featureIdeaAndEngineeringDeliveryAreDrawnCheckedAndPublished() {
    AcmeApi acme = new AcmeApi(port).build();
    ApiClient vikram = acme.join("Vikram Shah", "USER", "Engineering/Engineering Head");
    acme.join("Sanjay Iyer", "USER", "Delivery/Delivery Manager");

    // Vikram's position lets him draw and publish the blueprint of his own unit.
    String deliveryId = createDelivery(acme, vikram);
    var detail = vikram.get("/api/organization/blueprints/" + deliveryId).json();
    assertThat(detail.path("summary").path("status").asText()).isEqualTo("draft");
    assertThat(detail.path("summary").path("canEdit").asBoolean()).isTrue();
    assertThat(detail.path("summary").path("canStart").asBoolean()).as("not published yet").isFalse();
    assertThat(detail.path("draft").path("graph").path("nodes")).hasSize(12);
    var published = vikram.post("/api/organization/blueprints/" + deliveryId + "/publish", Map.of());
    assertThat(published.ok()).as(published.body()).isTrue();
    assertThat(published.json().path("summary").path("status").asText()).isEqualTo("published");
    assertThat(published.json().path("summary").path("currentVersion").asInt()).isEqualTo(1);
    assertThat(published.json().path("published").path("publishedByName").asText()).isEqualTo("Vikram Shah");
    assertThat(published.json().path("draft").isNull()).isTrue();

    // Feature idea, a company blueprint, opens it from Engineering and promises the whole hand-back.
    String featureId = createFeature(acme, deliveryId);
    var feature = acme.anita.post("/api/organization/blueprints/" + featureId + "/publish", Map.of());
    assertThat(feature.ok()).as(feature.body()).isTrue();
    assertThat(feature.json().path("published").path("checkReport").path("problems").toString()).doesNotContain("\"ERROR\"");

    // Who may start it: Sanjay's Delivery Manager position is in the start rule; Vikram's is too.
    ApiClient sanjay = acme.people.get("Sanjay Iyer");
    var listed = sanjay.get("/api/organization/blueprints").json();
    assertThat(listed.findValuesAsText("name")).contains("Feature idea");
    JsonNode sanjayFeature = null;
    for (JsonNode b : listed) if (b.path("name").asText().equals("Feature idea")) sanjayFeature = b;
    assertThat(sanjayFeature.path("canStart").asBoolean()).isTrue();
    assertThat(sanjayFeature.path("canEdit").asBoolean()).isFalse();
    assertThat(sanjay.get("/api/organization/blueprints/" + featureId).json().path("draft").isNull()).isTrue();
    assertThat(sanjay.put("/api/organization/blueprints/" + featureId, Map.of("name", "Mine")).status()).isEqualTo(403);
    assertThat(sanjay.post("/api/organization/blueprints/" + featureId + "/publish", Map.of()).status()).isEqualTo(403);

    // Where Engineering delivery is used, and that it cannot be archived while a published blueprint opens it.
    var used = acme.anita.get("/api/organization/blueprints/" + deliveryId + "/used-by").json();
    assertThat(used).hasSize(1);
    assertThat(used.get(0).path("blueprintName").asText()).isEqualTo("Feature idea");
    assertThat(used.get(0).path("stage").asText()).isEqualTo("Engineering");
    var refused = acme.anita.post("/api/organization/blueprints/" + deliveryId + "/archive", Map.of());
    assertThat(refused.status()).as(refused.body()).isEqualTo(409);
    assertThat(refused.body()).contains("Feature idea");
    assertThat(acme.anita.post("/api/organization/blueprints/" + featureId + "/archive", Map.of()).ok()).isTrue();
    assertThat(acme.anita.post("/api/organization/blueprints/" + deliveryId + "/archive", Map.of()).ok()).isTrue();
    assertThat(acme.anita.get("/api/organization/blueprints").json().findValuesAsText("name")).doesNotContain("Feature idea");
    assertThat(acme.anita.get("/api/organization/blueprints?includeArchived=true").json().findValuesAsText("name"))
        .contains("Feature idea", "Engineering delivery");
    // An archived blueprint takes no more changes.
    assertThat(acme.anita.put("/api/organization/blueprints/" + featureId, Map.of("name", "Again")).status()).isEqualTo(409);
  }

  @Test
  void publishIsRefusedWhenAHandBackFieldIsMissingAndTheErrorNamesTheFieldAndTheStep() {
    AcmeApi acme = new AcmeApi(port).build();
    var created = acme.anita.post("/api/organization/blueprints", Map.of("name", "Feature idea", "kind", "company"));
    String id = created.json().path("summary").path("id").asText();
    // Without the UI stage nothing returns "screens", but Engineering needs it and the hand-back promises it.
    var saved = acme.anita.put("/api/organization/blueprints/" + id, draft(BlueprintJson.featureGraph(acme, null, false),
        BlueprintJson.featureStartForm(), BlueprintJson.featureHandBack()));
    assertThat(saved.ok()).as("saving a draft is never refused for a check: %s", saved.body()).isTrue();
    assertThat(saved.json().path("report").path("problems").toString()).contains("\"ERROR\"").contains("screens");

    var refused = acme.anita.post("/api/organization/blueprints/" + id + "/publish", Map.of());
    assertThat(refused.status()).as(refused.body()).isEqualTo(422);
    assertThat(refused.json().path("type").asText()).endsWith("blueprint-check-failed");
    JsonNode problems = refused.json().path("problems");
    boolean handBack = false;
    boolean need = false;
    for (JsonNode p : problems) {
      if (p.path("code").asText().startsWith("need_") && p.path("field").asText().equals("screens")) {
        need = true;
        assertThat(p.path("node").asText()).isEqualTo("eng");
      }
      if (p.path("code").asText().equals("hand_back_missing") && p.path("field").asText().equals("screens")) {
        handBack = true;
        assertThat(p.path("path").findValuesAsText("")).isNotNull();
        assertThat(p.path("path").toString()).contains("Start").contains("Engineering");
      }
    }
    assertThat(handBack).as("hand-back error names screens: %s", problems).isTrue();
    assertThat(need).as("the Engineering stage's need is named").isTrue();
    // Still a draft; nothing was published.
    assertThat(acme.anita.get("/api/organization/blueprints/" + id).json().path("summary").path("status").asText())
        .isEqualTo("draft");

    // Put the UI stage back and it publishes.
    assertThat(acme.anita.put("/api/organization/blueprints/" + id, draft(BlueprintJson.featureGraph(acme, null, true),
        BlueprintJson.featureStartForm(), BlueprintJson.featureHandBack())).ok()).isTrue();
    assertThat(acme.anita.post("/api/organization/blueprints/" + id + "/publish", Map.of()).ok()).isTrue();
  }

  @Test
  void aPublishedVersionNeverChangesAndTheNextOneIsANewDraft() {
    AcmeApi acme = new AcmeApi(port).build();
    String id = createFeature(acme, null);
    assertThat(acme.anita.post("/api/organization/blueprints/" + id + "/publish", Map.of()).ok()).isTrue();
    // A new draft is version 2 and the published one stays as it is.
    var saved = acme.anita.put("/api/organization/blueprints/" + id, Map.of("description", "v2 wording"));
    assertThat(saved.ok()).as(saved.body()).isTrue();
    assertThat(saved.json().path("draft").path("version").asInt()).isEqualTo(2);
    JsonNode detail = acme.anita.get("/api/organization/blueprints/" + id).json();
    assertThat(detail.path("summary").path("currentVersion").asInt()).isEqualTo(1);
    assertThat(detail.path("summary").path("hasDraft").asBoolean()).isTrue();
    assertThat(detail.path("published").path("version").asInt()).isEqualTo(1);
    // A security-review stage after Engineering: Feature idea v5 in the spec; here the second version.
    var second = acme.anita.post("/api/organization/blueprints/" + id + "/publish", Map.of());
    assertThat(second.ok()).as(second.body()).isTrue();
    assertThat(second.json().path("summary").path("currentVersion").asInt()).isEqualTo(2);
    var versions = acme.anita.get("/api/organization/blueprints/" + id + "/versions").json();
    assertThat(versions).hasSize(2);
    assertThat(versions.get(0).path("version").asInt()).isEqualTo(2);
    assertThat(versions.get(1).path("version").asInt()).isEqualTo(1);
    // The database refuses to change or remove a published version.
    UUID blueprint = UUID.fromString(id);
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
        "update org_blueprint_version set graph = '{}'::jsonb where blueprint_id = ? and version = 1", blueprint))
        .hasMessageContaining("never changed or removed");
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
        "delete from org_blueprint_version where blueprint_id = ? and version = 1", blueprint))
        .hasMessageContaining("never changed or removed");
    // Discarding a draft that is not there is a conflict, not an error.
    assertThat(acme.anita.delete("/api/organization/blueprints/" + id + "/draft").status()).isEqualTo(409);
    assertThat(acme.anita.put("/api/organization/blueprints/" + id, Map.of("description", "v3 idea")).ok()).isTrue();
    assertThat(acme.anita.delete("/api/organization/blueprints/" + id + "/draft").ok()).isTrue();
    assertThat(acme.anita.get("/api/organization/blueprints/" + id).json().path("summary").path("hasDraft").asBoolean()).isFalse();
  }

  @Test
  void whatEachPersonMaySeeAndChange() {
    AcmeApi acme = new AcmeApi(port).build();
    ApiClient vikram = acme.join("Vikram Shah", "USER", "Engineering/Engineering Head");
    ApiClient rahul = acme.join("Rahul Singh", "USER", "Frontend squad/Software Engineer");
    ApiClient karan = acme.join("Karan Mehta", "USER", "Product management/Product Manager");
    ApiClient nikhil = acme.join("Nikhil Verma", "ADMIN", null);
    String delivery = createDelivery(acme, vikram);
    assertThat(acme.anita.post("/api/organization/blueprints/" + delivery + "/publish", Map.of()).ok()).isTrue();
    String feature = createFeature(acme, delivery);

    // The Owner sees both; Vikram sees his team blueprint and the company drafts only if he may start them.
    // Every organization also has the built-in Ad-hoc blueprint, which anyone who may post jobs can start.
    assertThat(acme.anita.get("/api/organization/blueprints").json()).hasSize(3);
    // Karan, a user with unit-scope blueprint_view in Product management, sees neither: not his unit, not startable.
    assertThat(karan.get("/api/organization/blueprints").json().findValuesAsText("kind")).containsExactly("adhoc");
    assertThat(karan.get("/api/organization/blueprints/" + delivery).status()).isEqualTo(404);
    assertThat(karan.get("/api/organization/blueprints/" + feature).status()).isEqualTo(404);
    assertThat(rahul.get("/api/organization/blueprints/" + delivery).status()).isEqualTo(404);
    assertThat(rahul.put("/api/organization/blueprints/" + delivery, Map.of("name", "Mine")).status()).isEqualTo(404);
    assertThat(rahul.post("/api/organization/blueprints/" + delivery + "/publish", Map.of()).status()).isEqualTo(404);
    // An Admin with no seat designs company blueprints (the structure power) and sees none of the team ones.
    assertThat(nikhil.get("/api/organization/blueprints/" + feature).ok()).isTrue();
    assertThat(nikhil.get("/api/organization/blueprints/" + feature).json().path("summary").path("canEdit").asBoolean()).isTrue();
    assertThat(nikhil.get("/api/organization/blueprints/" + delivery).status()).isEqualTo(404);
    var company = nikhil.post("/api/organization/blueprints", Map.of("name", "Expenses", "kind", "company"));
    assertThat(company.status()).as(company.body()).isEqualTo(201);
    assertThat(company.json().path("summary").path("ownerUnitName").asText()).isEqualTo("Acme Soft");
    // A person cannot draw a team blueprint outside their scope, nor a company one without the power.
    assertThat(karan.post("/api/organization/blueprints", Map.of("name", "Sneaky", "kind", "team",
        "ownerUnitId", acme.units.get("Engineering"))).status()).isEqualTo(403);
    assertThat(vikram.post("/api/organization/blueprints", Map.of("name", "Sneaky", "kind", "company")).status()).isEqualTo(403);
    assertThat(vikram.post("/api/organization/blueprints", Map.of("name", "Backend only", "kind", "team",
        "ownerUnitId", acme.units.get("Backend squad"))).status()).as("a head draws for the units below").isEqualTo(201);
  }

  @Test
  void aUnitSeatOrPositionThatAPublishedBlueprintUsesCannotBeArchivedAndBadInputIsRefused() {
    AcmeApi acme = new AcmeApi(port).build();
    ApiClient a = acme.anita;
    // A spare unit with a seat, used by a published blueprint as a target and by its start rule.
    String spare = a.post("/api/organization/units", Map.of("parentId", acme.units.get("Acme Soft"), "kind", "TEAM",
        "name", "Spare")).json().path("id").asText();
    String level = acme.levels.get("5");
    String spareRole = a.post("/api/organization/positions", Map.of("name", "Spare role", "levelId", level)).json().path("id").asText();
    String spareSeat = a.post("/api/organization/seats", Map.of("unitId", spare, "positionId", spareRole, "title", "Spare seat"))
        .json().path("id").asText();
    var bp = a.post("/api/organization/blueprints", Map.of("name", "Spare work", "kind", "company",
        "startRule", Map.of("positions", List.of(spareRole))));
    assertThat(bp.status()).as(bp.body()).isEqualTo(201);
    String id = bp.json().path("summary").path("id").asText();
    Map<String, Object> seatTarget = Map.of("kind", "seat", "seatId", spareSeat);
    var graph = BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"),
        BlueprintJson.stage("work", "Work", seatTarget, "seat_holder", List.of(), List.of(), BlueprintJson.field("answer", "text", true)),
        BlueprintJson.node("tell", "notify", "Tell", Map.of("to", List.of(BlueprintJson.unit(spare)))),
        BlueprintJson.simple("done", "hand_back", "Hand back")), BlueprintJson.chain("start", "work", "tell", "done"));
    assertThat(a.put("/api/organization/blueprints/" + id, draft(graph, List.of(), List.of(BlueprintJson.field("answer", "text", true)))).ok())
        .isTrue();
    var published = a.post("/api/organization/blueprints/" + id + "/publish", Map.of());
    assertThat(published.ok()).as(published.body()).isTrue();

    assertThat(a.delete("/api/organization/positions/" + spareRole).status()).isEqualTo(409);
    var seatRefused = a.post("/api/organization/seats/" + spareSeat + "/archive", Map.of());
    assertThat(seatRefused.status()).isEqualTo(409);
    assertThat(seatRefused.body()).contains("Spare work");
    // The unit: first its seat blocks it, then the blueprint does.
    assertThat(a.post("/api/organization/units/" + spare + "/archive", Map.of()).status()).isEqualTo(409);
    // Archiving the blueprint frees all three.
    assertThat(a.post("/api/organization/blueprints/" + id + "/archive", Map.of()).ok()).isTrue();
    assertThat(a.post("/api/organization/seats/" + spareSeat + "/archive", Map.of()).ok()).isTrue();
    assertThat(a.delete("/api/organization/positions/" + spareRole).ok()).isTrue();
    assertThat(a.post("/api/organization/units/" + spare + "/archive", Map.of()).ok()).isTrue();

    // Bad input is a 4xx and never a 5xx.
    String other = a.post("/api/organization/blueprints", Map.of("name", "Another", "kind", "company")).json()
        .path("summary").path("id").asText();
    assertThat(a.post("/api/organization/blueprints", Map.of("name", "Another", "kind", "company")).status()).isEqualTo(409);
    assertThat(a.post("/api/organization/blueprints", Map.of("name", "X", "kind", "galaxy")).status()).isEqualTo(400);
    assertThat(a.post("/api/organization/blueprints", Map.of("name", " ", "kind", "company")).status()).isEqualTo(400);
    assertThat(a.post("/api/organization/blueprints", Map.of("name", "P", "kind", "company", "numberPrefix", "bad prefix"))
        .status()).isEqualTo(400);
    assertThat(a.post("/api/organization/blueprints", Map.of("name", "T", "kind", "team")).status()).isEqualTo(400);
    assertThat(a.post("/api/organization/blueprints", Map.of("name", "S", "kind", "company", "startRule",
        Map.of("positions", List.of(UUID.randomUUID().toString())))).status()).isEqualTo(400);
    assertThat(a.put("/api/organization/blueprints/" + other, Map.of("graph", "not a graph")).status()).isEqualTo(400);
    assertThat(a.put("/api/organization/blueprints/" + other, Map.of("graph", Map.of("nodes", "x"))).status()).isEqualTo(400);
    assertThat(a.put("/api/organization/blueprints/" + other, Map.of("startForm", Map.of("a", 1))).status()).isEqualTo(400);
    assertThat(a.get("/api/organization/blueprints/" + UUID.randomUUID()).status()).isEqualTo(404);
    assertThat(a.post("/api/organization/blueprints/" + UUID.randomUUID() + "/publish", Map.of()).status()).isEqualTo(404);
    assertThat(a.post("/api/organization/blueprints/" + other + "/publish", Map.of()).status())
        .as("the empty Start to Hand back route publishes").isEqualTo(200);
    var emptyGraph = a.put("/api/organization/blueprints/" + other, draft(Map.of("nodes", List.of(), "edges", List.of()), List.of(), List.of()));
    assertThat(emptyGraph.ok()).isTrue();
    assertThat(a.post("/api/organization/blueprints/" + other + "/publish", Map.of()).status()).isEqualTo(422);
  }
}
