package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.memory.Actor;
import com.jizza.engine.api.structure.SlotWrite;
import com.jizza.engine.api.structure.SlotWriteResult;
import com.jizza.engine.api.structure.Structures;
import com.jizza.engine.api.util.Json;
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
 * Cato's Work record, Phase 1 (spec 4.3, 4.4, fixtures C1-C6): the Work page's lists, and work facts
 * from chat saved straight into the record with Undo. Facts are sent as the memory learner sends
 * them (the model's extraction is covered by the learner's own tests).
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class CatoFoundationE2eTest extends E2eSupport {

  private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

  @LocalServerPort private int port;
  @Autowired private Structures structures;
  @Autowired private JdbcTemplate jdbc;

  private record Account(ApiClient api, UUID id) {}

  private Account signUp() {
    ApiClient c = new ApiClient(port);
    c.prime();
    String email = "cato-" + UUID.randomUUID() + "@jizza.local";
    assertThat(c.post("/api/auth/register", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    assertThat(c.post("/api/auth/login", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    UUID id = jdbc.queryForObject("select id from users where email = ?", UUID.class, email);
    return new Account(c, id);
  }

  private static JsonNode ok(ApiClient.Result r) {
    assertThat(r.ok()).as(r.body()).isTrue();
    return r.json();
  }

  private Structures.Outcome fact(Account a, String slot, ObjectNode values, String sentence) {
    return structures.write(a.id(), new SlotWrite("professional." + slot, values, sentence, null, false),
        Actor.system());
  }

  private static LocalDate today() {
    return LocalDate.now(INDIA);
  }

  @Test
  void theWorkListsAreTheOwnersOwnAndCheckTheirFields() {
    Account a = signUp();
    assertThat(ok(a.api().get("/api/cato/status")).path("enabled").asBoolean()).isTrue();
    JsonNode job = ok(a.api().post("/api/cato/positions", Map.of("employer", "Acme Labs", "title", "Engineer",
        "startMonth", "2019-07", "skills", List.of("Java", "SQL", "Java"))));
    assertThat(job.path("startMonth").asText()).isEqualTo("2019-07-01");
    assertThat(job.path("skills")).hasSize(2);
    assertThat(job.path("source").asText()).isEqualTo("manual");
    String id = job.path("id").asText();
    assertThat(ok(a.api().patch("/api/cato/positions/" + id, Map.of("endMonth", "2022-03"))).path("endMonth").asText())
        .isEqualTo("2022-03-01");
    assertThat(a.api().patch("/api/cato/positions/" + id, Map.of("endMonth", "2018-01")).status())
        .as("an end before the start").isEqualTo(400);
    assertThat(a.api().post("/api/cato/positions", Map.of("employer", "No title")).status()).isEqualTo(400);
    assertThat(a.api().post("/api/cato/positions", Map.of("employer", "X", "title", "Y", "salary", 5)).status())
        .as("an unknown field").isEqualTo(400);
    assertThat(a.api().post("/api/cato/skills", Map.of("name", "Kotlin", "level", "strong", "top", true)).ok()).isTrue();
    assertThat(a.api().post("/api/cato/skills", Map.of("name", "  kotlin ")).status()).as("one skill per name").isEqualTo(400);
    assertThat(a.api().post("/api/cato/skills", Map.of("name", "Go", "level", "guru")).status()).isEqualTo(400);
    assertThat(ok(a.api().put("/api/cato/profile", Map.of("headline", "Backend engineer", "noticePeriodDays", 60)))
        .path("headline").asText()).isEqualTo("Backend engineer");
    assertThat(ok(a.api().put("/api/cato/profile", Map.of("location", "Chennai"))).path("headline").asText())
        .as("a profile change keeps the rest").isEqualTo("Backend engineer");
    assertThat(a.api().get("/api/cato/nothing").status()).isEqualTo(404);

    JsonNode home = ok(a.api().get("/api/cato/home"));
    assertThat(home.path("experienceMonths").asInt()).isEqualTo(33);
    assertThat(home.path("topSkills")).hasSize(1);
    assertThat(home.path("setup").path("steps").get(0).path("done").asBoolean()).isTrue();
    assertThat(ok(a.api().put("/api/cato/setup-marks", Map.of("hidden", true))).path("setup").path("hidden").asBoolean()).isTrue();

    Account other = signUp();
    assertThat(other.api().get("/api/cato/positions/" + id).status()).isEqualTo(404);
    assertThat(other.api().delete("/api/cato/positions/" + id).status()).isEqualTo(404);
    assertThat(ok(other.api().get("/api/cato/positions"))).isEmpty();
    assertThat(a.api().delete("/api/cato/positions/" + id).status()).isEqualTo(204);
  }

  @Test
  void c1AndC2ACertificateFromChatIsSavedOnceWithAChipAndAPointerAndUndoTakesItBack() {
    Account a = signUp();
    ObjectNode cert = Json.obj().put("name", "AWS Solutions Architect – Associate")
        .put("issuer", "Amazon Web Services").put("issuedOn", today().toString()).put("validYears", 3);
    var first = fact(a, "certification", cert, "The user passed AWS Solutions Architect – Associate today.");
    assertThat(first.result().status()).isEqualTo(SlotWriteResult.Status.SAVED);
    assertThat(first.chip().payload().path("agentName").asText()).isEqualTo("Cato");
    assertThat(first.chip().payload().path("screen").asText()).isEqualTo("/career?view=certifications");
    JsonNode rows = ok(a.api().get("/api/cato/certifications"));
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).path("expiresOn").asText()).isEqualTo(today().plusYears(3).toString());
    assertThat(rows.get(0).path("source").asText()).isEqualTo("chat");
    assertThat(jdbc.queryForObject("select count(*) from memories where user_id = ? and data->'structure'->>'agent' = 'professional'",
        Integer.class, a.id())).isEqualTo(1);

    // C2: the same sentence next week changes nothing.
    var again = fact(a, "certification", cert.deepCopy(), "The user passed AWS Solutions Architect – Associate.");
    assertThat(again.result().status()).isEqualTo(SlotWriteResult.Status.DUPLICATE);
    assertThat(ok(a.api().get("/api/cato/certifications"))).hasSize(1);

    assertThat(ok(a.api().post("/api/structures/undo", Map.of("token", first.token()))).path("undone").asBoolean()).isTrue();
    assertThat(ok(a.api().get("/api/cato/certifications"))).isEmpty();
    assertThat(signUp().api().post("/api/structures/undo", Map.of("token", first.token())).status())
        .as("only the owner can undo").isIn(400, 404);
  }

  @Test
  void c3ANewEmployerEndsTheOpenJobAndOneUndoPutsBothBack() {
    Account a = signUp();
    ok(a.api().post("/api/cato/positions", Map.of("employer", "Freshworks", "title", "Software Engineer",
        "startMonth", "2021-06")));
    YearMonth dec = YearMonth.of(today().getYear(), 12);
    var moved = fact(a, "position", Json.obj().put("employer", "Zoho Corporation Pvt. Ltd.")
        .put("title", "Senior Software Engineer").put("startMonth", dec.toString()), "The user moved to Zoho.");
    assertThat(moved.result().status()).isEqualTo(SlotWriteResult.Status.SAVED);
    assertThat(moved.result().summary()).contains("Zoho").contains("Freshworks ended " + "Nov " + dec.getYear());
    JsonNode jobs = ok(a.api().get("/api/cato/positions"));
    assertThat(jobs).hasSize(2);
    assertThat(jobs.get(0).path("employer").asText()).startsWith("Zoho");
    assertThat(jobs.get(0).path("endMonth").isNull()).isTrue();
    assertThat(jobs.get(1).path("endMonth").asText()).isEqualTo(dec.minusMonths(1).atDay(1).toString());

    ok(a.api().post("/api/structures/undo", Map.of("token", moved.token())));
    jobs = ok(a.api().get("/api/cato/positions"));
    assertThat(jobs).hasSize(1);
    assertThat(jobs.get(0).path("endMonth").isNull()).as("Freshworks is open again").isTrue();
  }

  @Test
  void c4APromotionIsAStepInsideTheJobAndEndsThePreviousTitle() {
    Account a = signUp();
    JsonNode zoho = ok(a.api().post("/api/cato/positions", Map.of("employer", "Zoho", "title", "Senior Engineer",
        "startMonth", "2023-01", "location", "Chennai")));
    var promoted = fact(a, "position", Json.obj().put("employer", "Zoho").put("title", "Lead Engineer")
        .put("startMonth", "2025-04"), "The user was promoted to Lead Engineer at Zoho in April 2025.");
    assertThat(promoted.result().status()).isEqualTo(SlotWriteResult.Status.SAVED);
    JsonNode jobs = ok(a.api().get("/api/cato/positions"));
    assertThat(jobs).hasSize(2);
    JsonNode lead = jobs.get(0);
    assertThat(lead.path("title").asText()).isEqualTo("Lead Engineer");
    assertThat(lead.path("parentPositionId").asText()).isEqualTo(zoho.path("id").asText());
    assertThat(lead.path("location").asText()).as("kept from the job").isEqualTo("Chennai");
    assertThat(jobs.get(1).path("endMonth").asText()).isEqualTo("2025-03-01");

    // The same promotion said again is the same row.
    var again = fact(a, "position", Json.obj().put("employer", "Zoho").put("title", "Lead Engineer")
        .put("startMonth", "2025-04"), "Promoted to Lead Engineer.");
    assertThat(again.result().status()).isEqualTo(SlotWriteResult.Status.DUPLICATE);
  }

  @Test
  void c5PayIsAFormNotASave() {
    Account a = signUp();
    JsonNode job = ok(a.api().post("/api/cato/positions", Map.of("employer", "Zoho", "title", "Engineer",
        "startMonth", "2024-01")));
    var pay = fact(a, "compensation", Json.obj().put("kind", "ctc").put("amount", 2400000), "The user's CTC is 24 LPA.");
    assertThat(pay.result().status()).isEqualTo(SlotWriteResult.Status.NEEDS_CONFIRM);
    JsonNode form = pay.result().form().payload();
    assertThat(pay.result().form().type()).isEqualTo("cato_form");
    assertThat(form.path("path").asText()).isEqualTo("compensation");
    assertThat(form.path("values").path("amount").decimalValue()).isEqualByComparingTo("2400000");
    assertThat(form.path("values").path("positionId").asText()).isEqualTo(job.path("id").asText());
    assertThat(ok(a.api().get("/api/cato/compensation"))).as("nothing saved yet").isEmpty();
    // The card's Save.
    ok(a.api().post("/api/cato/compensation", form.path("values")));
    assertThat(ok(a.api().get("/api/cato/compensation"))).hasSize(1);
  }

  @Test
  void c6TwoSkillsFromOneSentenceAndALevelChangeIsUndoable() {
    Account a = signUp();
    assertThat(fact(a, "skill", Json.obj().put("name", "React").put("level", "strong"), "React").result().status())
        .isEqualTo(SlotWriteResult.Status.SAVED);
    assertThat(fact(a, "skill", Json.obj().put("name", "Kotlin").put("level", "working"), "Kotlin").result().status())
        .isEqualTo(SlotWriteResult.Status.SAVED);
    var up = fact(a, "skill", Json.obj().put("name", "kotlin").put("level", "strong"), "The user knows Kotlin well.");
    assertThat(up.result().status()).isEqualTo(SlotWriteResult.Status.UPDATED);
    JsonNode skills = ok(a.api().get("/api/cato/skills"));
    assertThat(skills).hasSize(2);
    assertThat(skills.findValuesAsText("level")).containsOnly("strong");
    ok(a.api().post("/api/structures/undo", Map.of("token", up.token())));
    JsonNode kotlin = ok(a.api().get("/api/cato/skills")).findParents("name").stream()
        .filter(s -> s.path("name").asText().equals("Kotlin")).findFirst().orElseThrow();
    assertThat(kotlin.path("level").asText()).isEqualTo("working");
  }

  @Test
  void theUserChoosesPerKindWhetherChatFactsAreSavedOrAskedFirst() {
    Account a = signUp();
    JsonNode settings = ok(a.api().get("/api/cato/config"));
    JsonNode skill = settings.findParents("key").stream()
        .filter(s -> s.path("key").asText().equals("structures.confirm.professional.skill")).findFirst().orElseThrow();
    assertThat(skill.path("value").asText()).isEqualTo("auto");
    assertThat(settings.findParents("key").stream()
        .filter(s -> s.path("key").asText().equals("structures.confirm.professional.compensation"))
        .findFirst().orElseThrow().path("value").asText()).isEqualTo("ask");
    assertThat(a.api().put("/api/cato/config/structures.confirm.professional.skill", Map.of("value", "sometimes")).status())
        .isEqualTo(400);

    ok(a.api().put("/api/cato/config/structures.confirm.professional.skill", Map.of("value", "ask")));
    var asked = fact(a, "skill", Json.obj().put("name", "Rust"), "The user is learning Rust.");
    assertThat(asked.result().status()).isEqualTo(SlotWriteResult.Status.NEEDS_CONFIRM);
    assertThat(asked.result().form().payload().path("values").path("name").asText()).isEqualTo("Rust");
    assertThat(ok(a.api().get("/api/cato/skills"))).isEmpty();
    // A certificate still saves straight away; only skills were changed.
    assertThat(fact(a, "certification", Json.obj().put("name", "CKA"), "CKA").result().status())
        .isEqualTo(SlotWriteResult.Status.SAVED);

    ok(a.api().delete("/api/cato/config/structures.confirm.professional.skill"));
    assertThat(fact(a, "skill", Json.obj().put("name", "Rust"), "Rust").result().status())
        .isEqualTo(SlotWriteResult.Status.SAVED);
  }

  @Test
  void aFactAboutSomeoneElseOrABadValueStaysOutOfTheRecord() {
    Account a = signUp();
    ObjectNode colleague = Json.obj().put("employer", "Infosys").put("title", "Manager");
    colleague.putArray("_about").add("Arun");
    assertThat(fact(a, "position", colleague, "Arun joined Infosys.").result().status())
        .isEqualTo(SlotWriteResult.Status.REJECTED);
    assertThat(fact(a, "skill", Json.obj().put("name", "Go").put("level", "guru"), "Go").result().status())
        .isEqualTo(SlotWriteResult.Status.REJECTED);
    assertThat(ok(a.api().get("/api/cato/positions"))).isEmpty();
    assertThat(ok(a.api().get("/api/structures")).findValuesAsText("agentKey")).contains("professional");
  }
}
