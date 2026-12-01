package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.platform.usecase.organization.BlueprintRepeatUseCase;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Organization Blueprints, Phase 4 part 1 through the API (Fixture F and G5): the two template packs install
 * into an empty account with the right counts and no invitation or holiday; into an account that already has
 * a tree they only add positions and draft blueprints; each pack is refused in the other plan's account;
 * a repeat posts itself from a seat on the account's working days.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class OrgTemplatesE2eTest extends OrgJobsSupport {

  private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

  @Autowired private JdbcTemplate jdbc;
  @Autowired private BlueprintRepeatUseCase repeats;

  private static Instant ist(String local) {
    return LocalDateTime.parse(local).atZone(IST).toInstant();
  }

  private long count(String table, UUID ws, String where) {
    return jdbc.queryForObject("select count(*) from " + table + " where workspace_id = ? " + where, Long.class, ws);
  }

  private JsonNode install(ApiClient by, String key, String mode, int status) {
    var r = by.post("/api/organization/templates/" + key + "/install", mode == null ? Map.of() : Map.of("mode", mode));
    assertThat(r.status()).as(r.body()).isEqualTo(status);
    return r.json();
  }

  private ApiClient family(UUID[] workspace, String[] ownerEmail) {
    AcmeApi helper = new AcmeApi(port);
    String email = "fam-" + UUID.randomUUID() + "@jizza.local";
    ApiClient owner = helper.signUp(email, Map.of());
    helper.stepUp(owner);
    var created = owner.post("/api/workspaces/families", Map.of("name", "Our Family"));
    assertThat(created.ok()).as(created.body()).isTrue();
    workspace[0] = UUID.fromString(created.json().path("id").asText());
    ownerEmail[0] = email;
    var entered = owner.post("/api/me/active-workspace", Map.of("workspaceId", workspace[0].toString()));
    assertThat(entered.ok()).as(entered.body()).isTrue();
    return owner;
  }

  private void everyStageNamesSomeone(ApiClient by, UUID ws) {
    for (JsonNode b : by.get("/api/organization/blueprints").json()) {
      String id = b.path("id").asText();
      if (!b.path("canStart").asBoolean()) continue;
      var run = by.post("/api/organization/blueprints/" + id + "/dry-run", Map.of());
      assertThat(run.status()).as(b.path("name").asText() + ": " + run.body()).isEqualTo(200);
      for (JsonNode s : run.json().path("steps")) {
        String kind = s.path("kind").asText();
        if (kind.equals("stage") || kind.equals("gate")) {
          assertThat(s.path("assignee").asText()).as(b.path("name").asText() + " / " + s.path("name").asText()).isNotBlank();
        }
      }
    }
  }

  @Test
  void theItFirmPackBuildsTheWholeFirmEmptyWithNoInvitationAndNoHoliday() {
    AcmeApi org = new AcmeApi(port);
    ApiClient owner = org.anita;
    UUID ws = org.workspace;

    var listing = owner.get("/api/organization/templates");
    assertThat(listing.status()).as(listing.body()).isEqualTo(200);
    assertThat(listing.json().path("packs").findValuesAsText("key")).containsExactlyInAnyOrder("it-firm", "family");
    for (JsonNode p : listing.json().path("packs")) {
      assertThat(p.path("fitsThisAccount").asBoolean()).as(p.path("key").asText()).isEqualTo(p.path("key").asText().equals("it-firm"));
    }
    assertThat(install(owner, "family", "empty", 409).path("detail").asText()).contains("Family");
    assertThat(install(owner, "nope", "empty", 404)).isNotNull();
    assertThat(install(owner, "it-firm", "sideways", 400)).isNotNull();

    JsonNode report = install(owner, "it-firm", "empty", 201);
    assertThat(report.path("invitationsSent").asInt()).isZero();
    assertThat(report.path("holidaysAdded").asInt()).isZero();
    assertThat(report.path("created").path("blueprints").asInt()).isEqualTo(7);
    assertThat(report.path("created").path("published").asInt()).as(report.toString()).isEqualTo(7);

    assertThat(count("org_unit", ws, "and status = 'active'")).as("units, the company included").isEqualTo(15);
    assertThat(count("org_level", ws, "")).isEqualTo(5);
    assertThat(count("org_position", ws, "and status = 'active'")).isEqualTo(21);
    assertThat(count("org_seat", ws, "and status = 'active' and holder_user_id is null")).as("every seat is vacant").isEqualTo(23);
    assertThat(count("org_blueprint", ws, "and kind = 'company'")).isEqualTo(6);
    assertThat(count("org_blueprint", ws, "and kind = 'team'")).isEqualTo(1);
    assertThat(count("org_blueprint", ws, "and kind <> 'adhoc' and status = 'published'")).isEqualTo(7);
    assertThat(count("org_holiday", ws, "")).isZero();
    assertThat(count("org_template_install", ws, "")).isEqualTo(1);
    assertThat(jdbc.queryForObject("select count(*) from org_blueprint where workspace_id = ? and kind <> 'adhoc' and template_origin is null", Long.class, ws)).isZero();
    assertThat(count("org_job", ws, "")).as("no job is posted by an install").isZero();
    assertThat(jdbc.queryForObject("select count(*) from workspace_invitations where workspace_id = ?", Long.class, ws))
        .as("no invitation is sent").isZero();

    assertThat(install(owner, "it-firm", "empty", 409).path("detail").asText()).contains("merge");
    everyStageNamesSomeone(owner, ws);
  }

  @Test
  void mergingIntoAFirmThatHasATreeAddsPositionsAndDraftsOnlyAndNeverMovesAUnit() {
    AcmeApi org = new AcmeApi(port);
    ApiClient owner = org.anita;
    UUID ws = org.workspace;
    assertThat(owner.post("/api/organization/settings/enable", Map.of()).ok()).isTrue();
    JsonNode tree = owner.get("/api/organization/tree").json();
    String root = tree.path("units").get(0).path("id").asText();
    var delivery = owner.post("/api/organization/units", Map.of("parentId", root, "kind", "DEPARTMENT", "name", "Delivery"));
    assertThat(delivery.status()).as(delivery.body()).isEqualTo(201);
    long unitsBefore = count("org_unit", ws, "");

    assertThat(install(owner, "it-firm", "empty", 409).path("detail").asText()).contains("merge");
    JsonNode first = install(owner, "it-firm", "merge", 201);
    assertThat(count("org_unit", ws, "")).as("a merge creates and moves no unit").isEqualTo(unitsBefore);
    assertThat(count("org_seat", ws, "")).as("and adds no seat").isZero();
    assertThat(count("org_position", ws, "and status = 'active'")).isEqualTo(21);
    assertThat(count("org_blueprint", ws, "and kind <> 'adhoc'")).isEqualTo(7);
    assertThat(count("org_blueprint", ws, "and kind <> 'adhoc' and status = 'published'")).as("merged blueprints are drafts").isZero();
    assertThat(first.path("created").path("drafts").asInt()).isEqualTo(7);
    assertThat(first.path("chooseUnit").size()).as("a stage whose unit is missing waits for a choice: " + first).isPositive();
    assertThat(first.path("chooseUnit").findValuesAsText("choose")).doesNotContain("Delivery");

    // A draft with a missing unit cannot be published.
    String blocked = null;
    for (JsonNode b : owner.get("/api/organization/blueprints").json()) {
      if ("adhoc".equals(b.path("kind").asText())) continue;
      var published = owner.post("/api/organization/blueprints/" + b.path("id").asText() + "/publish", Map.of());
      if (!published.ok()) {
        blocked = b.path("name").asText();
        assertThat(published.status()).isIn(400, 409, 422);
      }
    }
    assertThat(blocked).as("at least one merged blueprint is blocked by a missing unit").isNotNull();

    JsonNode again = install(owner, "it-firm", "merge", 201);
    assertThat(count("org_position", ws, "and status = 'active'")).as("a second merge adds nothing").isEqualTo(21);
    assertThat(count("org_blueprint", ws, "and kind <> 'adhoc'")).isEqualTo(7);
    assertThat(again.path("created").path("blueprints").asInt()).isZero();
    assertThat(again.path("skipped").size()).isPositive();
  }

  @Test
  void theFamilyPackFitsAFamilyAndTheFirmPackIsRefusedThere() {
    UUID[] ws = new UUID[1];
    String[] email = new String[1];
    ApiClient owner = family(ws, email);
    assertThat(owner.post("/api/organization/settings/enable", Map.of()).ok()).isTrue();
    assertThat(install(owner, "it-firm", "empty", 409).path("detail").asText()).contains("Organization");

    JsonNode report = install(owner, "family", "empty", 201);
    assertThat(report.path("invitationsSent").asInt()).isZero();
    assertThat(count("org_unit", ws[0], "and status = 'active'")).isEqualTo(4);
    assertThat(count("org_level", ws[0], "")).isEqualTo(3);
    assertThat(count("org_position", ws[0], "and status = 'active'")).isEqualTo(3);
    assertThat(count("org_seat", ws[0], "and status = 'active'")).isEqualTo(4);
    assertThat(count("org_blueprint", ws[0], "and kind <> 'adhoc' and status = 'published'")).isEqualTo(4);
    assertThat(count("org_holiday", ws[0], "")).isZero();
    JsonNode calendar = owner.get("/api/organization/settings").json().path("calendar");
    assertThat(calendar.path("days").size()).isEqualTo(7);
    assertThat(calendar.path("start").asText()).isEqualTo("07:00");
    assertThat(calendar.path("end").asText()).isEqualTo("22:00");
    everyStageNamesSomeone(owner, ws[0]);
  }

  @Test
  void aMonthlyBillRepeatPostsItselfFromTheParentSeatAndIsDueByItsDate() {
    UUID[] ws = new UUID[1];
    String[] email = new String[1];
    ApiClient owner = family(ws, email);
    install(owner, "family", "empty", 201);

    String bills = jdbc.queryForObject("select id::text from org_blueprint where workspace_id = ? and name = 'Monthly bills'", String.class, ws[0]);
    var suggested = owner.get("/api/organization/blueprints/" + bills + "/repeats");
    assertThat(suggested.status()).as(suggested.body()).isEqualTo(200);
    assertThat(suggested.json().size()).as("the pack suggests one repeat").isEqualTo(1);
    assertThat(suggested.json().get(0).path("on").asBoolean()).as("and it is installed off").isFalse();

    // The Pay stage names the account Owner while no Parent is seated.
    var dry = owner.post("/api/organization/blueprints/" + bills + "/dry-run", Map.of());
    assertThat(dry.status()).as(dry.body()).isEqualTo(200);
    JsonNode pay = null;
    for (JsonNode s : dry.json().path("steps")) if (s.path("name").asText().equals("Pay")) pay = s;
    assertThat(pay).isNotNull();
    assertThat(pay.path("assignee").asText()).as("the Owner, since no Parent is seated: " + pay).isNotBlank();

    String seat = jdbc.queryForObject("select id::text from org_seat where workspace_id = ? and title = 'Parent' order by sort limit 1", String.class, ws[0]);
    String userId = jdbc.queryForObject("select id::text from users where email = ?", String.class, email[0]);
    var seated = owner.post("/api/organization/seats/" + seat + "/assign", Map.of("userId", userId, "displayName", "Anil Parent"));
    assertThat(seated.ok()).as(seated.body()).isTrue();

    Map<String, Object> body = Map.of("title", "Electricity bill", "fromSeatId", seat,
        "schedule", Map.of("every", "monthly", "day", 1),
        "startValues", Map.of("bill", "Electricity", "due_date", Map.of("daysAfterPosting", 9)));
    var created = owner.post("/api/organization/blueprints/" + bills + "/repeats", body);
    assertThat(created.status()).as(created.body()).isEqualTo(201);
    String repeat = created.json().path("id").asText();
    assertThat(created.json().path("on").asBoolean()).isTrue();
    assertThat(Instant.parse(created.json().path("nextAt").asText())).as("the next working moment on a 1st").isAfter(Instant.now());

    assertThat(repeats.tick(ist("2020-01-01T08:00"), ws[0])).as("not due yet").isZero();
    jdbc.update("update org_blueprint_repeat set next_at = ? where id = ?::uuid", java.sql.Timestamp.from(ist("2026-12-01T07:00")), repeat);
    assertThat(repeats.tick(ist("2026-12-01T06:59"), ws[0])).as("one minute early").isZero();
    assertThat(repeats.tick(ist("2026-12-01T07:00"), ws[0])).isEqualTo(1);
    assertThat(repeats.tick(ist("2026-12-01T07:01"), ws[0])).as("once").isZero();

    JsonNode jobs = owner.get("/api/organization/jobs?status=all").json();
    JsonNode posted = null;
    for (JsonNode j : jobs.path("items")) if (j.path("title").asText().equals("Electricity bill")) posted = j;
    assertThat(posted).as(jobs.toString()).isNotNull();
    assertThat(posted.path("number").asText()).startsWith("FAM-");
    JsonNode full = job(owner, posted.path("id").asText());
    assertThat(full.path("startValues").path("bill").asText()).isEqualTo("Electricity");
    assertThat(full.path("startValues").path("due_date").asText()).isEqualTo("2026-12-10");
    assertThat(Instant.parse(stage(full, "pay").path("dueAt").asText())).as("due on the 10th at closing time").isEqualTo(ist("2026-12-10T22:00"));

    var after = owner.get("/api/organization/blueprints/" + bills + "/repeats").json();
    JsonNode mine = null;
    for (JsonNode r : after) if (r.path("id").asText().equals(repeat)) mine = r;
    assertThat(Instant.parse(mine.path("nextAt").asText())).isEqualTo(ist("2027-01-01T07:00"));

    // The versions list says how many jobs run on the published version (to people who may edit the blueprint).
    JsonNode versions = owner.get("/api/organization/blueprints/" + bills + "/versions").json();
    assertThat(versions.get(0).path("runningJobs").asInt()).as(versions.toString()).isEqualTo(1);

    // A vacant seat skips the repeat and moves it on without posting.
    assertThat(owner.post("/api/organization/seats/" + seat + "/vacate", Map.of()).ok()).isTrue();
    jdbc.update("update org_blueprint_repeat set next_at = ? where id = ?::uuid", java.sql.Timestamp.from(ist("2027-01-01T07:00")), repeat);
    assertThat(repeats.tick(ist("2027-01-01T07:00"), ws[0])).isZero();
    assertThat(jdbc.queryForObject("select next_at from org_blueprint_repeat where id = ?::uuid", java.sql.Timestamp.class, repeat).toInstant())
        .isEqualTo(ist("2027-02-01T07:00"));

    // Bad schedules are 400, not 500; and a stranger sees nothing.
    assertThat(owner.post("/api/organization/blueprints/" + bills + "/repeats", Map.of("title", "x", "fromSeatId", seat,
        "schedule", Map.of("every", "hourly"))).status()).isEqualTo(400);
    assertThat(owner.post("/api/organization/blueprints/" + bills + "/repeats", Map.of("title", "x", "fromSeatId", seat,
        "schedule", Map.of("every", "monthly", "day", 40))).status()).isEqualTo(400);
    ApiClient stranger = new AcmeApi(port).anita;
    assertThat(stranger.get("/api/organization/blueprints/" + bills + "/repeats").status()).isEqualTo(404);
    assertThat(stranger.post("/api/organization/blueprints/" + bills + "/repeats", body).status()).isEqualTo(404);
    assertThat(stranger.delete("/api/organization/blueprints/" + bills + "/repeats/" + repeat).status()).isEqualTo(404);
    assertThat(owner.delete("/api/organization/blueprints/" + bills + "/repeats/" + repeat).status()).isEqualTo(204);
    assertThat(owner.get("/api/organization/blueprints/" + bills + "/repeats").json().findValuesAsText("id")).doesNotContain(repeat);
  }
}
