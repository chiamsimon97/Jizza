package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.memory.Actor;
import com.jizza.engine.api.structure.SlotWrite;
import com.jizza.engine.api.structure.SlotWriteResult;
import com.jizza.engine.api.structure.Structures;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.reminders.CatoReminderService;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Cato's Work record, Phase 2 (spec 4.3, 5.1, 5.2, 5.4, 5.6, fixtures C7-C10): projects and wins,
 * goals with their gap, learning, reviews, the skills map, the appraisal pack and the daily nudges.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class CatoGrowthE2eTest extends E2eSupport {

  private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

  @LocalServerPort private int port;
  @Autowired private Structures structures;
  @Autowired private CatoReminderService reminders;
  @Autowired private JdbcTemplate jdbc;

  private record Account(ApiClient api, UUID id) {}

  private Account signUp() {
    ApiClient c = new ApiClient(port);
    c.prime();
    String email = "cato-growth-" + UUID.randomUUID() + "@jizza.local";
    assertThat(c.post("/api/auth/register", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    assertThat(c.post("/api/auth/login", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    return new Account(c, jdbc.queryForObject("select id from users where email = ?", UUID.class, email));
  }

  private static JsonNode ok(ApiClient.Result r) {
    assertThat(r.ok()).as(r.body()).isTrue();
    return r.json();
  }

  private static LocalDate today() {
    return LocalDate.now(INDIA);
  }

  private static JsonNode skill(JsonNode map, String name) {
    for (JsonNode s : map.path("skills")) if (s.path("name").asText().equalsIgnoreCase(name)) return s;
    throw new AssertionError("no " + name + " in " + map);
  }

  @Test
  void c7TheSkillsMapCountsOverlappingJobsOnce() {
    Account a = signUp();
    ok(a.api().post("/api/cato/positions", Map.of("employer", "Acme", "title", "Engineer", "startMonth", "2020-01",
        "endMonth", "2022-12", "skills", List.of("Kotlin", "SQL"))));
    ok(a.api().post("/api/cato/positions", Map.of("employer", "Zoho", "title", "Senior Engineer", "startMonth", "2022-06",
        "skills", List.of("kotlin"))));
    ok(a.api().post("/api/cato/skills", Map.of("name", "Rust", "level", "learning")));
    JsonNode map = ok(a.api().get("/api/cato/skills-map"));
    YearMonth now = YearMonth.from(today());
    int expected = (int) (YearMonth.of(2020, 1).until(now, java.time.temporal.ChronoUnit.MONTHS) + 1);
    JsonNode kotlin = skill(map, "Kotlin");
    assertThat(kotlin.path("months").asInt()).as("Jun-Dec 2022 counted once").isEqualTo(expected);
    assertThat(kotlin.path("lastUsed").asText()).isEqualTo("now");
    assertThat(kotlin.path("evidence")).hasSize(2);
    assertThat(skill(map, "SQL").path("months").asInt()).isEqualTo(36);
    assertThat(skill(map, "SQL").path("lastUsed").asText()).isEqualTo("2022-12");
    assertThat(skill(map, "Rust").path("noEvidence").asBoolean()).isTrue();
    assertThat(map.path("skills").get(0).path("name").asText()).as("longest first").isEqualToIgnoringCase("Kotlin");
  }

  @Test
  void c8AGoalsGapReadsLevelsAndEvidence() {
    Account a = signUp();
    ok(a.api().post("/api/cato/skills", Map.of("name", "Kotlin", "level", "expert")));
    ok(a.api().post("/api/cato/skills", Map.of("name", "System design", "level", "working")));
    ok(a.api().post("/api/cato/projects", Map.of("name", "Payments revamp", "startMonth", "2024-01", "skills", List.of("Kafka"))));
    JsonNode goal = ok(a.api().post("/api/cato/goals", Map.of("title", "Staff engineer", "targetDate", "2027-12-31",
        "skills", List.of("Kotlin", "System design", "Kafka", "Mentoring"), "targetLevel", "strong")));
    String goalId = goal.path("id").asText();
    ok(a.api().post("/api/cato/learning", Map.of("title", "Designing Data-Intensive Applications", "kind", "book",
        "status", "doing", "skills", List.of("System design"))));
    JsonNode gap = ok(a.api().get("/api/cato/goals/" + goalId + "/gap"));
    Map<String, String> states = new java.util.HashMap<>();
    gap.path("skills").forEach(s -> states.put(s.path("name").asText(), s.path("state").asText()));
    assertThat(states).containsEntry("Kotlin", "have").containsEntry("System design", "partial")
        .containsEntry("Kafka", "partial").containsEntry("Mentoring", "missing");
    assertThat(gap.path("have").asInt()).isEqualTo(1);
    JsonNode design = gap.path("skills").get(1);
    assertThat(design.path("learning").get(0).path("title").asText()).startsWith("Designing");

    // Milestones and check-ins belong to the goal.
    ok(a.api().post("/api/cato/goal-milestones", Map.of("goalId", goalId, "title", "Lead a design review")));
    ok(a.api().post("/api/cato/goal-checkins", Map.of("goalId", goalId, "note", "Started", "progressPct", 10)));
    assertThat(a.api().post("/api/cato/goal-checkins", Map.of("goalId", goalId, "progressPct", 120)).status()).isEqualTo(400);
    assertThat(signUp().api().post("/api/cato/goal-milestones", Map.of("goalId", goalId, "title", "x")).status())
        .as("another account's goal").isEqualTo(400);
    // Marking it met stamps the day.
    assertThat(ok(a.api().patch("/api/cato/goals/" + goalId, Map.of("status", "met"))).path("metOn").asText())
        .isEqualTo(today().toString());
  }

  @Test
  void c9TheAppraisalPackHoldsOnlyThePeriod() {
    Account a = signUp();
    ok(a.api().post("/api/cato/achievements", Map.of("title", "Cut build time from 20 to 8 minutes", "onDate", "2025-06-10",
        "metricText", "60% faster")));
    ok(a.api().post("/api/cato/achievements", Map.of("title", "Old win", "onDate", "2024-12-01")));
    ok(a.api().post("/api/cato/projects", Map.of("name", "Payments revamp", "startMonth", "2025-02", "endMonth", "2025-09",
        "outcome", "Shipped to all users")));
    ok(a.api().post("/api/cato/projects", Map.of("name", "Old project", "startMonth", "2023-01", "endMonth", "2023-06")));
    ok(a.api().post("/api/cato/reviews", Map.of("kind", "feedback_received", "onDate", "2025-08-01", "personName", "Priya",
        "strengths", "Clear design docs")));
    ok(a.api().post("/api/cato/reviews", Map.of("kind", "feedback_given", "onDate", "2025-08-02", "personName", "Arun")));
    ok(a.api().post("/api/cato/certifications", Map.of("name", "CKA", "issuedOn", "2025-11-01")));
    JsonNode pack = ok(a.api().get("/api/cato/appraisal?from=2025-04-01&to=2026-03-31"));
    assertThat(pack.path("achievements")).hasSize(1);
    assertThat(pack.path("projects")).hasSize(1);
    assertThat(pack.path("feedback")).as("feedback given is not the user's").hasSize(1);
    assertThat(pack.path("certifications")).hasSize(1);
    assertThat(pack.path("text").asText()).contains("Cut build time").contains("Payments revamp").contains("Priya")
        .doesNotContain("Old win").doesNotContain("Old project");
    assertThat(a.api().get("/api/cato/appraisal?from=2026-01-01&to=2025-01-01").status()).isEqualTo(400);
  }

  @Test
  void c10ACertificateExpiringWithinTheSetDaysIsRemindedOnce() {
    Account a = signUp();
    ok(a.api().post("/api/cato/certifications", Map.of("name", "AWS SAA", "issuedOn", today().minusYears(3).plusDays(45).toString(),
        "expiresOn", today().plusDays(45).toString())));
    ok(a.api().post("/api/cato/certifications", Map.of("name", "Far away", "expiresOn", today().plusDays(200).toString())));
    assertThat(ok(a.api().get("/api/cato/config")).findValuesAsText("key")).contains("reminders.cert_expiry_days");
    assertThat(reminders.dailyFor(a.id(), today())).isEqualTo(1);
    assertThat(reminders.dailyFor(a.id(), today().plusDays(1))).as("not repeated next day").isZero();
    assertThat(jdbc.queryForObject("select count(*) from notifications where user_id = ? and body like '%AWS SAA%'",
        Integer.class, a.id())).isEqualTo(1);

    // With the window at 30 days, a 45-day certificate is not due yet.
    Account b = signUp();
    ok(b.api().put("/api/cato/config/reminders.cert_expiry_days", Map.of("value", 30)));
    ok(b.api().post("/api/cato/certifications", Map.of("name", "CKA", "expiresOn", today().plusDays(45).toString())));
    assertThat(reminders.dailyFor(b.id(), today())).isZero();
    assertThat(b.api().put("/api/cato/config/reminders.cert_expiry_days", Map.of("value", 0)).status()).isEqualTo(400);
  }

  @Test
  void winsGoalsLearningAndFeedbackFromChatLandInTheirLists() {
    Account a = signUp();
    var win = structures.write(a.id(), new SlotWrite("professional.achievement", Json.obj()
        .put("title", "Cut build time from 20 to 8 minutes").put("metricText", "60% faster"), "win", null, false), Actor.system());
    assertThat(win.result().status()).isEqualTo(SlotWriteResult.Status.SAVED);
    assertThat(win.chip().payload().path("screen").asText()).isEqualTo("/career?view=projects");
    assertThat(ok(a.api().get("/api/cato/achievements")).get(0).path("onDate").asText()).isEqualTo(today().toString());

    var goal = structures.write(a.id(), new SlotWrite("professional.goal", Json.obj().put("title", "Become a staff engineer")
        .put("targetDate", "2027-12-31"), "goal", null, false), Actor.system());
    assertThat(goal.result().status()).isEqualTo(SlotWriteResult.Status.SAVED);
    var met = structures.write(a.id(), new SlotWrite("professional.goal", Json.obj().put("title", "become a Staff Engineer")
        .put("status", "met"), "met", null, false), Actor.system());
    assertThat(met.result().status()).isEqualTo(SlotWriteResult.Status.UPDATED);
    assertThat(ok(a.api().get("/api/cato/goals")).get(0).path("metOn").asText()).isEqualTo(today().toString());
    ok(a.api().post("/api/structures/undo", Map.of("token", met.token())));
    JsonNode back = ok(a.api().get("/api/cato/goals")).get(0);
    assertThat(back.path("status").asText()).isEqualTo("active");
    assertThat(back.path("metOn").isNull()).isTrue();

    var course = structures.write(a.id(), new SlotWrite("professional.learning", Json.obj().put("title", "Kubernetes for developers")
        .put("provider", "Udemy").put("status", "doing"), "course", null, false), Actor.system());
    assertThat(course.result().status()).isEqualTo(SlotWriteResult.Status.SAVED);
    assertThat(ok(a.api().get("/api/cato/learning")).get(0).path("startedOn").asText()).isEqualTo(today().toString());

    var praise = structures.write(a.id(), new SlotWrite("professional.review", Json.obj().put("personName", "Priya")
        .put("strengths", "Excellent design docs"), "praise", null, false), Actor.system());
    assertThat(praise.result().status()).isEqualTo(SlotWriteResult.Status.SAVED);
    assertThat(ok(a.api().get("/api/cato/reviews")).get(0).path("kind").asText()).isEqualTo("feedback_received");
  }
}
