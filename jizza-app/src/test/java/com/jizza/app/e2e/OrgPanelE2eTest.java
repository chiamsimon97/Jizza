package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.blueprint.JobStore;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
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
 * Organization Blueprints, Phase 5 part 3: the data behind the metro map and "Where work waits", and replay. A
 * confidential job is in nobody's dots, counts or medians but the people on it (and the Owner), asserted as numbers;
 * every person's dots are exactly the open jobs the job list shows them; a replay writes nothing.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class OrgPanelE2eTest extends OrgJobsSupport {

  @Autowired private JdbcTemplate jdbc;
  @Autowired private JobStore jobStore;

  private String contractId;
  private String featureId;
  private final Map<String, String> jobs = new HashMap<>();

  private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

  @BeforeAll
  void setUp() {
    acme = new AcmeApi(port).build().staff();
    ApiClient sanjay = who("Sanjay Iyer");
    Map<String, Object> review = BlueprintJson.stage("review", "Review", BlueprintJson.unit(acme.units.get("Backend squad")), "head_of_unit",
        List.of(), List.of(), BlueprintJson.field("verdict", "text", true));
    Map<String, Object> graph = BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"), review,
        BlueprintJson.simple("done", "hand_back", "Hand back")), BlueprintJson.chain("start", "review", "done"));
    contractId = publish(acme.anita, Map.of("name", "Contract review", "kind", "company", "numberPrefix", "CON", "allowConfidential", true,
        "startRule", Map.of("positions", List.of(acme.positions.get("Delivery Manager")))), graph, List.of(),
        List.of(BlueprintJson.field("verdict", "text", true)));
    featureId = publish(acme.anita, Map.of("name", "Feature idea", "kind", "company", "numberPrefix", "JOB",
        "startRule", Map.of("positions", List.of(acme.positions.get("Delivery Manager")))),
        BlueprintJson.featureGraph(acme, null, true), BlueprintJson.featureStartForm(), BlueprintJson.featureHandBack());

    jobs.put("open", post(sanjay, contractId, "Vendor terms", Map.of(), Map.of()).path("id").asText());
    jobs.put("secret", post(sanjay, contractId, "PayCo integration terms", Map.of(), Map.of("confidential", true)).path("id").asText());
    jobs.put("other", post(sanjay, contractId, "Hosting terms", Map.of(), Map.of()).path("id").asText());
    jobs.put("doneOpen", post(sanjay, contractId, "Licence terms", Map.of(), Map.of()).path("id").asText());
    jobs.put("doneSecret", post(sanjay, contractId, "Settlement terms", Map.of(), Map.of("confidential", true)).path("id").asText());
    post(sanjay, featureId, "UPI autopay", idea("UPI autopay"), Map.of());
    handBackAsHolder(jobs.get("doneOpen"), "review", Map.of("verdict", "fine"));
    handBackAsHolder(jobs.get("doneSecret"), "review", Map.of("verdict", "settled"));

    // Known times, in the working hours of a past Monday: the open one took 1 hour, the confidential one 4.
    LocalDate monday = LocalDate.now(IST).minusDays(3);
    while (monday.getDayOfWeek().getValue() != 1) monday = monday.minusDays(1);
    setRun(jobs.get("doneOpen"), at(monday, 10, 0), at(monday, 11, 0), at(monday, 13, 0));
    setRun(jobs.get("doneSecret"), at(monday, 10, 0), at(monday, 14, 0), at(monday, 12, 0));
    jdbc.update("update org_stage_run set due_at = now() - interval '2 days' where job_id = ?::uuid and node_id = 'review'", jobs.get("open"));
  }

  private static Timestamp at(LocalDate day, int hour, int minute) {
    return Timestamp.from(ZonedDateTime.of(day, LocalTime.of(hour, minute), IST).toInstant());
  }

  private void setRun(String job, Timestamp entered, Timestamp done, Timestamp due) {
    jdbc.update("update org_stage_run set entered_at = ?, done_at = ?, due_at = ? where job_id = ?::uuid and node_id = 'review'",
        entered, done, due, job);
  }

  private JsonNode panel(ApiClient by) {
    var r = by.get("/api/organization/panel");
    assertThat(r.status()).as(r.body()).isEqualTo(200);
    return r.json();
  }

  private JsonNode line(JsonNode panel, String name) {
    for (JsonNode l : panel.path("lines")) if (name.equals(l.path("name").asText())) return l;
    return null;
  }

  private List<String> numbers(JsonNode line) {
    List<String> out = new ArrayList<>();
    if (line != null) for (JsonNode d : line.path("jobs")) out.add(d.path("title").asText());
    return out;
  }

  private JsonNode row(ApiClient by, String blueprint, String stage) {
    var r = by.get("/api/organization/insights");
    assertThat(r.status()).as(r.body()).isEqualTo(200);
    for (JsonNode w : r.json().path("rows")) {
      if (blueprint.equals(w.path("blueprint").asText()) && stage.equals(w.path("stage").asText())) return w;
    }
    return null;
  }

  // ══════════════════════════════════════════════════════════════════════════
  // The map
  // ══════════════════════════════════════════════════════════════════════════

  @Test
  @Order(1)
  void theMapHasALinePerBlueprintWithItsStationsAndTheDotsAtThem() {
    JsonNode p = panel(acme.anita);
    JsonNode line = line(p, "Feature idea");
    assertThat(line).isNotNull();
    List<String> stations = new ArrayList<>();
    for (JsonNode s : line.path("stations")) stations.add(s.path("id").asText());
    assertThat(stations).containsExactlyInAnyOrder("pm", "ba", "ui", "eng");
    JsonNode pm = null;
    for (JsonNode s : line.path("stations")) if ("pm".equals(s.path("id").asText())) pm = s;
    List<String> next = new ArrayList<>();
    pm.path("next").forEach(n -> next.add(n.asText()));
    assertThat(next).containsExactlyInAnyOrder("ba", "ui");
    assertThat(numbers(line)).containsExactly("UPI autopay");
    JsonNode dot = line.path("jobs").get(0);
    assertThat(dot.path("stationId").asText()).isEqualTo("pm");
    assertThat(dot.path("queued").asBoolean()).isTrue();
    assertThat(dot.path("clock").asText()).isIn("none", "on_track", "due_soon", "past_due");
    assertThat(line(p, "Contract review").path("stations")).hasSize(1);
  }

  @Test
  @Order(2)
  void aConfidentialJobIsInTheDotsOfThePeopleOnItAndTheOwnerOnly() {
    // The Owner and the head who holds the stage see all three open contract jobs.
    assertThat(numbers(line(panel(acme.anita), "Contract review"))).containsExactlyInAnyOrder("Vendor terms", "PayCo integration terms", "Hosting terms");
    assertThat(numbers(line(panel(who("Ravi Kumar")), "Contract review"))).containsExactlyInAnyOrder("Vendor terms", "PayCo integration terms", "Hosting terms");
    assertThat(numbers(line(panel(who("Sanjay Iyer")), "Contract review"))).containsExactlyInAnyOrder("Vendor terms", "PayCo integration terms", "Hosting terms");
    // Vikram's scope reaches the Backend squad, so he sees the plain jobs; the confidential one is not his.
    ApiClient vikram = who("Vikram Shah");
    JsonNode seen = panel(vikram);
    assertThat(numbers(line(seen, "Contract review"))).containsExactlyInAnyOrder("Vendor terms", "Hosting terms");
    assertThat(seen.toString()).doesNotContain("PayCo").doesNotContain("Settlement");
    assertThat(seen.path("openJobs").asInt()).as("the count leaves the confidential job out too")
        .isLessThan(panel(acme.anita).path("openJobs").asInt());
    // Nobody else learns that it exists: a person with no part in it has no dot on any line.
    for (String name : List.of("Rahul Singh", "Neha Gupta", "Priya Nair")) {
      assertThat(panel(who(name)).toString()).as(name).doesNotContain("PayCo");
    }
    assertThat(numbers(line(panel(who("Rahul Singh")), "Contract review"))).isEmpty();
  }

  @Test
  @Order(3)
  void everyPersonsDotsAreExactlyTheOpenJobsTheJobListShowsThem() {
    for (String name : acme.people.keySet()) {
      ApiClient by = who(name);
      Set<String> dots = new TreeSet<>();
      for (JsonNode l : panel(by).path("lines")) for (JsonNode d : l.path("jobs")) dots.add(d.path("jobId").asText());
      Set<String> listed = new TreeSet<>();
      for (JsonNode j : by.get("/api/organization/jobs?status=open&limit=100").json().path("items")) listed.add(j.path("id").asText());
      assertThat(dots).as("the dots of %s", name).isEqualTo(listed);
    }
    Set<String> owner = new TreeSet<>();
    for (JsonNode l : panel(acme.anita).path("lines")) for (JsonNode d : l.path("jobs")) owner.add(d.path("jobId").asText());
    assertThat(owner).contains(jobs.get("secret"));
  }

  // ══════════════════════════════════════════════════════════════════════════
  // Where work waits
  // ══════════════════════════════════════════════════════════════════════════

  @Test
  @Order(4)
  void theNumbersCountTheConfidentialJobsOnlyForThePeopleOnThem() {
    // Open: Vendor, PayCo (confidential) and Hosting. Finished in the window: Licence (60 min), Settlement (confidential, 240 min).
    JsonNode owner = row(acme.anita, "Contract review", "Review");
    assertThat(owner.path("open").asInt()).isEqualTo(3);
    assertThat(owner.path("finished").asInt()).isEqualTo(2);
    assertThat(owner.path("medianWorkingMinutes").asLong()).isEqualTo(150);
    assertThat(owner.path("pastDue").asInt()).isEqualTo(2); // Vendor (due 2 days ago) and Settlement (done after its due time)
    assertThat(owner.path("sentBack").asInt()).isZero();

    JsonNode ravi = row(who("Ravi Kumar"), "Contract review", "Review");
    assertThat(ravi.path("open").asInt()).isEqualTo(3);
    assertThat(ravi.path("medianWorkingMinutes").asLong()).isEqualTo(150);

    // Vikram is not on the confidential jobs: every number leaves them out, so it reads as if they did not exist.
    JsonNode vikram = row(who("Vikram Shah"), "Contract review", "Review");
    assertThat(vikram.path("open").asInt()).isEqualTo(2);
    assertThat(vikram.path("finished").asInt()).isEqualTo(1);
    assertThat(vikram.path("medianWorkingMinutes").asLong()).isEqualTo(60);
    assertThat(vikram.path("pastDue").asInt()).isEqualTo(1);
  }

  @Test
  @Order(5)
  void noFigureIsPerNamedPersonAndAnyoneWithoutTheScopeIsRefused() {
    String body = acme.anita.get("/api/organization/insights").body();
    assertThat(body).doesNotContain("Ravi Kumar").doesNotContain("assignee").doesNotContain("holder").doesNotContain("score").doesNotContain("rank");
    assertThat(who("Rahul Singh").get("/api/organization/insights").status()).isEqualTo(403);
    assertThat(who("Priya Nair").get("/api/organization/insights").ok()).isTrue();
    // A head whose scope does not reach the unit sees no row for it.
    var neha = who("Neha Gupta").get("/api/organization/insights");
    assertThat(neha.ok()).isTrue();
    for (JsonNode w : neha.json().path("rows")) assertThat(w.path("blueprint").asText()).isNotEqualTo("Contract review");
  }

  // ══════════════════════════════════════════════════════════════════════════
  // Replay
  // ══════════════════════════════════════════════════════════════════════════

  private void draftSendsReviewTo(String unit) {
    Map<String, Object> review = BlueprintJson.stage("review", "Review", BlueprintJson.unit(acme.units.get(unit)), "head_of_unit",
        List.of(), List.of(), BlueprintJson.field("verdict", "text", true));
    Map<String, Object> graph = BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"), review,
        BlueprintJson.simple("done", "hand_back", "Hand back")), BlueprintJson.chain("start", "review", "done"));
    var saved = acme.anita.put("/api/organization/blueprints/" + contractId, Map.of("graph", graph));
    assertThat(saved.ok()).as(saved.body()).isTrue();
  }

  private long count(String table) {
    Long n = jdbc.queryForObject("select count(*) from " + table, Long.class);
    return n == null ? 0 : n;
  }

  @Test
  @Order(6)
  void aReplayShowsWhoWouldHaveGotEachStageWritesNothingAndLeavesOutOthersConfidentialJobs() {
    assertThat(acme.anita.post("/api/organization/blueprints/" + contractId + "/replay", Map.of()).status())
        .as("no draft yet").isEqualTo(409);
    draftSendsReviewTo("Frontend squad");

    Map<String, Long> before = new HashMap<>();
    for (String t : List.of("org_job", "org_stage_run", "org_job_event", "org_blueprint", "org_blueprint_version", "notifications",
        "org_job_participant", "org_change_log")) before.put(t, count(t));

    var r = acme.anita.post("/api/organization/blueprints/" + contractId + "/replay", Map.of());
    assertThat(r.status()).as(r.body()).isEqualTo(200);
    JsonNode replay = r.json();
    // The Owner is not on the confidential job, so it is left out; the plain finished job is replayed.
    assertThat(replay.path("items").findValuesAsText("title")).containsExactly("Licence terms");
    assertThat(replay.toString()).doesNotContain("Settlement");
    assertThat(replay.path("notes").toString()).contains("confidential");
    JsonNode item = replay.path("items").get(0);
    assertThat(item.path("differs").asBoolean()).isTrue();
    assertThat(item.path("actual").get(0).path("who").asText()).isEqualTo("Ravi Kumar");
    assertThat(item.path("replayed").get(0).path("who").asText()).isEqualTo("Neha Gupta");
    assertThat(item.path("differences").toString()).contains("Ravi Kumar").contains("Neha Gupta");
    assertThat(replay.path("differing").asInt()).isEqualTo(1);

    // Only people who may edit the blueprint may replay it.
    assertThat(who("Sanjay Iyer").post("/api/organization/blueprints/" + contractId + "/replay", Map.of()).status()).isEqualTo(403);
    assertThat(who("Rahul Singh").post("/api/organization/blueprints/" + contractId + "/replay", Map.of()).status()).isIn(403, 404);

    for (var e : before.entrySet()) assertThat(count(e.getKey())).as("%s is unchanged by a replay", e.getKey()).isEqualTo(e.getValue());
  }

  @Test
  @Order(7)
  void aReplayOfAnotherBlueprintOrAMissingOneIsRefusedNotFailed() {
    assertThat(acme.anita.post("/api/organization/blueprints/" + UUID.randomUUID() + "/replay", Map.of()).status()).isEqualTo(404);
    assertThat(acme.anita.post("/api/organization/blueprints/" + featureId + "/replay", Map.of()).status()).isEqualTo(409);
  }

  @Test
  @Order(8)
  void whenTheInsightsAreCutAtTheCapTheNewestStageRunsAreKeptNotTheOldest() {
    UUID ws = jdbc.queryForObject("select workspace_id from org_job where id = ?::uuid", UUID.class, jobs.get("open"));
    Instant since = Instant.now().minusSeconds(30L * 86_400);
    String scope = "j.workspace_id = :ws";
    List<JobStore.InsightRun> all = jobStore.insightRuns(ws, scope, Map.of("ws", ws), since, 1000);
    assertThat(all).hasSizeGreaterThan(2);
    Instant newest = all.stream().map(JobStore.InsightRun::enteredAt).max(Instant::compareTo).orElseThrow();
    Instant oldest = all.stream().map(JobStore.InsightRun::enteredAt).min(Instant::compareTo).orElseThrow();
    assertThat(newest).isAfter(oldest);
    List<JobStore.InsightRun> cut = jobStore.insightRuns(ws, scope, Map.of("ws", ws), since, 1);
    assertThat(cut).hasSize(1);
    assertThat(cut.get(0).enteredAt()).isEqualTo(newest);
  }
}
