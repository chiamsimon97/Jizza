package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.blueprint.WorkCalendar;
import com.jizza.engine.api.blueprint.WorkingClock;
import com.jizza.platform.usecase.organization.OrgClockService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Organization Blueprints, Phase 3 part 2 through the API: the due time and notice times a stage gets on
 * entry, the holiday list and the calendar recomputing them without resending, each notice sent once per
 * attempt, a stand-in or the boss receiving what an absent person would, a new attempt with a full clock,
 * the queue's unclaimed notice and the longest-path estimate.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class OrgClockE2eTest extends OrgJobsSupport {

  private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

  @Autowired private JdbcTemplate jdbc;
  @Autowired private OrgClockService clocks;

  private String eightHours;
  private String retry;
  private String queue;

  private static Instant ist(String local) {
    return LocalDateTime.parse(local).atZone(IST).toInstant();
  }

  private static Map<String, Object> withClock(Map<String, Object> stage, Map<String, Object> clock) {
    @SuppressWarnings("unchecked") Map<String, Object> config = (Map<String, Object>) stage.get("config");
    config.put("clock", clock);
    return stage;
  }

  private Map<String, Object> seat(String key) {
    return Map.of("kind", "seat", "seatId", acme.seats.get(key));
  }

  @BeforeAll
  void setUp() {
    acme = new AcmeApi(port).build().staff();
    // One stage held by Ravi (Team Head, Backend squad) with an eight-hour working clock, shorter when urgent.
    eightHours = publish(acme.anita, Map.of("name", "Eight hours", "kind", "company", "numberPrefix", "CLK"),
        BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"),
            withClock(BlueprintJson.stage("work", "Work", seat("Backend squad/Team Head"), "seat_holder", List.of(), List.of()),
                Map.of("kind", "working", "hours", 8, "byPriority", Map.of("urgent", Map.of("hours", 2)))),
            BlueprintJson.simple("done", "hand_back", "Hand back")), BlueprintJson.chain("start", "work", "done")), List.of(), List.of());
    // A then B; B (Ravi) has a four-hour clock and may send back to A (Meera).
    retry = publish(acme.anita, Map.of("name", "Back and forth", "kind", "company", "numberPrefix", "BNF"),
        BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"),
            BlueprintJson.stage("a", "Prepare", seat("Backend squad/Senior Software Engineer"), "seat_holder", List.of(), List.of()),
            withClock(BlueprintJson.stage("b", "Check", seat("Backend squad/Team Head"), "seat_holder", List.of(), List.of("a")),
                Map.of("kind", "working", "hours", 4)),
            BlueprintJson.simple("done", "hand_back", "Hand back")), BlueprintJson.chain("start", "a", "b", "done")), List.of(), List.of());
    // A queue stage in Product management with a two-hour clock.
    Map<String, Object> q = withClock(BlueprintJson.stage("q", "Triage", BlueprintJson.unit(acme.units.get("Product management")), "team_queue",
        List.of(), List.of()), Map.of("kind", "working", "hours", 4));
    queue = publish(acme.anita, Map.of("name", "Waiting room", "kind", "company", "numberPrefix", "WRM"),
        BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"), q, BlueprintJson.simple("done", "hand_back", "Hand back")),
            BlueprintJson.chain("start", "q", "done")), List.of(), List.of());
  }

  private WorkCalendar calendar() {
    Set<LocalDate> holidays = new java.util.HashSet<>();
    for (JsonNode h : acme.anita.get("/api/organization/settings/holidays").json()) holidays.add(LocalDate.parse(h.path("day").asText()));
    try {
      return WorkCalendar.of(new com.fasterxml.jackson.databind.ObjectMapper().readTree(
          "{\"tz\":\"Asia/Kolkata\",\"days\":[1,2,3,4,5],\"start\":\"09:30\",\"end\":\"18:30\"}"), holidays);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private void enterAt(String job, String nodeId, String local) {
    jdbc.update("update org_stage_run set entered_at = ? where job_id = ?::uuid and node_id = ?", java.sql.Timestamp.from(ist(local)), job, nodeId);
    jdbc.update("update org_stage_run set notices_sent = '{}' where job_id = ?::uuid and node_id = ?", job, nodeId);
    clocks.recomputeAll(acme.workspace);
  }

  private int count(ApiClient who, String contains) {
    String body = who.get("/api/notifications").body();
    return body.split(java.util.regex.Pattern.quote(contains), -1).length - 1;
  }

  @Test
  @Order(1)
  void aStageGetsItsDueTimeOnEntryAndTheCalendarsHolidaysMoveIt() {
    String job = post(acme.anita, eightHours, "Clock one", Map.of(), Map.of()).path("id").asText();
    JsonNode work = stage(job(acme.anita, job), "work");
    assertThat(work.path("assigneeName").asText()).isEqualTo("Ravi Kumar");
    Instant entered = Instant.parse(work.path("enteredAt").asText());
    assertThat(Instant.parse(work.path("dueAt").asText())).isEqualTo(WorkingClock.addWorking(entered, Duration.ofHours(8), calendar()));

    // Fixture C case 1: entered Fri 2026-12-04 16:00: due Mon 2026-12-07 15:00.
    enterAt(job, "work", "2026-12-04T16:00");
    assertThat(Instant.parse(stage(job(acme.anita, job), "work").path("dueAt").asText())).isEqualTo(ist("2026-12-07T15:00"));
    // Case 7: the owner adds Monday 7 December as a holiday; the due time moves, nothing is sent twice.
    var added = acme.anita.post("/api/organization/settings/holidays", Map.of("day", "2026-12-07", "name", "Founders' day"));
    assertThat(added.status()).as(added.body()).isEqualTo(201);
    assertThat(Instant.parse(stage(job(acme.anita, job), "work").path("dueAt").asText())).isEqualTo(ist("2026-12-08T15:00"));
    assertThat(acme.anita.post("/api/organization/settings/holidays", Map.of("name", "no day")).status()).isEqualTo(400);
    assertThat(who("Meera Joshi").post("/api/organization/settings/holidays", Map.of("day", "2026-12-08")).status()).isEqualTo(403);
    assertThat(who("Meera Joshi").get("/api/organization/settings/holidays").json()).hasSize(1);
    String holiday = acme.anita.get("/api/organization/settings/holidays").json().get(0).path("id").asText();
    assertThat(acme.anita.delete("/api/organization/settings/holidays/" + holiday).ok()).isTrue();
    assertThat(acme.anita.delete("/api/organization/settings/holidays/" + holiday).status()).isEqualTo(404);
    assertThat(Instant.parse(stage(job(acme.anita, job), "work").path("dueAt").asText())).isEqualTo(ist("2026-12-07T15:00"));
    // A calendar change recomputes too: a seven-day week from 08:00 to 20:00.
    var week = acme.anita.put("/api/organization/settings", Map.of("calendar", Map.of("tz", "Asia/Kolkata", "days", List.of(1, 2, 3, 4, 5, 6, 7),
        "start", "08:00", "end", "20:00")));
    assertThat(week.ok()).as(week.body()).isTrue();
    assertThat(Instant.parse(stage(job(acme.anita, job), "work").path("dueAt").asText())).isEqualTo(ist("2026-12-05T12:00"));
    assertThat(acme.anita.put("/api/organization/settings", Map.of("calendar", Map.of("tz", "Asia/Kolkata", "days", List.of(1, 2, 3, 4, 5),
        "start", "09:30", "end", "18:30"))).ok()).isTrue();
    assertThat(Instant.parse(stage(job(acme.anita, job), "work").path("dueAt").asText())).isEqualTo(ist("2026-12-07T15:00"));
    // A priority with its own length.
    String urgent = post(acme.anita, eightHours, "Urgent one", Map.of(), Map.of("priority", "urgent")).path("id").asText();
    enterAt(urgent, "work", "2026-12-07T09:30");
    assertThat(Instant.parse(stage(job(acme.anita, urgent), "work").path("dueAt").asText())).isEqualTo(ist("2026-12-07T11:30"));
    for (String open : List.of(job, urgent)) {
      assertThat(acme.anita.put("/api/organization/jobs/" + open, Map.of("cancel", Map.of("reason", "other"))).ok()).isTrue();
    }
  }

  @Test
  @Order(2)
  void eachNoticeIsSentOnceAndGoesToTheRightPerson() {
    String job = post(acme.anita, eightHours, "Notices", Map.of(), Map.of()).path("id").asText();
    enterAt(job, "work", "2026-12-04T16:00");
    ApiClient ravi = who("Ravi Kumar");
    ApiClient vikram = who("Vikram Shah");
    int reminders = count(ravi, "Reminder: ");
    int pastDue = count(vikram, "Past due: ");
    // Before the reminder (Mon 13:00) nothing is sent; the stage was entered Friday 16:00 so the points are in December 2026.
    assertThat(clocks.tick(ist("2026-12-07T12:59"), acme.workspace)).isZero();
    assertThat(clocks.tick(ist("2026-12-07T13:00"), acme.workspace)).isEqualTo(1);
    assertThat(count(ravi, "Reminder: ")).isEqualTo(reminders + 1);
    assertThat(clocks.tick(ist("2026-12-07T13:30"), acme.workspace)).as("once per attempt").isZero();
    assertThat(clocks.tick(ist("2026-12-07T15:00"), acme.workspace)).isEqualTo(1);
    assertThat(count(vikram, "Past due: ")).as("the seat it reports to").isEqualTo(pastDue + 1);
    assertThat(clocks.tick(ist("2026-12-08T09:59"), acme.workspace)).isZero();
    assertThat(clocks.tick(ist("2026-12-08T10:00"), acme.workspace)).as("up-escalation to the head above").isEqualTo(1);
    assertThat(clocks.tick(ist("2026-12-20T10:00"), acme.workspace)).isZero();
    assertThat(count(ravi, "Reminder: ")).isEqualTo(reminders + 1);
    JsonNode view = job(acme.anita, job);
    List<String> kinds = new java.util.ArrayList<>();
    for (JsonNode e : view.path("events")) if (e.path("kind").asText().startsWith("notice")) kinds.add(e.path("payload").path("notice").asText());
    assertThat(kinds).containsExactly("reminder", "past_due", "up");
    // A finished stage is left alone.
    handBack(ravi, job, "work", Map.of());
    assertThat(clocks.tick(ist("2026-12-30T10:00"), acme.workspace)).isZero();
  }

  @Test
  @Order(3)
  void aNoticeForSomeoneWhoIsAwayGoesToTheirStandInElseTheSeatTheyReportTo() {
    String job = post(acme.anita, eightHours, "Away", Map.of(), Map.of()).path("id").asText();
    enterAt(job, "work", "2026-12-04T16:00");
    LocalDate today = LocalDate.of(2026, 12, 7);
    // Ravi is away on the day of the notice with Meera standing in: the reminder goes to Meera.
    jdbc.update("update org_member_profile set away_from = ?, away_to = ?, stand_in_user_id = ?::uuid where workspace_id = ? and user_id = ?::uuid",
        java.sql.Date.valueOf(today.minusDays(1)), java.sql.Date.valueOf(today.plusDays(1)), acme.userIds.get("Meera Joshi"), acme.workspace,
        acme.userIds.get("Ravi Kumar"));
    int meera = count(who("Meera Joshi"), "Reminder: ");
    assertThat(clocks.tick(ist("2026-12-07T13:00"), acme.workspace)).isEqualTo(1);
    assertThat(count(who("Meera Joshi"), "Reminder: ")).isEqualTo(meera + 1);
    // With no stand-in the notice goes to the seat Ravi reports to: Vikram.
    String second = post(acme.anita, eightHours, "Away without a stand-in", Map.of(), Map.of()).path("id").asText();
    enterAt(second, "work", "2026-12-04T16:00");
    jdbc.update("update org_member_profile set stand_in_user_id = null where workspace_id = ? and user_id = ?::uuid", acme.workspace, acme.userIds.get("Ravi Kumar"));
    int vikram = count(who("Vikram Shah"), "Reminder: ");
    assertThat(clocks.tick(ist("2026-12-07T13:00"), acme.workspace)).isEqualTo(1);
    assertThat(count(who("Vikram Shah"), "Reminder: ")).isEqualTo(vikram + 1);
    jdbc.update("update org_member_profile set away_from = null, away_to = null where workspace_id = ? and user_id = ?::uuid", acme.workspace, acme.userIds.get("Ravi Kumar"));
    // Finish the two so their later notices do not leak into other cases.
    handBack(who("Ravi Kumar"), job, "work", Map.of());
    handBack(who("Ravi Kumar"), second, "work", Map.of());
  }

  @Test
  @Order(4)
  void aSentBackStageGetsANewAttemptWithAFullClockAndFreshNoticePoints() {
    ApiClient ravi = who("Ravi Kumar");
    String job = post(acme.anita, retry, "Again", Map.of(), Map.of()).path("id").asText();
    handBackAsHolder(job, "a", Map.of());
    enterAt(job, "b", "2026-12-07T09:30");
    int before = count(ravi, "Reminder: ");
    assertThat(clocks.tick(ist("2026-12-07T12:30"), acme.workspace)).as("75% of 4 h").isEqualTo(1);
    assertThat(count(ravi, "Reminder: ")).isEqualTo(before + 1);
    // Ravi has seen the first reminder: an unread repeat would be folded into it (G32).
    assertThat(ravi.post("/api/notifications/read-all", Map.of()).status()).isLessThan(300);
    act(ravi, job, stage(job(ravi, job), "b"), "send-back", Map.of("target", "a", "reason", "Missing tests"));
    handBackAsHolder(job, "a", Map.of());
    JsonNode second = stage(job(acme.anita, job), "b");
    assertThat(second.path("attempt").asInt()).isEqualTo(2);
    Instant entered = Instant.parse(second.path("enteredAt").asText());
    assertThat(Instant.parse(second.path("dueAt").asText())).as("a full clock").isEqualTo(WorkingClock.addWorking(entered, Duration.ofHours(4), calendar()));
    // The notice points of the new attempt are its own: its reminder is sent again.
    Instant reminder = WorkingClock.addWorking(entered, Duration.ofHours(3), calendar());
    assertThat(clocks.tick(reminder, acme.workspace)).isEqualTo(1);
    assertThat(count(ravi, "Reminder: ")).isEqualTo(before + 2);
    assertThat(clocks.tick(reminder.plusSeconds(60), acme.workspace)).isZero();
    handBack(ravi, job, "b", Map.of());
  }

  @Test
  @Order(5)
  void aStageWaitingInAQueueNotifiesTheHeadOnceWhenNobodyHasClaimedIt() {
    String job = post(acme.anita, queue, "Unclaimed", Map.of(), Map.of()).path("id").asText();
    assertThat(stage(job(acme.anita, job), "q").path("status").asText()).isEqualTo("queued");
    enterAt(job, "q", "2026-12-07T09:30");
    ApiClient priya = who("Priya Nair");
    int before = count(priya, "Nobody has taken this yet");
    assertThat(clocks.tick(ist("2026-12-07T10:29"), acme.workspace)).isZero();
    assertThat(clocks.tick(ist("2026-12-07T10:30"), acme.workspace)).as("25% of 4 h = 1 h").isEqualTo(1);
    assertThat(count(priya, "Nobody has taken this yet")).as("the head of the unit").isEqualTo(before + 1);
    assertThat(clocks.tick(ist("2026-12-07T11:30"), acme.workspace)).as("not again").isZero();
    // Once claimed, the reminder goes to the holder and no queue notice is left.
    claim(who("Karan Mehta"), "Product management", job, "q");
    assertThat(clocks.tick(ist("2026-12-07T12:30"), acme.workspace)).isEqualTo(1);
    assertThat(count(who("Karan Mehta"), "Reminder: ")).isEqualTo(1);
    handBack(who("Karan Mehta"), job, "q", Map.of());
  }

  @Test
  @Order(6)
  void theLongestPathOfClocksIsEstimatedBeforePostingAndComparedWithWantedBy() {
    // PM 1 day, then BA 2 days beside UI 1 day, then Engineering 10 days: 1 + 2 + 10 = 13 working days.
    Map<String, Object> pm = withClock(BlueprintJson.stage("pm", "PM", seat("Product management/PM Head"), "seat_holder", List.of(), List.of()), Map.of("days", 1));
    Map<String, Object> ba = withClock(BlueprintJson.stage("ba", "BA", seat("Business analysis/BA Lead"), "seat_holder", List.of(), List.of()), Map.of("days", 2));
    Map<String, Object> ui = withClock(BlueprintJson.stage("ui", "UI", seat("UI team/UI Lead"), "seat_holder", List.of(), List.of()), Map.of("days", 1));
    Map<String, Object> eng = withClock(BlueprintJson.stage("eng", "Engineering", seat("Engineering/Engineering Head"), "seat_holder", List.of(), List.of()), Map.of("days", 10));
    String id = publish(acme.anita, Map.of("name", "Thirteen days", "kind", "company", "numberPrefix", "THI"),
        BlueprintJson.graph(List.of(BlueprintJson.simple("start", "start", "Start"), pm, BlueprintJson.simple("s", "side_by_side", "Side by side"), ba, ui,
            BlueprintJson.simple("w", "wait_for_all", "Wait for all"), eng, BlueprintJson.simple("done", "hand_back", "Hand back")),
            List.of(BlueprintJson.edge("start", "pm"), BlueprintJson.edge("pm", "s"), BlueprintJson.edge("s", "ba"), BlueprintJson.edge("s", "ui"),
                BlueprintJson.edge("ba", "w"), BlueprintJson.edge("ui", "w"), BlueprintJson.edge("w", "eng"), BlueprintJson.edge("eng", "done"))),
        List.of(), List.of());
    var estimate = acme.anita.get("/api/organization/blueprints/" + id + "/estimate?priority=normal");
    assertThat(estimate.status()).as(estimate.body()).isEqualTo(200);
    assertThat(estimate.json().path("workingDays").asDouble()).isEqualTo(13.0);
    List<String> path = new java.util.ArrayList<>();
    estimate.json().path("path").forEach(p -> path.add(p.asText()));
    assertThat(path).containsExactly("PM", "BA", "Engineering");
    assertThat(who("Rahul Singh").get("/api/organization/blueprints/" + id + "/estimate").status()).as("not his to see").isIn(403, 404);
    // A posted job wanted in 5 days is likely late by about 8 working days.
    String wanted = LocalDate.now(IST).plusDays(7).toString();
    JsonNode posted = post(acme.anita, id, "Big one", Map.of(), Map.of("wantedBy", wanted));
    JsonNode likely = job(acme.anita, posted.path("id").asText()).path("estimate");
    assertThat(likely.isMissingNode() || likely.isNull()).isFalse();
    assertThat(likely.path("workingDays").asDouble()).isEqualTo(13.0);
    assertThat(likely.path("lateByWorkingDays").asDouble()).isGreaterThan(5.0);
    var cancelled = acme.anita.put("/api/organization/jobs/" + posted.path("id").asText(), Map.of("cancel", Map.of("reason", "other")));
    assertThat(cancelled.ok()).isTrue();
  }
}
