package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * Organization Blueprints, Phase 3 part 1: team blueprints as child jobs. Fixture A with ENG-2207 opened
 * by the Engineering stage, Fixture B as the child of JOB-1042, the Fixture D column for the child,
 * cancelling in both directions, and Fixture F items 4 and 5 (versions, and the contract across
 * blueprints with its exact refusal).
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class OrgChildJobsE2eTest extends OrgJobsSupport {

  private static final String FEATURE = "Feature idea";

  private String deliveryId;
  private String featureId;

  @BeforeAll
  void setUp() {
    acme = new AcmeApi(port).build().staff();
    deliveryId = publish(who("Vikram Shah"), Map.of("name", "Engineering delivery", "kind", "team", "ownerUnitId", acme.units.get("Engineering"),
        "numberPrefix", "ENG", "startRule", Map.of("positions", List.of(acme.positions.get("Engineering Head")))),
        BlueprintJson.deliveryGraph(acme), BlueprintJson.deliveryStartForm(), BlueprintJson.deliveryHandBack());
    featureId = publish(acme.anita, Map.of("name", FEATURE, "kind", "company", "numberPrefix", "JOB",
        "startRule", Map.of("positions", List.of(acme.positions.get("CEO"), acme.positions.get("Delivery Manager"),
            acme.positions.get("PM Head"), acme.positions.get("Engineering Head")))),
        BlueprintJson.featureGraph(acme, deliveryId, true), BlueprintJson.featureStartForm(), BlueprintJson.featureHandBack());
  }

  private String level(ApiClient c, String job) {
    var r = c.get("/api/organization/jobs/" + job);
    return r.status() == 404 ? "none" : r.json().path("level").asText();
  }

  /** Posts a Feature idea and brings it to the Engineering stage, which opens the child job. */
  private String toEngineering(String title) {
    String id = post(who("Sanjay Iyer"), featureId, title, idea(title), Map.of()).path("id").asText();
    claim(who("Priya Nair"), "Product management", id, "pm");
    handBack(who("Priya Nair"), id, "pm", Map.of("priority", "P1", "target_release", "2026.12"));
    handBackAsHolder(id, "ui", Map.of("screens", 4));
    handBackAsHolder(id, "ba", Map.of("user_stories", 6));
    return id;
  }

  private String childOf(String parent) {
    JsonNode children = job(acme.anita, parent).path("children");
    assertThat(children).as("the child job of %s", parent).isNotEmpty();
    return children.get(children.size() - 1).path("id").asText();
  }

  private List<String> myWorkJobs(String person) {
    List<String> ids = new ArrayList<>();
    for (JsonNode g : acme.individual(person).get("/api/me/org-work").json().path("groups")) {
      for (JsonNode i : g.path("assigned")) ids.add(i.path("jobId").asText());
    }
    return ids;
  }

  @Test
  @Order(1)
  void theEngineeringStageOpensItsOwnChildJobAndTheChildsHandBackFinishesIt() {
    ApiClient sanjay = who("Sanjay Iyer");
    String parent = toEngineering("UPI autopay in checkout");
    JsonNode view = job(acme.anita, parent);
    JsonNode eng = stage(view, "eng");
    assertThat(eng.path("assigneeName").asText()).isEqualTo("Vikram Shah");
    assertThat(stages(view, "eng")).hasSize(1);
    assertThat(eng.path("actions")).as("nobody acts on a stage that waits for its child").isEmpty();
    String child = childOf(parent);
    JsonNode c = job(who("Vikram Shah"), child);
    assertThat(c.path("number").asText()).startsWith("ENG-");
    assertThat(eng.path("child").path("number").asText()).isEqualTo(c.path("number").asText());
    assertThat(c.path("blueprint").path("name").asText()).isEqualTo("Engineering delivery");
    assertThat(c.path("poster").path("name").asText()).as("posted from the stage's seat").isEqualTo("Vikram Shah");
    assertThat(c.path("startValues").path("user_stories").asInt()).isEqualTo(6);
    assertThat(c.path("startValues").path("screens").asInt()).isEqualTo(4);
    assertThat(c.path("startValues").path("priority").asText()).isEqualTo("P1");
    assertThat(c.path("parent").path("id").asText()).isEqualTo(parent);
    // Vikram holds the child's Head triage and no card for the parent stage.
    assertThat(myWorkJobs("Vikram Shah")).contains(child).doesNotContain(parent);
    // A hand-back of the parent stage by hand is refused while the child runs.
    var early = who("Vikram Shah").post("/api/organization/jobs/" + parent + "/stages/" + eng.path("id").asText() + "/hand-back",
        Map.of("returns", Map.of("build_link", "https://x.example", "release_version", "1", "effort_days", 1)));
    assertThat(early.status()).as(early.body()).isEqualTo(409);

    // Head triage; Backend and Frontend side by side.
    handBack(who("Vikram Shah"), child, "triage", Map.of("needs_backend", "yes", "needs_frontend", "yes"));
    claim(who("Meera Joshi"), "Backend squad", child, "backend");
    assertThat(assignee(job(acme.anita, child), "frontend")).isEqualTo("Neha Gupta");

    // Fixture D, the ENG-2207 column and the parent's Brief cells.
    Map<String, String[]> table = new java.util.LinkedHashMap<>();
    table.put("Sanjay Iyer", new String[] {"full", "progress"});
    table.put("Priya Nair", new String[] {"full", "progress"});
    table.put("Vikram Shah", new String[] {"full", "full"});
    table.put("Ravi Kumar", new String[] {"brief", "full"});
    table.put("Meera Joshi", new String[] {"brief", "full"});
    table.put("Neha Gupta", new String[] {"brief", "full"});
    table.put("Rahul Singh", new String[] {"none", "none"});
    table.put("Divya Menon", new String[] {"none", "none"});
    table.put("Nikhil Verma", new String[] {"none", "none"});
    List<String> wrong = new ArrayList<>();
    table.forEach((person, cells) -> {
      String onParent = level(who(person), parent);
      String onChild = level(who(person), child);
      if (!onParent.equals(cells[0])) wrong.add(person + " on the parent: expected " + cells[0] + " but was " + onParent);
      if (!onChild.equals(cells[1])) wrong.add(person + " on the child: expected " + cells[1] + " but was " + onChild);
    });
    assertThat(level(acme.anita, parent)).isEqualTo("full");
    assertThat(level(acme.anita, child)).isEqualTo("full");
    assertThat(wrong).as("Fixture D cells that differ").isEmpty();
    // Progress on the child shows the stages and what comes back, and no comments or events.
    JsonNode progress = job(sanjay, child);
    assertThat(progress.path("stages")).isNotEmpty();
    assertThat(progress.path("events")).isEmpty();
    assertThat(progress.path("comments")).isEmpty();
    // A brief of the parent still names its title and nothing of the route's returns.
    JsonNode brief = job(who("Ravi Kumar"), parent);
    assertThat(brief.path("title").asText()).isEqualTo("UPI autopay in checkout");
    assertThat(brief.path("record").size()).isZero();
    // The child's own panel: a job listed for Progress and Full only; Brief-only parents are not listed.
    assertThat(who("Ravi Kumar").get("/api/organization/jobs?status=all").json().path("items").findValuesAsText("id"))
        .contains(child).doesNotContain(parent);

    // Fixture B, as the child of the job: QA sends back to Backend twice.
    handBackAsHolder(child, "frontend", Map.of());
    handBackAsHolder(child, "backend", Map.of());
    claimFromJob(who("Ravi Kumar"), child, "review");
    handBack(who("Ravi Kumar"), child, "review", Map.of("review_summary", "ok"));
    ApiClient divya = who("Divya Menon");
    for (String why : List.of("Mandate retry missing", "Timeout not handled")) {
      act(divya, child, stage(job(divya, child), "qa"), "decide", Map.of("decision", "declined", "comment", why, "sendBackTo", "backend"));
      assertThat(assignee(job(acme.anita, child), "backend")).isEqualTo("Meera Joshi");
      handBack(who("Meera Joshi"), child, "backend", Map.of());
      handBack(who("Ravi Kumar"), child, "review", Map.of("review_summary", "ok again"));
    }
    JsonNode parentMid = job(acme.anita, parent);
    assertThat(stage(parentMid, "eng").path("childRework").asInt()).as("Engineering: sent back 2 times").isEqualTo(2);
    assertThat(parentMid.path("reworkCount").asInt()).isZero();
    act(divya, child, stage(job(divya, child), "qa"), "decide", Map.of("decision", "approved", "comment", "Good"));
    handBack(who("Vikram Shah"), child, "signoff", Map.of("build_link", "https://build.example/2207", "release_version", "2026.12.1", "effort_days", 9));

    JsonNode done = job(sanjay, parent);
    assertThat(done.path("status").asText()).isEqualTo("done");
    assertThat(job(acme.anita, child).path("status").asText()).isEqualTo("done");
    JsonNode record = done.path("record");
    assertThat(record.path("priority").asText()).isEqualTo("P1");
    assertThat(record.path("target_release").asText()).isEqualTo("2026.12");
    assertThat(record.path("user_stories").asInt()).isEqualTo(6);
    assertThat(record.path("screens").asInt()).isEqualTo(4);
    assertThat(record.path("build_link").asText()).isEqualTo("https://build.example/2207");
    assertThat(record.path("release_version").asText()).isEqualTo("2026.12.1");
    assertThat(record.path("effort_days").asInt()).isEqualTo(9);
    JsonNode engDone = stage(done, "eng");
    assertThat(engDone.path("status").asText()).isEqualTo("done");
    assertThat(engDone.path("returns").path("release_version").asText()).as("the parent stage's returns are the child's hand-back").isEqualTo("2026.12.1");
    assertThat(engDone.path("childRework").asInt()).isEqualTo(2);
    assertThat(done.path("reworkCount").asInt()).isZero();
    for (JsonNode s : done.path("stages")) assertThat(s.path("attempt").asInt()).as(s.path("label").asText()).isEqualTo(1);
    String inbox = sanjay.get("/api/notifications").body();
    assertThat(inbox.split("Handed back to you: " + done.path("number").asText(), -1).length - 1).as("one handed-back notice").isEqualTo(1);
    assertThat(inbox).doesNotContain("Handed back to you: ENG-");
    assertThat(myWorkJobs("Vikram Shah")).doesNotContain(child, parent);
  }

  @Test
  @Order(2)
  void cancellingAParentCancelsItsChildAndCancellingAChildReturnsTheStageToItsHolder() {
    ApiClient vikram = who("Vikram Shah");
    ApiClient sanjay = who("Sanjay Iyer");
    String parent = toEngineering("Cancels both ways");
    String first = childOf(parent);
    // Cancelling the child leaves the parent stage with Vikram, who may open a new child.
    var cancelled = acme.anita.put("/api/organization/jobs/" + first, Map.of("cancel", Map.of("reason", "other", "note", "wrong squad")));
    assertThat(cancelled.status()).as(cancelled.body()).isEqualTo(200);
    JsonNode afterChild = job(vikram, parent);
    JsonNode eng = stage(afterChild, "eng");
    assertThat(afterChild.path("status").asText()).isEqualTo("open");
    assertThat(eng.path("status").asText()).isIn("waiting", "active");
    List<String> actions = new ArrayList<>();
    eng.path("actions").forEach(a -> actions.add(a.asText()));
    assertThat(actions).contains("hand_back", "open_child");
    assertThat(vikram.get("/api/notifications").body()).contains("was cancelled; Engineering is with you again");
    assertThat(myWorkJobs("Vikram Shah")).as("the stage is a card again").contains(parent);
    // Opening a new child puts the stage to wait again.
    var reopened = vikram.post("/api/organization/jobs/" + parent + "/stages/" + eng.path("id").asText() + "/open-child", Map.of());
    assertThat(reopened.status()).as(reopened.body()).isEqualTo(200);
    String second = childOf(parent);
    assertThat(second).isNotEqualTo(first);
    assertThat(vikram.post("/api/organization/jobs/" + parent + "/stages/" + eng.path("id").asText() + "/open-child", Map.of()).status())
        .as("one open child at a time").isEqualTo(409);
    // Cancelling the parent cancels the open child.
    var gone = sanjay.put("/api/organization/jobs/" + parent, Map.of("cancel", Map.of("reason", "other", "note", "dropped")));
    assertThat(gone.status()).as(gone.body()).isEqualTo(200);
    JsonNode child = job(acme.anita, second);
    assertThat(child.path("status").asText()).isEqualTo("cancelled");
    assertThat(child.path("closedReason").asText()).isEqualTo("parent_cancelled");
    assertThat(myWorkJobs("Vikram Shah")).doesNotContain(parent, second);
  }

  @Test
  @Order(25)
  void sendingBackFromAStageWithAChildCancelsTheChildAndTheNextAttemptOpensANewOne() {
    String parent = toEngineering("Sent back from engineering");
    String first = childOf(parent);
    ApiClient vikram = who("Vikram Shah");
    JsonNode eng = stage(job(vikram, parent), "eng");
    act(vikram, parent, eng, "send-back", Map.of("target", "ba", "reason", "Stories are too thin"));
    JsonNode afterBack = job(acme.anita, parent);
    JsonNode oldChild = job(acme.anita, first);
    assertThat(oldChild.path("status").asText()).isEqualTo("cancelled");
    assertThat(oldChild.path("closedReason").asText()).isEqualTo("parent_cancelled");
    assertThat(afterBack.path("reworkCount").asInt()).isEqualTo(1);
    assertThat(stage(afterBack, "ba").path("attempt").asInt()).isEqualTo(2);
    handBackAsHolder(parent, "ba", Map.of("user_stories", 8));
    JsonNode next = job(acme.anita, parent);
    assertThat(stage(next, "eng").path("attempt").asInt()).isEqualTo(2);
    String second = childOf(parent);
    assertThat(second).isNotEqualTo(first);
    assertThat(job(acme.anita, second).path("status").asText()).isEqualTo("open");
    assertThat(job(acme.anita, second).path("startValues").path("user_stories").asInt()).as("the new child starts from the new answer").isEqualTo(8);
  }

  @Test
  @Order(3)
  void aTeamBlueprintThatStopsReturningAPromisedFieldIsRefusedNamingEveryParentVersionThatStillNeedsIt() {
    // JOB X has reached Engineering on Feature idea v1; JOB Y is still at PM on v1.
    String x = toEngineering("Reached engineering");
    String y = post(who("Sanjay Iyer"), featureId, "Still at PM", idea("y"), Map.of()).path("id").asText();
    assertThat(job(acme.anita, y).path("blueprint").path("version").asInt()).isEqualTo(1);
    // Publishing v2 of Feature idea leaves both on v1; a job posted afterwards runs on v2.
    assertThat(acme.anita.put("/api/organization/blueprints/" + featureId, Map.of("description", "version two")).ok()).isTrue();
    var v2 = acme.anita.post("/api/organization/blueprints/" + featureId + "/publish", Map.of());
    assertThat(v2.status()).as(v2.body()).isEqualTo(200);
    assertThat(job(acme.anita, x).path("blueprint").path("version").asInt()).isEqualTo(1);
    assertThat(job(acme.anita, y).path("blueprint").path("version").asInt()).isEqualTo(1);
    String z = post(who("Sanjay Iyer"), featureId, "After v2", idea("z"), Map.of()).path("id").asText();
    assertThat(job(acme.anita, z).path("blueprint").path("version").asInt()).isEqualTo(2);

    // Engineering delivery v2 drops release_version from Head sign-off.
    Map<String, Object> broken = BlueprintJson.deliveryGraph(acme);
    for (Object n : (List<?>) broken.get("nodes")) {
      @SuppressWarnings("unchecked") Map<String, Object> node = (Map<String, Object>) n;
      if ("signoff".equals(node.get("id"))) {
        @SuppressWarnings("unchecked") Map<String, Object> config = (Map<String, Object>) node.get("config");
        List<Object> kept = new ArrayList<>();
        for (Object r : (List<?>) config.get("returns")) if (!"release_version".equals(((Map<?, ?>) r).get("key"))) kept.add(r);
        config.put("returns", kept);
      }
    }
    var saved = who("Vikram Shah").put("/api/organization/blueprints/" + deliveryId, Map.of("graph", broken,
        "startForm", BlueprintJson.deliveryStartForm(), "handBack", BlueprintJson.deliveryHandBack()));
    assertThat(saved.ok()).as(saved.body()).isTrue();
    assertThat(saved.body()).as("the live check shows it already").contains("is promised to " + FEATURE + " (stage Engineering)");
    var refused = who("Vikram Shah").post("/api/organization/blueprints/" + deliveryId + "/publish", Map.of());
    assertThat(refused.status()).as(refused.body()).isIn(409, 422);
    String body = refused.body();
    assertThat(body).contains("release_version is promised to " + FEATURE + " (stage Engineering) but no path in this draft returns it.");
    assertThat(body).as("names the current version and the older one that has not reached the stage").contains(FEATURE + " v2").contains(FEATURE + " v1");
    // Once Y has reached Engineering too, v1 no longer counts: nothing on v1 can still be surprised.
    claim(who("Priya Nair"), "Product management", y, "pm");
    handBack(who("Priya Nair"), y, "pm", Map.of("priority", "P2", "target_release", "2027.01"));
    handBackAsHolder(y, "ui", Map.of("screens", 2));
    handBackAsHolder(y, "ba", Map.of("user_stories", 3));
    var again = who("Vikram Shah").post("/api/organization/blueprints/" + deliveryId + "/publish", Map.of());
    assertThat(again.status()).isIn(409, 422);
    assertThat(again.body()).contains(FEATURE + " v2").doesNotContain(FEATURE + " v1");
    // The unchanged contract publishes: the version stays one and the running jobs keep the child they have.
    assertThat(who("Vikram Shah").put("/api/organization/blueprints/" + deliveryId, Map.of("graph", BlueprintJson.deliveryGraph(acme),
        "startForm", BlueprintJson.deliveryStartForm(), "handBack", BlueprintJson.deliveryHandBack())).ok()).isTrue();
    var fine = who("Vikram Shah").post("/api/organization/blueprints/" + deliveryId + "/publish", Map.of());
    assertThat(fine.status()).as(fine.body()).isEqualTo(200);
    assertThat(fine.json().path("summary").path("currentVersion").asInt()).isEqualTo(2);
    assertThat(job(acme.anita, childOf(x)).path("blueprint").path("version").asInt()).as("the child keeps version 1").isEqualTo(1);
    // A team blueprint a published blueprint still uses cannot be archived.
    var archive = who("Vikram Shah").post("/api/organization/blueprints/" + deliveryId + "/archive", Map.of());
    assertThat(archive.status()).isEqualTo(409);
    assertThat(archive.body()).contains(FEATURE);
  }
}
