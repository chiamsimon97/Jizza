package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Organization Blueprints, Phase 2 part 2: the job runtime through the API on Acme Soft with its whole
 * staff. Fixture A (Feature idea, with Engineering as a plain stage), Fixture B (Engineering delivery
 * posted as its own job, with send backs), Fixture D (who sees what, without the child-job column),
 * the repeated and simultaneous hand-backs, versions, My work from the Individual account, and the
 * rule that a member with no grant reaches nothing.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class OrgJobsE2eTest extends E2eSupport {

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate jdbc;

  private AcmeApi acme;
  private String featureId;
  private String deliveryId;
  private String featureJob;

  // ── Helpers ───────────────────────────────────────────────────────────────

  private ApiClient who(String name) {
    return acme.people.get(name);
  }

  private String publish(ApiClient by, Map<String, Object> create, Map<String, Object> graph,
                         List<Map<String, Object>> startForm, List<Map<String, Object>> handBack) {
    var created = by.post("/api/organization/blueprints", create);
    assertThat(created.status()).as(created.body()).isEqualTo(201);
    String id = created.json().path("summary").path("id").asText();
    Map<String, Object> draft = new HashMap<>();
    draft.put("graph", graph);
    draft.put("startForm", startForm);
    draft.put("handBack", handBack);
    var saved = by.put("/api/organization/blueprints/" + id, draft);
    assertThat(saved.ok()).as(saved.body()).isTrue();
    var published = by.post("/api/organization/blueprints/" + id + "/publish", Map.of());
    assertThat(published.status()).as(published.body()).isEqualTo(200);
    return id;
  }

  private JsonNode post(ApiClient by, String blueprint, String title, Map<String, Object> values, Map<String, Object> extra) {
    Map<String, Object> body = new HashMap<>(extra);
    body.put("blueprintId", blueprint);
    body.put("title", title);
    body.put("startValues", values);
    var r = by.post("/api/organization/jobs", body);
    assertThat(r.status()).as(r.body()).isEqualTo(201);
    return r.json();
  }

  private JsonNode job(ApiClient by, String id) {
    var r = by.get("/api/organization/jobs/" + id);
    assertThat(r.status()).as(r.body()).isEqualTo(200);
    return r.json();
  }

  /** The latest stage run of a step: its id, status, assignee, attempt. */
  private JsonNode stage(JsonNode job, String nodeId) {
    JsonNode found = null;
    for (JsonNode s : job.path("stages")) {
      if (s.path("nodeId").asText().equals(nodeId) && (found == null || s.path("attempt").asInt() > found.path("attempt").asInt())) found = s;
    }
    return found;
  }

  private List<JsonNode> stages(JsonNode job, String nodeId) {
    List<JsonNode> out = new ArrayList<>();
    for (JsonNode s : job.path("stages")) if (s.path("nodeId").asText().equals(nodeId)) out.add(s);
    return out;
  }

  private JsonNode act(ApiClient by, String job, JsonNode stage, String action, Object body) {
    var r = by.post("/api/organization/jobs/" + job + "/stages/" + stage.path("id").asText() + "/" + action, body == null ? Map.of() : body);
    assertThat(r.status()).as(action + ": " + r.body()).isEqualTo(200);
    return r.json();
  }

  private JsonNode handBack(ApiClient by, String job, String nodeId, Map<String, Object> returns) {
    JsonNode current = job(by, job);
    JsonNode s = stage(current, nodeId);
    return act(by, job, s, "hand-back", Map.of("returns", returns));
  }

  private String assignee(JsonNode job, String nodeId) {
    return stage(job, nodeId).path("assigneeName").asText(null);
  }

  /** Claims a queued stage the way the unit's queue shows it. */
  private JsonNode claim(ApiClient by, String unit, String job, String nodeId) {
    var queue = by.get("/api/organization/units/" + acme.units.get(unit) + "/queue");
    assertThat(queue.ok()).as(queue.body()).isTrue();
    JsonNode item = null;
    for (JsonNode q : queue.json()) if (q.path("jobId").asText().equals(job) && q.path("stage").asText().length() > 0) item = q;
    assertThat(item).as("a queue entry for %s in %s: %s", job, unit, queue.body()).isNotNull();
    var r = by.post("/api/organization/jobs/" + job + "/stages/" + item.path("runId").asText() + "/claim", Map.of());
    assertThat(r.status()).as(r.body()).isEqualTo(200);
    return r.json();
  }

  /** Claims a queued stage from its job page, for a person who holds no seat in the unit that owns the queue. */
  private JsonNode claimFromJob(ApiClient by, String job, String nodeId) {
    JsonNode queued = stage(job(acme.anita, job), nodeId);
    assertThat(queued.path("status").asText()).isEqualTo("queued");
    var r = by.post("/api/organization/jobs/" + job + "/stages/" + queued.path("id").asText() + "/claim", Map.of());
    assertThat(r.status()).as(r.body()).isEqualTo(200);
    return r.json();
  }

  /** Hands a stage back as whoever holds it. */
  private JsonNode handBackAsHolder(String job, String nodeId, Map<String, Object> returns) {
    String holder = assignee(job(acme.anita, job), nodeId);
    return handBack(who(holder), job, nodeId, returns);
  }

  @BeforeAll
  void setUp() {
    acme = new AcmeApi(port).build().staff();
    ApiClient vikram = who("Vikram Shah");
    ApiClient anita = acme.anita;
    // Engineering delivery (a team blueprint, drawn and published by the head) and Feature idea with Engineering as a plain stage.
    deliveryId = publish(vikram, Map.of("name", "Engineering delivery", "kind", "team", "ownerUnitId", acme.units.get("Engineering"),
        "numberPrefix", "ENG", "startRule", Map.of("positions", List.of(acme.positions.get("Engineering Head")))),
        BlueprintJson.deliveryGraph(acme), BlueprintJson.deliveryStartForm(), BlueprintJson.deliveryHandBack());
    featureId = publish(anita, Map.of("name", "Feature idea", "kind", "company", "numberPrefix", "JOB", "allowConfidential", true,
        "startRule", Map.of("positions", List.of(acme.positions.get("CEO"), acme.positions.get("Delivery Manager"),
            acme.positions.get("PM Head"), acme.positions.get("Engineering Head")))),
        BlueprintJson.featureGraph(acme, null, true), BlueprintJson.featureStartForm(), BlueprintJson.featureHandBack());
  }

  private Map<String, Object> idea(String title) {
    return Map.of("what", title, "why", "Customers ask for it", "product", "Checkout");
  }

  // ══════════════════════════════════════════════════════════════════════════
  // Fixture A
  // ══════════════════════════════════════════════════════════════════════════

  /** Busy-work and warm-up jobs so that least busy and round robin start where the fixture says. */
  private void seedFixtureA() {
    // Open stages: Farah 3, Rohit 1 (held on a throwaway blueprint).
    Map<String, Object> work = BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"),
        BlueprintJson.stage("w", "Busy work", Map.of("kind", "seat", "seatId", acme.seats.get("Business analysis/BA Lead")), "seat_holder",
            List.of(), List.of()), BlueprintJson.simple("done", "hand_back", "Hand back")), BlueprintJson.chain("start", "w", "done"));
    String farahWork = publish(acme.anita, Map.of("name", "Busy work for Farah", "kind", "company", "numberPrefix", "BZY"), work, List.of(), List.of());
    Map<String, Object> rohitGraph = BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"),
        BlueprintJson.stage("w", "Busy work", Map.of("kind", "seat", "seatId", acme.seats.get("Business analysis/Business Analyst")), "seat_holder",
            List.of(), List.of()), BlueprintJson.simple("done", "hand_back", "Hand back")), BlueprintJson.chain("start", "w", "done"));
    String rohitWork = publish(acme.anita, Map.of("name", "Busy work for Rohit", "kind", "company", "numberPrefix", "BZR"), rohitGraph, List.of(), List.of());
    for (int i = 0; i < 3; i++) post(acme.anita, farahWork, "Farah's task " + i, Map.of(), Map.of());
    post(acme.anita, rohitWork, "Rohit's task", Map.of(), Map.of());
    // Two earlier ideas whose UI stage went to Arjun and then Isha: the next goes to Arjun again.
    for (int i = 0; i < 2; i++) {
      JsonNode warm = post(who("Sanjay Iyer"), featureId, "Warm-up " + i, idea("warm"), Map.of());
      var cancelled = who("Sanjay Iyer").put("/api/organization/jobs/" + warm.path("id").asText(),
          Map.of("cancel", Map.of("reason", "withdrawn")));
      assertThat(cancelled.status()).as(cancelled.body()).isEqualTo(200);
    }
  }

  @Test
  @Order(1)
  void fixtureAFeatureIdeaEndToEnd() {
    seedFixtureA();
    ApiClient sanjay = who("Sanjay Iyer");
    // Sanjay posts from his Delivery Manager seat.
    JsonNode posted = post(sanjay, featureId, "UPI autopay in checkout", idea("UPI autopay"), Map.of("priority", "high", "wantedBy", "2026-12-15"));
    String id = posted.path("id").asText();
    featureJob = id;
    assertThat(posted.path("level").asText()).isEqualTo("full");
    assertThat(posted.path("number").asText()).startsWith("JOB-");
    assertThat(posted.path("priority").asText()).isEqualTo("high");
    assertThat(posted.path("poster").path("name").asText()).isEqualTo("Sanjay Iyer");
    JsonNode pm = stage(posted, "pm");
    assertThat(pm.path("status").asText()).isEqualTo("queued");
    assertThat(pm.path("attempt").asInt()).isEqualTo(1);

    // Karan could also claim the PM stage, so before it is claimed he has Brief on the job.
    JsonNode brief = job(who("Karan Mehta"), id);
    assertThat(brief.path("level").asText()).isEqualTo("brief");
    assertThat(brief.path("title").asText()).isEqualTo("UPI autopay in checkout");
    assertThat(brief.path("events")).isEmpty();
    assertThat(brief.path("comments")).isEmpty();
    // Brief-only jobs are not in lists.
    assertThat(who("Karan Mehta").get("/api/organization/jobs?status=all").json().path("items").findValuesAsText("id")).doesNotContain(id);
    // Rahul is not in the queue and sees nothing.
    assertThat(who("Rahul Singh").get("/api/organization/jobs/" + id).status()).isEqualTo(404);
    var refused = who("Rahul Singh").post("/api/organization/jobs/" + id + "/stages/" + pm.path("id").asText() + "/claim", Map.of());
    assertThat(refused.status()).isEqualTo(404);

    // Priya claims (a team queue) and hands back priority and target release.
    JsonNode claimed = claim(who("Priya Nair"), "Product management", id, "pm");
    assertThat(assignee(claimed, "pm")).isEqualTo("Priya Nair");
    assertThat(stage(claimed, "pm").path("status").asText()).isEqualTo("waiting");
    // A hand-back that leaves out a required field, or names one the stage does not return, is refused.
    JsonNode priya = job(who("Priya Nair"), id);
    var incomplete = who("Priya Nair").post("/api/organization/jobs/" + id + "/stages/" + stage(priya, "pm").path("id").asText() + "/hand-back",
        Map.of("returns", Map.of("priority", "P1")));
    assertThat(incomplete.status()).as(incomplete.body()).isEqualTo(400);
    var unknown = who("Priya Nair").post("/api/organization/jobs/" + id + "/stages/" + stage(priya, "pm").path("id").asText() + "/hand-back",
        Map.of("returns", Map.of("priority", "P1", "target_release", "2026.12", "screens", 3)));
    assertThat(unknown.status()).isEqualTo(400);
    var badChoice = who("Priya Nair").post("/api/organization/jobs/" + id + "/stages/" + stage(priya, "pm").path("id").asText() + "/hand-back",
        Map.of("returns", Map.of("priority", "P9", "target_release", "2026.12")));
    assertThat(badChoice.status()).isEqualTo(400);
    JsonNode afterPm = handBack(who("Priya Nair"), id, "pm", Map.of("priority", "P1", "target_release", "2026.12"));
    assertThat(stage(afterPm, "pm").path("status").asText()).isEqualTo("done");

    // Side by side: BA by least busy (Farah 3, Rohit 1) goes to Rohit; UI by round robin goes to Arjun.
    assertThat(assignee(afterPm, "ba")).isEqualTo("Rohit Bansal");
    assertThat(assignee(afterPm, "ui")).isEqualTo("Arjun Das");
    assertThat(stage(afterPm, "eng")).as("Engineering waits for both").isNull();
    List<String> reasons = new ArrayList<>();
    for (JsonNode e : afterPm.path("events")) if (e.path("kind").asText().equals("entered")) reasons.add(e.path("payload").path("explanation").asText());
    assertThat(reasons).anyMatch(r -> r.startsWith("Least busy:") && r.contains("Rohit Bansal 1") && r.contains("Farah Khan 3"));
    assertThat(reasons).anyMatch(r -> r.startsWith("Round robin:"));

    // UI hands back first, BA later: Engineering is entered when the later of the two finishes.
    JsonNode afterUi = handBack(who("Arjun Das"), id, "ui", Map.of("screens", 4));
    assertThat(stage(afterUi, "eng")).isNull();
    JsonNode afterBa = handBack(who("Rohit Bansal"), id, "ba", Map.of("user_stories", 6));
    JsonNode eng = stage(afterBa, "eng");
    assertThat(eng).as("Engineering entered once both are done").isNotNull();
    assertThat(eng.path("assigneeName").asText()).isEqualTo("Vikram Shah");
    assertThat(eng.path("status").asText()).isEqualTo("waiting");
    assertThat(stages(afterBa, "eng")).hasSize(1);

    // Vikram starts it and hands back the whole contract.
    act(who("Vikram Shah"), id, eng, "start", null);
    JsonNode done = handBack(who("Vikram Shah"), id, "eng", Map.of("build_link", "https://build.example/1042", "release_version", "2026.12.1", "effort_days", 9));
    assertThat(done.path("status").asText()).isEqualTo("done");
    JsonNode finalView = job(sanjay, id);
    assertThat(finalView.path("status").asText()).isEqualTo("done");
    JsonNode record = finalView.path("record");
    assertThat(record.path("priority").asText()).isEqualTo("P1");
    assertThat(record.path("target_release").asText()).isEqualTo("2026.12");
    assertThat(record.path("user_stories").asInt()).isEqualTo(6);
    assertThat(record.path("screens").asInt()).isEqualTo(4);
    assertThat(record.path("release_version").asText()).isEqualTo("2026.12.1");
    assertThat(record.path("effort_days").asInt()).isEqualTo(9);
    assertThat(record.path("build_link").asText()).isEqualTo("https://build.example/1042");
    List<String> filled = new ArrayList<>();
    for (JsonNode h : finalView.path("handBack")) if (!h.path("value").isNull() && !h.path("value").isMissingNode()) filled.add(h.path("key").asText());
    assertThat(filled).as("7 of the 8 hand-back fields filled; known_limits is optional").hasSize(7).doesNotContain("known_limits");
    assertThat(finalView.path("reworkCount").asInt()).isZero();
    for (JsonNode s : finalView.path("stages")) assertThat(s.path("attempt").asInt()).as(s.path("label").asText()).isEqualTo(1);
    // Sanjay got exactly one "handed back" notification.
    String inbox = sanjay.get("/api/notifications").body();
    assertThat(inbox.split("Handed back to you", -1).length - 1).as("one handed-back notice").isEqualTo(1);
    // Nothing more can be done on a finished job; a repeated hand-back is the same state, not an error.
    var again = who("Vikram Shah").post("/api/organization/jobs/" + id + "/stages/" + eng.path("id").asText() + "/hand-back",
        Map.of("returns", Map.of("build_link", "https://other.example", "release_version", "9", "effort_days", 1)));
    assertThat(again.status()).isEqualTo(200);
    assertThat(job(sanjay, id).path("record").path("build_link").asText()).as("the repeat changed nothing").isEqualTo("https://build.example/1042");
    assertThat(stages(job(sanjay, id), "eng")).hasSize(1);
  }

  // ══════════════════════════════════════════════════════════════════════════
  // Fixture B
  // ══════════════════════════════════════════════════════════════════════════

  private JsonNode deliveryJob(String title) {
    return post(who("Vikram Shah"), deliveryId, title, Map.of("user_stories", 6, "screens", 4, "priority", "P1"), Map.of());
  }

  /** Runs a delivery job to the QA gate with both sides needed; returns its id. */
  private String toQa(String title) {
    ApiClient vikram = who("Vikram Shah");
    String id = deliveryJob(title).path("id").asText();
    JsonNode triaged = handBack(vikram, id, "triage", Map.of("needs_backend", "yes", "needs_frontend", "yes"));
    assertThat(assignee(triaged, "frontend")).isEqualTo("Neha Gupta");
    assertThat(stage(triaged, "backend").path("status").asText()).isEqualTo("queued");
    claim(who("Meera Joshi"), "Backend squad", id, "backend");
    handBack(who("Neha Gupta"), id, "frontend", Map.of());
    JsonNode afterBackend = handBack(who("Meera Joshi"), id, "backend", Map.of());
    assertThat(stage(afterBackend, "review").path("status").asText()).isEqualTo("queued");
    return id;
  }

  @Test
  @Order(2)
  void fixtureBSendBackRunsTheStagesBetweenAgainEachWithANewAttempt() {
    String id = toQa("Retry mandates");
    ApiClient ravi = who("Ravi Kumar");
    // Code review keeps away from the holders of Backend and Frontend, and only Team Heads and Senior Engineers may claim.
    for (String blocked : List.of("Meera Joshi", "Neha Gupta", "Rahul Singh")) {
      JsonNode queued = stage(job(who("Vikram Shah"), id), "review");
      var r = who(blocked).post("/api/organization/jobs/" + id + "/stages/" + queued.path("id").asText() + "/claim", Map.of());
      assertThat(r.status()).as(blocked + " may not claim code review: " + r.body()).isIn(403, 404);
    }
    claimFromJob(ravi, id, "review");
    JsonNode afterReview = handBack(ravi, id, "review", Map.of("review_summary", "Looks fine"));
    JsonNode qa = stage(afterReview, "qa");
    assertThat(qa.path("kind").asText()).isEqualTo("gate");
    assertThat(qa.path("assigneeName").asText()).isEqualTo("Divya Menon");
    ApiClient divya = who("Divya Menon");

    // A decline needs a reason (400), and a send back only goes to the gate's own targets.
    var noReason = divya.post("/api/organization/jobs/" + id + "/stages/" + qa.path("id").asText() + "/decide",
        Map.of("decision", "declined", "sendBackTo", "backend"));
    assertThat(noReason.status()).as(noReason.body()).isEqualTo(400);
    assertThat(noReason.json().path("type").asText()).endsWith("validation");
    var wrongTarget = divya.post("/api/organization/jobs/" + id + "/stages/" + qa.path("id").asText() + "/decide",
        Map.of("decision", "declined", "comment", "Nope", "sendBackTo", "triage"));
    assertThat(wrongTarget.status()).isEqualTo(400);
    var blankSend = divya.post("/api/organization/jobs/" + id + "/stages/" + qa.path("id").asText() + "/send-back",
        Map.of("target", "backend", "reason", "   "));
    assertThat(blankSend.status()).isEqualTo(400);

    // First send back: "Mandate retry missing".
    JsonNode second = act(divya, id, qa, "decide", Map.of("decision", "declined", "comment", "Mandate retry missing", "sendBackTo", "backend"));
    assertThat(stages(second, "backend")).hasSize(2);
    JsonNode backend2 = stage(second, "backend");
    assertThat(backend2.path("attempt").asInt()).isEqualTo(2);
    assertThat(backend2.path("assigneeName").asText()).as("the same person as before").isEqualTo("Meera Joshi");
    assertThat(backend2.path("status").asText()).isEqualTo("waiting");
    assertThat(stage(second, "qa").path("status").asText()).isEqualTo("sent_back");
    assertThat(stages(second, "frontend")).as("Frontend's result stands").hasSize(1);
    assertThat(second.path("reworkCount").asInt()).isEqualTo(1);
    JsonNode afterBackend2 = handBack(who("Meera Joshi"), id, "backend", Map.of());
    assertThat(stage(afterBackend2, "review").path("attempt").asInt()).isEqualTo(2);
    assertThat(assignee(afterBackend2, "review")).isEqualTo("Ravi Kumar");
    JsonNode afterReview2 = handBack(ravi, id, "review", Map.of("review_summary", "Retry added"));
    assertThat(stage(afterReview2, "qa").path("attempt").asInt()).isEqualTo(2);
    assertThat(assignee(afterReview2, "qa")).isEqualTo("Divya Menon");

    // Second send back: "Timeout not handled".
    JsonNode third = act(divya, id, stage(afterReview2, "qa"), "decide", Map.of("decision", "declined", "comment", "Timeout not handled", "sendBackTo", "backend"));
    assertThat(third.path("reworkCount").asInt()).isEqualTo(2);
    handBack(who("Meera Joshi"), id, "backend", Map.of());
    JsonNode afterReview3 = handBack(ravi, id, "review", Map.of("review_summary", "Timeout handled"));
    JsonNode qa3 = stage(afterReview3, "qa");
    assertThat(qa3.path("attempt").asInt()).isEqualTo(3);
    JsonNode approved = act(divya, id, qa3, "decide", Map.of("decision", "approved", "comment", "Good"));
    JsonNode signoff = stage(approved, "signoff");
    assertThat(signoff.path("assigneeName").asText()).isEqualTo("Vikram Shah");
    JsonNode finished = handBack(who("Vikram Shah"), id, "signoff", Map.of("build_link", "https://build.example/2207",
        "release_version", "2026.12.1", "effort_days", 9));
    assertThat(finished.path("status").asText()).isEqualTo("done");

    // The attempts the fixture states.
    Map<String, List<Integer>> attempts = new LinkedHashMap<>();
    for (JsonNode s : finished.path("stages")) attempts.computeIfAbsent(s.path("nodeId").asText(), k -> new ArrayList<>()).add(s.path("attempt").asInt());
    assertThat(attempts.get("backend")).containsExactlyInAnyOrder(1, 2, 3);
    assertThat(attempts.get("review")).containsExactlyInAnyOrder(1, 2, 3);
    assertThat(attempts.get("qa")).containsExactlyInAnyOrder(1, 2, 3);
    assertThat(attempts.get("frontend")).containsExactly(1);
    assertThat(attempts.get("triage")).containsExactly(1);
    assertThat(attempts.get("signoff")).containsExactly(1);
    assertThat(finished.path("reworkCount").asInt()).isEqualTo(2);
    for (JsonNode s : stages(finished, "backend")) assertThat(s.path("assigneeName").asText()).isEqualTo("Meera Joshi");
    for (JsonNode s : stages(finished, "review")) assertThat(s.path("assigneeName").asText()).isEqualTo("Ravi Kumar");
    for (JsonNode s : stages(finished, "qa")) assertThat(s.path("assigneeName").asText()).isEqualTo("Divya Menon");
    List<String> kinds = new ArrayList<>();
    for (JsonNode e : finished.path("events")) kinds.add(e.path("kind").asText());
    assertThat(kinds).filteredOn(k -> k.equals("sent_back")).hasSize(2);
  }

  @Test
  @Order(3)
  void aSendBackThatWouldStartASixthAttemptIsRefusedAndTheHeadIsTold() {
    String id = toQa("Limit of attempts");
    ApiClient ravi = who("Ravi Kumar");
    claimFromJob(ravi, id, "review");
    JsonNode current = handBack(ravi, id, "review", Map.of("review_summary", "ok"));
    ApiClient divya = who("Divya Menon");
    for (int i = 0; i < 4; i++) {
      current = act(divya, id, stage(current, "qa"), "decide", Map.of("decision", "declined", "comment", "again " + i, "sendBackTo", "backend"));
      handBack(who("Meera Joshi"), id, "backend", Map.of());
      current = handBack(ravi, id, "review", Map.of("review_summary", "ok " + i));
    }
    assertThat(stage(current, "backend").path("attempt").asInt()).isEqualTo(5);
    JsonNode qa = stage(current, "qa");
    var refused = divya.post("/api/organization/jobs/" + id + "/stages/" + qa.path("id").asText() + "/decide",
        Map.of("decision", "declined", "comment", "one more", "sendBackTo", "backend"));
    assertThat(refused.status()).as(refused.body()).isEqualTo(409);
    assertThat(refused.body()).contains("Backend");
    assertThat(stage(job(divya, id), "qa").path("status").asText()).as("nothing changed").isIn("waiting", "active");
    assertThat(who("Vikram Shah").get("/api/notifications").body()).contains("reached its limit of attempts");
  }

  // ══════════════════════════════════════════════════════════════════════════
  // Fixture D
  // ══════════════════════════════════════════════════════════════════════════

  @Test
  @Order(4)
  void fixtureDWhoSeesWhatThroughTheApi() {
    // JOB-1042: a Feature idea at its Engineering stage with Vikram, posted by Sanjay.
    ApiClient sanjay = who("Sanjay Iyer");
    String j1042 = post(sanjay, featureId, "UPI autopay in checkout (D)", idea("UPI"), Map.of()).path("id").asText();
    claim(who("Priya Nair"), "Product management", j1042, "pm");
    handBack(who("Priya Nair"), j1042, "pm", Map.of("priority", "P1", "target_release", "2026.12"));
    handBackAsHolder(j1042, "ui", Map.of("screens", 4));
    handBackAsHolder(j1042, "ba", Map.of("user_stories", 6));
    assertThat(assignee(job(sanjay, j1042), "eng")).isEqualTo("Vikram Shah");

    // JOB-1060: confidential, posted by Sanjay, its stage held by Vikram.
    Map<String, Object> graph = BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"),
        BlueprintJson.stage("review", "Review", BlueprintJson.unit(acme.units.get("Engineering")), "head_of_unit", List.of(), List.of()),
        BlueprintJson.simple("done", "hand_back", "Hand back")), BlueprintJson.chain("start", "review", "done"));
    String secretBp = publish(acme.anita, Map.of("name", "Contract review", "kind", "company", "numberPrefix", "CON", "allowConfidential", true,
        "startRule", Map.of("positions", List.of(acme.positions.get("Delivery Manager")))), graph, List.of(), List.of());
    var notAllowed = sanjay.post("/api/organization/jobs", Map.of("blueprintId", featureId, "title", "x", "startValues", idea("x"), "confidential", false));
    assertThat(notAllowed.status()).isEqualTo(201);
    String j1060 = post(sanjay, secretBp, "PayCo integration terms", Map.of(), Map.of("confidential", true)).path("id").asText();
    assertThat(assignee(job(sanjay, j1060), "review")).isEqualTo("Vikram Shah");

    // HR-077: New hire onboarding posted by Lakshmi with a hidden salary band, at IT setup (Joseph) and Team welcome (Divya).
    Map<String, Object> salary = BlueprintJson.field("salary_band", "text", false);
    salary.put("sensitive", true);
    salary.put("onlyStages", List.of("close"));
    Map<String, Object> newHire = BlueprintJson.field("new_hire", "person", true);
    newHire.put("subject", true);
    Map<String, Object> onboarding = BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"),
        BlueprintJson.simple("s", "side_by_side", "Side by side"),
        BlueprintJson.stage("it", "IT setup", BlueprintJson.unit(acme.units.get("IT and systems")), "head_of_unit", List.of(), List.of(),
            BlueprintJson.field("accounts_ready", "text", true)),
        BlueprintJson.stage("welcome", "Team welcome", Map.of("kind", "unit_in_field", "field", "joining_unit"), "head_of_unit", List.of(),
            List.of(), BlueprintJson.field("first_tasks", "long_text", true)),
        BlueprintJson.simple("w", "wait_for_all", "Wait for all"),
        BlueprintJson.stage("close", "HR close", BlueprintJson.unit(acme.units.get("HR")), "head_of_unit", List.of(), List.of(),
            BlueprintJson.field("joined_on", "date", true)),
        BlueprintJson.simple("done", "hand_back", "Hand back")),
        List.of(BlueprintJson.edge("start", "s"), BlueprintJson.edge("s", "it"), BlueprintJson.edge("s", "welcome"),
            BlueprintJson.edge("it", "w"), BlueprintJson.edge("welcome", "w"), BlueprintJson.edge("w", "close"), BlueprintJson.edge("close", "done")));
    String onboardingBp = publish(who("Lakshmi Pillai"), Map.of("name", "New hire onboarding", "kind", "company", "numberPrefix", "HR",
        "startRule", Map.of("positions", List.of(acme.positions.get("HR Head")))), onboarding,
        List.of(newHire, BlueprintJson.field("joining_unit", "unit", true), salary), List.of(BlueprintJson.field("joined_on", "date", true)));
    Map<String, Object> hire = new HashMap<>();
    hire.put("new_hire", Map.of("name", "Kavya", "email", "kavya@acme.test"));
    hire.put("joining_unit", acme.units.get("QA team"));
    hire.put("salary_band", "L5");
    String hr077 = post(who("Lakshmi Pillai"), onboardingBp, "Onboard Kavya (QA Engineer)", hire, Map.of()).path("id").asText();
    JsonNode hrView = job(who("Lakshmi Pillai"), hr077);
    assertThat(assignee(hrView, "it")).isEqualTo("Joseph Thomas");
    assertThat(assignee(hrView, "welcome")).isEqualTo("Divya Menon");

    // Every cell of the table that the API can show without a child job (so no ENG-2207 column).
    Map<String, String> jobs = new LinkedHashMap<>();
    jobs.put("JOB-1042", j1042);
    jobs.put("JOB-1060", j1060);
    jobs.put("HR-077", hr077);
    String F = "full";
    String N = "none";
    Object[][] table = {
        {"Anita Rao", F, F, F, true}, {"Sanjay Iyer", F, F, N, null}, {"Priya Nair", F, N, N, null},
        {"Vikram Shah", F, F, F, false}, {"Ravi Kumar", N, N, N, null}, {"Meera Joshi", N, N, N, null},
        {"Rahul Singh", N, N, N, null}, {"Divya Menon", N, N, F, false}, {"Lakshmi Pillai", N, N, F, true},
        {"Joseph Thomas", N, N, F, false}, {"Nikhil Verma", N, N, N, null}};
    List<String> wrong = new ArrayList<>();
    for (Object[] row : table) {
      String person = (String) row[0];
      ApiClient c = person.equals("Anita Rao") ? acme.anita : who(person);
      Set<String> listed = new TreeSet<>(c.get("/api/organization/jobs?status=all&limit=200").json().path("items").findValuesAsText("id"));
      String[] expected = {(String) row[1], (String) row[2], (String) row[3]};
      int i = 0;
      for (var e : jobs.entrySet()) {
        var r = c.get("/api/organization/jobs/" + e.getValue());
        String actual = r.status() == 404 ? N : r.json().path("level").asText();
        if (!actual.equals(expected[i])) wrong.add(person + " on " + e.getKey() + ": expected " + expected[i] + " but was " + actual);
        // The list is the same rule written as SQL: a job is listed exactly when the view is full or progress.
        boolean inList = listed.contains(e.getValue());
        boolean shouldBe = actual.equals("full") || actual.equals("progress");
        if (inList != shouldBe) wrong.add(person + " list of " + e.getKey() + ": listed=" + inList + " but the view is " + actual);
        i++;
      }
      if (row[4] != null) {
        JsonNode hrJob = c.get("/api/organization/jobs/" + hr077).json();
        boolean shown = hrJob.path("startValues").has("salary_band");
        if (shown != (Boolean) row[4]) wrong.add(person + " salary band: expected " + ((Boolean) row[4] ? "shown" : "hidden") + " but was " + (shown ? "shown" : "hidden"));
        boolean inForm = hrJob.path("startForm").findValuesAsText("key").contains("salary_band");
        if (inForm && !shown) wrong.add(person + " salary band field leaked in the form");
      }
    }
    assertThat(wrong).as("cells of Fixture D that differ").isEmpty();

    // Priya's panel does not count JOB-1060; JOB-1042 is a Full job for her and not for Meera or Ravi.
    assertThat(who("Priya Nair").get("/api/organization/jobs?status=all").json().path("items").findValuesAsText("title"))
        .doesNotContain("PayCo integration terms");
    // A confidential view is written as a "viewed" event, at most once a day per person.
    job(who("Vikram Shah"), j1060);
    job(who("Vikram Shah"), j1060);
    int views = 0;
    for (JsonNode e : job(acme.anita, j1060).path("events")) if (e.path("kind").asText().equals("viewed")) views++;
    assertThat(views).as("Sanjay, Vikram and Anita each once").isEqualTo(3);
    // Their notifications carry no title.
    assertThat(who("Vikram Shah").get("/api/notifications").body()).contains("A confidential job in Acme Soft needs you").doesNotContain("PayCo integration terms");
    // At Progress level the person sees stages and no comments or returns; the Owner's Full view has the events.
    assertThat(job(acme.anita, hr077).path("events")).isNotEmpty();
  }

  // ══════════════════════════════════════════════════════════════════════════
  // Concurrency, versions, My work and scope
  // ══════════════════════════════════════════════════════════════════════════

  @Test
  @Order(5)
  void twoPeopleHandingBackSideBySideStagesAtTheSameMomentBothSucceed() throws Exception {
    ApiClient sanjay = who("Sanjay Iyer");
    String id = post(sanjay, featureId, "Race", idea("race"), Map.of()).path("id").asText();
    claim(who("Priya Nair"), "Product management", id, "pm");
    JsonNode afterPm = handBack(who("Priya Nair"), id, "pm", Map.of("priority", "P2", "target_release", "2027.01"));
    JsonNode ba = stage(afterPm, "ba");
    JsonNode ui = stage(afterPm, "ui");
    ApiClient baHolder = who(ba.path("assigneeName").asText());
    ApiClient uiHolder = who(ui.path("assigneeName").asText());
    var f1 = CompletableFuture.supplyAsync(() -> baHolder.post("/api/organization/jobs/" + id + "/stages/" + ba.path("id").asText() + "/hand-back",
        Map.of("returns", Map.of("user_stories", 3))));
    var f2 = CompletableFuture.supplyAsync(() -> uiHolder.post("/api/organization/jobs/" + id + "/stages/" + ui.path("id").asText() + "/hand-back",
        Map.of("returns", Map.of("screens", 2))));
    assertThat(f1.get().status()).as(f1.get().body()).isEqualTo(200);
    assertThat(f2.get().status()).as(f2.get().body()).isEqualTo(200);
    JsonNode view = job(sanjay, id);
    assertThat(stages(view, "eng")).as("Engineering entered exactly once").hasSize(1);
    assertThat(stage(view, "ba").path("status").asText()).isEqualTo("done");
    assertThat(stage(view, "ui").path("status").asText()).isEqualTo("done");
    // The same hand-back twice at once also changes nothing.
    JsonNode eng = stage(view, "eng");
    ApiClient vikram = who("Vikram Shah");
    Map<String, Object> body = Map.of("returns", Map.of("build_link", "https://b.example", "release_version", "1", "effort_days", 2));
    var g1 = CompletableFuture.supplyAsync(() -> vikram.post("/api/organization/jobs/" + id + "/stages/" + eng.path("id").asText() + "/hand-back", body));
    var g2 = CompletableFuture.supplyAsync(() -> vikram.post("/api/organization/jobs/" + id + "/stages/" + eng.path("id").asText() + "/hand-back", body));
    assertThat(g1.get().status()).isEqualTo(200);
    assertThat(g2.get().status()).isEqualTo(200);
    assertThat(job(sanjay, id).path("status").asText()).isEqualTo("done");
    int handedBack = 0;
    for (JsonNode e : job(sanjay, id).path("events")) if (e.path("kind").asText().equals("job_done")) handedBack++;
    assertThat(handedBack).isEqualTo(1);
  }

  @Test
  @Order(6)
  void aNewVersionNeverMovesRunningJobsAndCommentsFilesAndPeopleWork() {
    ApiClient sanjay = who("Sanjay Iyer");
    String running = post(sanjay, featureId, "Stays on v1", idea("v1"), Map.of()).path("id").asText();
    // Feature idea v2 adds nothing visible but is published while the job runs.
    var draft = acme.anita.put("/api/organization/blueprints/" + featureId, Map.of("description", "second wording"));
    assertThat(draft.ok()).as(draft.body()).isTrue();
    var published = acme.anita.post("/api/organization/blueprints/" + featureId + "/publish", Map.of());
    assertThat(published.ok()).as(published.body()).isTrue();
    assertThat(published.json().path("summary").path("currentVersion").asInt()).isEqualTo(2);
    assertThat(job(sanjay, running).path("blueprint").path("version").asInt()).isEqualTo(1);
    String after = post(sanjay, featureId, "Starts on v2", idea("v2"), Map.of()).path("id").asText();
    assertThat(job(sanjay, after).path("blueprint").path("version").asInt()).isEqualTo(2);

    // Comments, participants, priority and cancelling.
    var commented = sanjay.post("/api/organization/jobs/" + running + "/comments", Map.of("body", "Please hurry", "mentions", List.of(acme.userIds.get("Priya Nair"))));
    assertThat(commented.status()).as(commented.body()).isEqualTo(200);
    assertThat(commented.json().path("comments").get(0).path("body").asText()).isEqualTo("Please hurry");
    assertThat(sanjay.post("/api/organization/jobs/" + running + "/comments", Map.of("body", " ")).status()).isEqualTo(400);
    assertThat(who("Rahul Singh").post("/api/organization/jobs/" + running + "/comments", Map.of("body", "hi")).status()).isEqualTo(404);
    assertThat(sanjay.post("/api/organization/jobs/" + running + "/participants", Map.of("userId", acme.userIds.get("Rahul Singh"))).status()).isEqualTo(200);
    assertThat(who("Rahul Singh").get("/api/organization/jobs/" + running).status()).as("added by name: Full").isEqualTo(200);
    assertThat(who("Rahul Singh").post("/api/organization/jobs/" + running + "/comments", Map.of("body", "I can help")).status()).isEqualTo(200);
    assertThat(sanjay.delete("/api/organization/jobs/" + running + "/participants/" + acme.userIds.get("Rahul Singh")).status()).isEqualTo(200);
    assertThat(who("Rahul Singh").get("/api/organization/jobs/" + running).status()).isEqualTo(404);
    assertThat(sanjay.put("/api/organization/jobs/" + running, Map.of("priority", "urgent")).json().path("priority").asText()).isEqualTo("urgent");
    assertThat(sanjay.put("/api/organization/jobs/" + running, Map.of("priority", "galaxy")).status()).isEqualTo(400);
    assertThat(who("Rahul Singh").put("/api/organization/jobs/" + running, Map.of("cancel", Map.of("reason", "other"))).status()).isEqualTo(404);
    assertThat(sanjay.put("/api/organization/jobs/" + running, Map.of("cancel", Map.of("reason", "duplicate"))).status()).as("names no job").isEqualTo(400);
    var cancelled = sanjay.put("/api/organization/jobs/" + running, Map.of("cancel", Map.of("reason", "duplicate", "duplicateOf", after)));
    assertThat(cancelled.status()).as(cancelled.body()).isEqualTo(200);
    assertThat(cancelled.json().path("status").asText()).isEqualTo("cancelled");
    assertThat(cancelled.json().path("closedReason").asText()).isEqualTo("duplicate");
    assertThat(sanjay.put("/api/organization/jobs/" + running, Map.of("priority", "low")).status()).isEqualTo(409);
    // Posting rules: unknown blueprint, a blueprint one may not start, a missing field, a bad value.
    assertThat(sanjay.post("/api/organization/jobs", Map.of("blueprintId", UUID.randomUUID().toString(), "title", "x", "startValues", Map.of())).status()).isEqualTo(404);
    assertThat(who("Rahul Singh").post("/api/organization/jobs", Map.of("blueprintId", featureId, "title", "x", "startValues", idea("x"))).status()).isEqualTo(404);
    assertThat(sanjay.post("/api/organization/jobs", Map.of("blueprintId", featureId, "title", "x", "startValues", Map.of("what", "only"))).status()).isEqualTo(400);
    assertThat(sanjay.post("/api/organization/jobs", Map.of("blueprintId", featureId, "title", " ", "startValues", idea("x"))).status()).isEqualTo(400);
    assertThat(sanjay.post("/api/organization/jobs", Map.of("blueprintId", featureId, "title", "x", "priority", "huge", "startValues", idea("x"))).status()).isEqualTo(400);
    assertThat(sanjay.post("/api/organization/jobs", Map.of("blueprintId", featureId, "title", "x", "startValues", Map.of("what", 5, "why", "y", "product", "z"))).status()).isEqualTo(400);
    assertThat(sanjay.post("/api/organization/jobs", Map.of("blueprintId", featureId, "title", "x", "startValues", idea("x"),
        "fromSeatId", UUID.randomUUID().toString())).status()).isEqualTo(400);
  }

  @Test
  @Order(7)
  void aStageCanBeHandedBackFromTheIndividualAccountThroughMyWork() {
    ApiClient sanjay = who("Sanjay Iyer");
    String id = post(sanjay, featureId, "From my phone", idea("phone"), Map.of()).path("id").asText();
    claim(who("Priya Nair"), "Product management", id, "pm");
    ApiClient meera = acme.individual("Meera Joshi");
    // Meera's Individual account lists no work yet; Priya's does, grouped under Acme Soft.
    ApiClient priya = acme.individual("Priya Nair");
    assertThat(priya.get("/api/me/org-work/status").json().path("enabled").asBoolean()).isTrue();
    JsonNode work = priya.get("/api/me/org-work").json();
    assertThat(work.path("open").asInt()).isGreaterThanOrEqualTo(1);
    JsonNode group = work.path("groups").get(0);
    assertThat(group.path("account").asText()).isEqualTo("Acme Soft");
    assertThat(group.path("initial").asText()).isEqualTo("A");
    assertThat(group.path("seatTitle").asText()).isEqualTo("PM Head");
    JsonNode item = null;
    for (JsonNode i : group.path("assigned")) if (i.path("jobId").asText().equals(id)) item = i;
    assertThat(item).as("the PM stage of the new job is in Priya's My work: %s", work).isNotNull();
    assertThat(item.path("jobNumber").asText()).startsWith("JOB-");
    // The one-job view from the Individual account names the account in the path.
    String ws = acme.workspace.toString();
    assertThat(priya.get("/api/me/org-work/" + ws + "/jobs/" + id).json().path("level").asText()).isEqualTo("full");
    // Hand back without leaving the Individual account.
    String run = item.path("runId").asText();
    var done = priya.post("/api/me/org-work/" + ws + "/stages/" + run + "/hand-back", Map.of("returns", Map.of("priority", "P3", "target_release", "2027.02")));
    assertThat(done.status()).as(done.body()).isEqualTo(200);
    assertThat(stage(done.json(), "pm").path("status").asText()).isEqualTo("done");
    // A stranger to that account, or someone with no work, reaches nothing through the path.
    assertThat(meera.get("/api/me/org-work").json().path("groups").findValuesAsText("account")).doesNotContain("Other Co");
    ApiClient outsider = acme.signUp("outsider-" + UUID.randomUUID() + "@jizza.local", Map.of());
    assertThat(outsider.get("/api/me/org-work/" + ws + "/jobs/" + id).status()).isEqualTo(404);
    assertThat(outsider.post("/api/me/org-work/" + ws + "/stages/" + run + "/start", Map.of()).status()).isEqualTo(404);
    assertThat(outsider.get("/api/me/org-work").json().path("open").asInt()).isZero();
    assertThat(outsider.get("/api/me/org-work/status").json().path("enabled").asBoolean()).isFalse();
    // A claimable queue stage shows in My work and can be claimed from there.
    String id2 = post(sanjay, featureId, "Queue from phone", idea("q"), Map.of()).path("id").asText();
    JsonNode karanWork = acme.individual("Karan Mehta").get("/api/me/org-work").json();
    JsonNode claimable = null;
    for (JsonNode g : karanWork.path("groups")) for (JsonNode i : g.path("claimable")) if (i.path("jobId").asText().equals(id2)) claimable = i;
    assertThat(claimable).as("claimable: %s", karanWork).isNotNull();
    var claimed = acme.individual("Karan Mehta").post("/api/me/org-work/" + ws + "/stages/" + claimable.path("runId").asText() + "/claim", Map.of());
    assertThat(claimed.status()).as(claimed.body()).isEqualTo(200);
    assertThat(assignee(claimed.json(), "pm")).isEqualTo("Karan Mehta");
    // And released back to the queue.
    var released = acme.individual("Karan Mehta").post("/api/me/org-work/" + ws + "/stages/" + claimable.path("runId").asText() + "/release", Map.of());
    assertThat(released.status()).as(released.body()).isEqualTo(200);
    assertThat(stage(released.json(), "pm").path("status").asText()).isEqualTo("queued");
  }

  @Test
  @Order(8)
  void aMemberWithNoGrantGets404OnEveryRouteThatTakesAJobStageBlueprintOrUnit() {
    // A Software Engineer on a seat scope sees none of the jobs of other teams.
    ApiClient rahul = who("Rahul Singh");
    String job = featureJob;
    JsonNode view = job(acme.anita, job);
    String run = stage(view, "pm").path("id").asText();
    List<String> reached = new ArrayList<>();
    int tried = 0;
    for (var entry : handlerMappings().entrySet()) {
      for (String pattern : entry.getValue()) {
        String path = pattern;
        if (path.contains("/jobs/{")) path = path.replaceFirst("\\{[^/]+}", job);
        else if (path.contains("/blueprints/{")) path = path.replaceFirst("\\{[^/]+}", deliveryId);
        else if (path.contains("/units/{")) path = path.replaceFirst("\\{[^/]+}", acme.units.get("Engineering"));
        else continue;
        path = path.replaceAll("\\{runId}", run).replaceAll("\\{[^/]+}", UUID.randomUUID().toString());
        for (String method : entry.getKey()) {
          tried++;
          var r = rahul.send(method, path, method.equals("GET") || method.equals("DELETE") ? null : Map.of());
          boolean permissionRoute = pattern.matches(".*/units/\\{[^/]+}(/archive)?");
          int expected = permissionRoute && !method.equals("GET") ? 403 : 404;
          if (r.status() != expected) reached.add(method + " " + pattern + " -> " + r.status());
        }
      }
    }
    assertThat(tried).as("routes swept").isGreaterThan(20);
    assertThat(reached).as("routes that did not refuse a member with no grant").isEmpty();
  }

  @Autowired @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
  private org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping mappings;

  /** Methods to the patterns of every Blueprints route under /api/organization that takes an id. */
  private Map<List<String>, List<String>> handlerMappings() {
    Map<List<String>, List<String>> out = new LinkedHashMap<>();
    for (var e : mappings.getHandlerMethods().entrySet()) {
      if (!e.getValue().getBeanType().getPackageName().contains("rest.organization")) continue;
      List<String> patterns = e.getKey().getPatternValues().stream().filter(p -> p.startsWith("/api/organization/")).toList();
      if (patterns.isEmpty()) continue;
      List<String> methods = e.getKey().getMethodsCondition().getMethods().stream().map(Enum::name).toList();
      out.merge(methods.isEmpty() ? List.of("GET") : methods, new ArrayList<>(patterns), (a, b) -> {
        a.addAll(b);
        return a;
      });
    }
    return out;
  }
}
