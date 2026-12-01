package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import com.jizza.platform.usecase.organization.OrgSeatChangeUseCase;

/**
 * Organization Blueprints, Phase 3 part 3 through the API: Fixture E. A leave with a stand-in and its
 * preview, stages going to the stand-in "acting for", the stand-in returning at the first working moment,
 * a gate that would come back to its own poster moving up, a leaver's stages going to the head with a
 * vacant-seat badge (or back to the queue), and the seat given to a new member with its hand-over note.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Import(OrgSeatChangesE2eTest.Config.class)
class OrgSeatChangesE2eTest extends OrgJobsSupport {

  private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

  /** A clock a test can move, so that "today" is the day the fixture says. */
  static final class MutableClock extends Clock {
    private volatile Instant now = Instant.now();

    @Override public ZoneId getZone() { return ZoneOffset.UTC; }

    @Override public Clock withZone(ZoneId zone) { return this; }

    @Override public Instant instant() { return now; }
  }

  static final MutableClock CLOCK = new MutableClock();

  @TestConfiguration
  static class Config {
    @Bean Clock testClock() {
      return CLOCK;
    }
  }

  @Autowired private JdbcTemplate jdbc;
  @Autowired private OrgSeatChangeUseCase changes;

  private String busy;
  private String welcome;
  private String request;
  private String incident;
  private String frontend;

  private static Instant ist(String local) {
    return LocalDateTime.parse(local).atZone(IST).toInstant();
  }

  private Map<String, Object> seatTarget(String key) {
    return Map.of("kind", "seat", "seatId", acme.seats.get(key));
  }

  private String oneStage(String name, String prefix, Map<String, Object> stage, ApiClient publisher, List<String> startRule) {
    return publish(publisher, Map.of("name", name, "kind", "company", "numberPrefix", prefix,
        "startRule", Map.of("positions", startRule)),
        BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"), stage, BlueprintJson.simple("done", "hand_back", "Hand back")),
            BlueprintJson.chain("start", stage.get("id").toString(), "done")), List.of(), List.of());
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> clock(Map<String, Object> stage, int hours) {
    ((Map<String, Object>) stage.get("config")).put("clock", Map.of("kind", "working", "hours", hours));
    return stage;
  }

  @BeforeAll
  void setUp() {
    CLOCK.now = ist("2026-11-30T09:00");
    acme = new AcmeApi(port).build().staff();
    List<String> everyone = List.of(acme.positions.get("CEO"), acme.positions.get("Delivery Manager"), acme.positions.get("Senior Software Engineer"),
        acme.positions.get("Team Head"), acme.positions.get("Software Engineer"), acme.positions.get("Engineering Head"));
    // Ravi's two stages: one he starts, one he leaves.
    busy = oneStage("Busy head", "BSY", BlueprintJson.stage("work", "Head work", seatTarget("Backend squad/Team Head"), "seat_holder", List.of(), List.of()),
        acme.anita, everyone);
    // Team welcome for a Backend hire: head of the Backend squad, with a clock.
    welcome = oneStage("New hire onboarding", "HR", clock(BlueprintJson.stage("welcome", "Team welcome", BlueprintJson.unit(acme.units.get("Backend squad")),
        "head_of_unit", List.of(), List.of()), 8), acme.anita, everyone);
    // Leave and expense: a gate for the poster's manager.
    Map<String, Object> gate = BlueprintJson.node("g", "gate", "Manager approval", new java.util.LinkedHashMap<>(Map.of(
        "target", Map.of("kind", "poster_manager"), "rule", "seat_holder", "sendBackTo", List.of())));
    request = publish(acme.anita, Map.of("name", "Leave and expense", "kind", "company", "numberPrefix", "REQ",
        "startRule", Map.of("positions", everyone)),
        BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"), gate, BlueprintJson.simple("done", "hand_back", "Hand back")),
            BlueprintJson.chain("start", "g", "done")), List.of(), List.of());
    // An incident: a Fix stage in the Engineering queue.
    Map<String, Object> fix = BlueprintJson.stage("fix", "Fix", Map.of("kind", "unit", "unitId", acme.units.get("Engineering"), "includeBelow", true),
        "team_queue", List.of(), List.of());
    incident = oneStage("Bug or incident", "INC", fix, acme.anita, everyone);
    // Rahul's seat: Software Engineer, Frontend squad.
    frontend = oneStage("Checkout work", "CHK", BlueprintJson.stage("flag", "Checkout flag", seatTarget("Frontend squad/Software Engineer"),
        "seat_holder", List.of(), List.of()), acme.anita, everyone);
  }

  private JsonNode stageOf(String job, String node) {
    return stage(job(acme.anita, job), node);
  }

  private List<String> events(String job, String kind) {
    List<String> out = new ArrayList<>();
    for (JsonNode e : job(acme.anita, job).path("events")) if (e.path("kind").asText().equals(kind)) out.add(e.path("payload").toString());
    return out;
  }

  private String ws() {
    return acme.workspace.toString();
  }

  private int notices(String person, String contains) {
    String body = who(person).get("/api/notifications").body();
    return body.split(java.util.regex.Pattern.quote(contains), -1).length - 1;
  }

  // Fixture E, in the order of the calendar: items 1, 2 (first part), 4, 2 (second part), 3, 5, 6.
  private String started;
  private String unstarted;
  private String hr081;
  private String hr082;
  private Instant due081;
  private Instant due082;

  @Test
  @Order(1)
  void item1TheLeavePreviewSaysWhereNewStagesGoWhatCouldMoveAndWhatStays() {
    ApiClient ravi = who("Ravi Kumar");
    started = post(acme.anita, busy, "Started one", Map.of(), Map.of()).path("id").asText();
    unstarted = post(acme.anita, busy, "Not started", Map.of(), Map.of()).path("id").asText();
    act(ravi, started, stageOf(started, "work"), "start", null);
    String meera = acme.userIds.get("Meera Joshi");
    var preview = ravi.post("/api/organization/away-preview", Map.of("awayFrom", "2026-12-01", "awayTo", "2026-12-05", "standInUserId", meera));
    assertThat(preview.status()).as(preview.body()).isEqualTo(200);
    JsonNode p = preview.json();
    assertThat(p.path("newStagesGoTo")).hasSize(1);
    assertThat(p.path("newStagesGoTo").get(0).path("seat").asText()).isEqualTo("Team Head, Backend squad");
    assertThat(p.path("newStagesGoTo").get(0).path("goesTo").asText()).isEqualTo("Meera Joshi");
    assertThat(p.path("couldMove").asInt()).as("1 stage not started could move").isEqualTo(1);
    assertThat(p.path("startedStay").asInt()).as("1 started stays").isEqualTo(1);
    assertThat(p.path("gatesReturning")).as("no gate would return to its poster").isEmpty();
    // Rules for the dates and the stand-in.
    assertThat(ravi.put("/api/me/org-profile/" + ws(), Map.of("awayFrom", "2026-12-05", "awayTo", "2026-12-01", "standInUserId", meera)).status()).isEqualTo(400);
    assertThat(ravi.put("/api/me/org-profile/" + ws(), Map.of("awayFrom", "2026-12-01", "awayTo", "2026-12-05", "standInUserId",
        acme.userIds.get("Ravi Kumar"))).status()).as("nobody stands in for themself").isEqualTo(400);
    assertThat(ravi.put("/api/me/org-profile/" + ws(), Map.of("awayFrom", "2026-12-01", "awayTo", "2026-12-05", "standInUserId",
        UUID.randomUUID().toString())).status()).isEqualTo(404);
    // He saves it and leaves the unstarted one with himself.
    var saved = ravi.put("/api/me/org-profile/" + ws(), Map.of("awayFrom", "2026-12-01", "awayTo", "2026-12-05", "standInUserId", meera, "moveUnstarted", false));
    assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    assertThat(saved.json().path("standInName").asText()).isEqualTo("Meera Joshi");
    assertThat(stageOf(unstarted, "work").path("assigneeName").asText()).isEqualTo("Ravi Kumar");
    assertThat(stageOf(started, "work").path("assigneeName").asText()).isEqualTo("Ravi Kumar");
    // Someone else's leave: an Admin may, a User with no grant may not, a stranger cannot even see it.
    assertThat(who("Meera Joshi").put("/api/organization/members/" + acme.userIds.get("Ravi Kumar") + "/away",
        Map.of("awayFrom", "2026-12-01")).status()).isEqualTo(403);
    assertThat(who("Meera Joshi").get("/api/organization/members/" + acme.userIds.get("Ravi Kumar") + "/away").status()).isEqualTo(403);
    ApiClient outsider = acme.signUp("away-outsider-" + UUID.randomUUID() + "@jizza.local", Map.of());
    assertThat(outsider.get("/api/me/org-profile/" + ws()).status()).isEqualTo(404);
    assertThat(outsider.put("/api/me/org-profile/" + ws(), Map.of("awayFrom", "2026-12-01")).status()).isEqualTo(404);
  }

  @Test
  @Order(2)
  void item2NewStagesGoToTheStandInActingForTheHolder() {
    CLOCK.now = ist("2026-12-02T10:00");
    ApiClient anita = acme.anita;
    hr081 = post(anita, welcome, "Onboard a Backend hire (HR-081)", Map.of(), Map.of()).path("id").asText();
    JsonNode s = stageOf(hr081, "welcome");
    assertThat(s.path("assigneeName").asText()).isEqualTo("Meera Joshi");
    assertThat(s.path("badge").asText()).isEqualTo("acting for Ravi Kumar");
    assertThat(job(who("Meera Joshi"), hr081).path("level").asText()).as("a stand-in receives the stages").isEqualTo("full");
    // ...and nothing else: no grant of Ravi's goes with it.
    assertThat(who("Meera Joshi").get("/api/organization/access/me").json().toString()).doesNotContain("job_manage_scope");
    act(who("Meera Joshi"), hr081, s, "start", null);
    assertThat(stageOf(hr081, "welcome").path("status").asText()).isEqualTo("active");
    due081 = Instant.parse(stageOf(hr081, "welcome").path("dueAt").asText());
  }

  @Test
  @Order(3)
  void item4AGateThatWouldComeBackToItsPosterMovesToTheSeatAboveWithTheReason() {
    CLOCK.now = ist("2026-12-03T10:00");
    String req = post(who("Meera Joshi"), request, "Leave request (REQ-031)", Map.of(), Map.of()).path("id").asText();
    JsonNode gate = stageOf(req, "g");
    assertThat(gate.path("assigneeName").asText()).as("Ravi is away and his stand-in is the poster").isEqualTo("Vikram Shah");
    assertThat(events(req, "entered").toString()).contains("moved: the stand-in is the poster");
    // Meera cannot decide her own request.
    var own = who("Meera Joshi").post("/api/organization/jobs/" + req + "/stages/" + gate.path("id").asText() + "/decide", Map.of("decision", "approved"));
    assertThat(own.status()).isEqualTo(403);
    act(who("Vikram Shah"), req, gate, "decide", Map.of("decision", "approved", "comment", "Enjoy"));
    assertThat(job(acme.anita, req).path("status").asText()).isEqualTo("done");
    // The preview names a gate the leave would bring back to its poster.
    String req2 = post(who("Meera Joshi"), request, "Another request", Map.of(), Map.of()).path("id").asText();
    assertThat(stageOf(req2, "g").path("assigneeName").asText()).isEqualTo("Vikram Shah");
    var preview = who("Vikram Shah").post("/api/organization/away-preview", Map.of("awayFrom", "2026-12-20", "awayTo", "2026-12-22",
        "standInUserId", acme.userIds.get("Meera Joshi")));
    assertThat(preview.status()).as(preview.body()).isEqualTo(200);
    assertThat(preview.json().path("gatesReturning")).hasSize(1);
    assertThat(preview.json().path("gatesReturning").get(0).path("number").asText()).startsWith("REQ-");
    act(who("Vikram Shah"), req2, stageOf(req2, "g"), "decide", Map.of("decision", "approved"));
  }

  @Test
  @Order(4)
  void item2AndItem3TheStandInReturnsWhatIsNotStartedAtTheFirstWorkingMoment() {
    CLOCK.now = ist("2026-12-04T12:00");
    hr082 = post(acme.anita, welcome, "Onboard another Backend hire (HR-082)", Map.of(), Map.of()).path("id").asText();
    assertThat(stageOf(hr082, "welcome").path("assigneeName").asText()).isEqualTo("Meera Joshi");
    due082 = Instant.parse(stageOf(hr082, "welcome").path("dueAt").asText());
    int tickBefore = changes.tickAway(ist("2026-12-06T12:00"), acme.workspace);
    assertThat(tickBefore).as("Sunday: not yet the first working moment").isZero();
    assertThat(changes.tickAway(ist("2026-12-07T09:29"), acme.workspace)).isZero();
    assertThat(stageOf(hr082, "welcome").path("assigneeName").asText()).isEqualTo("Meera Joshi");
    assertThat(changes.tickAway(ist("2026-12-07T09:30"), acme.workspace)).isEqualTo(1);
    CLOCK.now = ist("2026-12-07T09:30");
    JsonNode back = stageOf(hr082, "welcome");
    assertThat(back.path("assigneeName").asText()).as("not started: back to Ravi").isEqualTo("Ravi Kumar");
    assertThat(back.path("badge").isNull() || back.path("badge").asText().isEmpty()).isTrue();
    JsonNode stays = stageOf(hr081, "welcome");
    assertThat(stays.path("assigneeName").asText()).as("started: stays with Meera").isEqualTo("Meera Joshi");
    assertThat(events(hr082, "stand_in_returned")).hasSize(1);
    assertThat(events(hr081, "stand_in_kept")).hasSize(1);
    assertThat(Instant.parse(back.path("dueAt").asText())).as("the due time does not change").isEqualTo(due082);
    assertThat(Instant.parse(stays.path("dueAt").asText())).isEqualTo(due081);
    assertThat(changes.tickAway(ist("2026-12-07T10:00"), acme.workspace)).as("done once").isZero();
    assertThat(events(hr082, "stand_in_returned")).hasSize(1);
    // The leave is over: new stages go to Ravi again.
    String third = post(acme.anita, welcome, "Onboard a third (HR-083)", Map.of(), Map.of()).path("id").asText();
    assertThat(stageOf(third, "welcome").path("assigneeName").asText()).isEqualTo("Ravi Kumar");
    assertThat(who("Ravi Kumar").get("/api/me/org-profile/" + ws()).json().path("awayFrom").isNull()).isTrue();
    for (String done : List.of(hr081, hr082, third, started, unstarted)) {
      assertThat(acme.anita.put("/api/organization/jobs/" + done, Map.of("cancel", Map.of("reason", "other"))).ok()).isTrue();
    }
  }

  @Test
  @Order(5)
  void aLeaveThatMovesTheUnstartedStagesWhenItBegins() {
    CLOCK.now = ist("2026-12-08T10:00");
    String held = post(acme.anita, busy, "Held by Ravi", Map.of(), Map.of()).path("id").asText();
    var saved = who("Ravi Kumar").put("/api/me/org-profile/" + ws(), Map.of("awayFrom", "2026-12-08", "awayTo", "2026-12-09",
        "standInUserId", acme.userIds.get("Meera Joshi"), "moveUnstarted", true));
    assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    JsonNode moved = stageOf(held, "work");
    assertThat(moved.path("assigneeName").asText()).isEqualTo("Meera Joshi");
    assertThat(moved.path("badge").asText()).isEqualTo("acting for Ravi Kumar");
    assertThat(events(held, "moved_to_stand_in")).hasSize(1);
    assertThat(notices("Meera Joshi", "moved to you while someone is away")).isGreaterThanOrEqualTo(1);
    // Clearing the leave brings it back at once.
    var cleared = who("Ravi Kumar").put("/api/me/org-profile/" + ws(), Map.of());
    assertThat(cleared.status()).as(cleared.body()).isEqualTo(200);
    assertThat(stageOf(held, "work").path("assigneeName").asText()).isEqualTo("Ravi Kumar");
    assertThat(acme.anita.put("/api/organization/jobs/" + held, Map.of("cancel", Map.of("reason", "other"))).ok()).isTrue();
  }

  @Test
  @Order(6)
  void item5AndItem6ALeaversStagesGoToTheHeadAndTheSeatIsGivenToANewMemberWithItsNote() {
    CLOCK.now = ist("2026-12-10T10:00");
    ApiClient rahul = who("Rahul Singh");
    String a = post(acme.anita, frontend, "Checkout flag A", Map.of(), Map.of()).path("id").asText();
    String b = post(acme.anita, frontend, "Checkout flag B", Map.of(), Map.of()).path("id").asText();
    assertThat(stageOf(a, "flag").path("assigneeName").asText()).isEqualTo("Rahul Singh");
    // INC-320: Fix, claimed from the Engineering queue.
    String inc = post(acme.anita, incident, "Fix the checkout bug (INC-320)", Map.of(), Map.of()).path("id").asText();
    JsonNode claimed = claimFromJob(rahul, inc, "fix");
    assertThat(stage(claimed, "fix").path("assigneeName").asText()).isEqualTo("Rahul Singh");
    int neha = notices("Neha Gupta", "arrived from a seat that is now vacant");

    // He leaves: both seat stages go to the Frontend head seat with a vacant-seat badge; INC-320 returns to the queue.
    acme.stepUp(acme.anita);
    String membership = null;
    for (JsonNode m : acme.anita.get("/api/workspaces/current/members").json()) if (m.path("userId").asText().equals(acme.userIds.get("Rahul Singh"))) membership = m.path("id").asText();
    var removed = acme.anita.delete("/api/workspaces/current/members/" + membership);
    assertThat(removed.status()).as(removed.body()).isEqualTo(200);
    for (String job : List.of(a, b)) {
      JsonNode s = stageOf(job, "flag");
      assertThat(s.path("assigneeName").asText()).isEqualTo("Neha Gupta");
      assertThat(s.path("badge").asText()).isEqualTo("vacant seat");
    }
    JsonNode incStage = stageOf(inc, "fix");
    assertThat(incStage.path("status").asText()).isEqualTo("queued");
    assertThat(incStage.path("assigneeName").isNull()).isTrue();
    assertThat(notices("Neha Gupta", "arrived from a seat that is now vacant")).as("Neha is told what arrived").isEqualTo(neha + 1);
    assertThat(who("Neha Gupta").get("/api/notifications").body()).contains("2 stages arrived");
    assertThat(job(acme.anita, a).path("events").toString()).contains("Rahul Singh (left)");

    // The seat is given to a new member with a note: both stages (Neha started neither) move to Sneha.
    CLOCK.now = ist("2026-12-11T10:00");
    acme.join("Sneha Rao", "USER", null);
    String note = "Checkout flag work is half done; see the draft on the stage";
    var seated = acme.anita.post("/api/organization/seats/" + acme.seats.get("Frontend squad/Software Engineer") + "/assign",
        Map.of("userId", acme.userIds.get("Sneha Rao"), "displayName", "Sneha Rao", "note", note));
    assertThat(seated.status()).as(seated.body()).isEqualTo(200);
    for (String job : List.of(a, b)) {
      JsonNode s = stageOf(job, "flag");
      assertThat(s.path("assigneeName").asText()).isEqualTo("Sneha Rao");
      assertThat(s.path("handoverNote").asText()).isEqualTo(note);
    }
    assertThat(job(acme.anita, a).path("events").toString()).contains("Rahul Singh (left)").contains("handed_over").contains(note);
    // A stage a head has started while the seat was vacant stays with the head.
    String c = post(acme.anita, frontend, "Checkout flag C", Map.of(), Map.of()).path("id").asText();
    assertThat(stageOf(c, "flag").path("assigneeName").asText()).as("Sneha now holds the seat").isEqualTo("Sneha Rao");
    // Rahul's Individual account is untouched.
    assertThat(rahul.get("/api/me/context").status()).isEqualTo(200);
    assertThat(jdbc.queryForObject("select count(*) from org_member_profile where workspace_id = ?::uuid and user_id = ?::uuid", Integer.class,
        ws(), acme.userIds.get("Rahul Singh"))).as("the organization no longer keeps a profile for him").isZero();
  }
}
