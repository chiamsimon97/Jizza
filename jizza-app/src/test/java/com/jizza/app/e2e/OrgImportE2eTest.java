package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Organization Blueprints, Phase 4 part 2 through the API (spec 5.12, review C-16): importing people only
 * fills planned names; a second import changes nothing; bad rows are reported; an invitation goes out
 * only when "Invite everyone planned" is asked for, and then only once per seat.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class OrgImportE2eTest extends OrgJobsSupport {

  private static final String HEADER = "unit_path,unit_kind,seat_title,position,reports_to_email,holder_name,holder_email\n";

  @Autowired private JdbcTemplate jdbc;

  private long count(String table, UUID ws, String where) {
    return jdbc.queryForObject("select count(*) from " + table + " where workspace_id = ? " + where, Long.class, ws);
  }

  private JsonNode run(ApiClient by, String csv, boolean apply, int status) {
    var r = by.post("/api/organization/import", Map.of("csv", csv, "apply", apply));
    assertThat(r.status()).as(r.body()).isEqualTo(status);
    return r.json();
  }

  @Test
  void importingFillsPlannedNamesOnlyAndASecondImportChangesNothing() {
    AcmeApi org = new AcmeApi(port).build();
    ApiClient owner = org.anita;
    UUID ws = org.workspace;
    String a = "asha-" + UUID.randomUUID() + "@acme.test";
    String b = "ben-" + UUID.randomUUID() + "@acme.test";
    String c = "cy-" + UUID.randomUUID() + "@acme.test";
    String csv = HEADER
        + "Acme Soft / Marketing,department,Marketing head,Team Head,," + "Asha Rao," + a + "\n"
        + "Marketing / Social team,team,Social executive,Software Engineer," + a + ",Ben Roy," + b + "\n"
        + "Engineering / Backend squad,,Developer,Software Engineer,,Cy Das," + c + "\n"
        + "Engineering,,Needs a name,Wizard,,,\n"
        + "Engineering,,Bad address,Software Engineer,,Dee,nope\n";
    long units = count("org_unit", ws, "");
    long seats = count("org_seat", ws, "");

    JsonNode preview = run(owner, csv, false, 200);
    assertThat(preview.path("applied").asBoolean()).isFalse();
    assertThat(preview.path("unitsToCreate").asInt()).isEqualTo(2);
    assertThat(preview.path("seatsToCreate").asInt()).isEqualTo(3);
    assertThat(preview.path("errors")).hasSize(2);
    assertThat(count("org_unit", ws, "")).as("a preview writes nothing").isEqualTo(units);
    assertThat(count("org_seat", ws, "")).isEqualTo(seats);

    JsonNode applied = run(owner, csv, true, 200);
    assertThat(applied.path("applied").asBoolean()).isTrue();
    assertThat(count("org_unit", ws, "")).isEqualTo(units + 2);
    assertThat(count("org_seat", ws, "")).isEqualTo(seats + 3);
    assertThat(count("org_seat", ws, "and holder_user_id is null and planned_holder_email is not null")).isEqualTo(3);
    assertThat(count("workspace_invitations", ws, "")).as("an import sends nothing").isZero();
    assertThat(jdbc.queryForObject("select count(*) from org_seat where workspace_id = ? and title = 'Social executive' "
        + "and reports_to_seat_id = (select id from org_seat where workspace_id = ? and title = 'Marketing head')",
        Long.class, ws, ws)).isEqualTo(1);

    JsonNode again = run(owner, csv, true, 200);
    assertThat(again.path("unitsToCreate").asInt()).isZero();
    assertThat(again.path("seatsToCreate").asInt()).isZero();
    assertThat(again.path("seatsToFill").asInt()).isZero();
    assertThat(again.path("unchanged").asInt()).isEqualTo(3);
    assertThat(count("org_unit", ws, "")).isEqualTo(units + 2);
    assertThat(count("org_seat", ws, "")).isEqualTo(seats + 3);
    assertThat(count("workspace_invitations", ws, "")).as("nor does the second").isZero();
  }

  @Test
  void aFileOverTheRowLimitIsRefusedWithAProblemNotAServerError() {
    AcmeApi org = new AcmeApi(port).build();
    StringBuilder sb = new StringBuilder(HEADER);
    for (int i = 0; i < 1001; i++) sb.append("Engineering,,S").append(i).append(",Software Engineer,,,\n");
    assertThat(run(org.anita, sb.toString(), true, 400).path("detail").asText()).contains("1000");
    assertThat(run(org.anita, "", false, 400)).isNotNull();
    assertThat(run(org.anita, "a,b\n1,2\n", false, 400)).isNotNull();
  }

  @Test
  void invitePlannedSendsOnceForEverySeatAndShowsProgress() throws Exception {
    AcmeApi org = new AcmeApi(port).build();
    ApiClient owner = org.anita;
    UUID ws = org.workspace;
    String a = "asha-" + UUID.randomUUID() + "@acme.test";
    String b = "ben-" + UUID.randomUUID() + "@acme.test";
    run(owner, HEADER + "Engineering,,Dev one,Software Engineer,,Asha," + a + "\n"
        + "Engineering,,Dev two,Software Engineer,,Ben," + b + "\n", true, 200);
    assertThat(count("workspace_invitations", ws, "")).isZero();

    assertThat(owner.post("/api/organization/import/invite-planned", Map.of()).status()).as("needs a fresh password check").isEqualTo(403);
    org.stepUp(owner);
    var started = owner.post("/api/organization/import/invite-planned", Map.of());
    assertThat(started.status()).as(started.body()).isEqualTo(202);
    JsonNode progress = started.json();
    for (int i = 0; i < 100 && !progress.path("state").asText().equals("done"); i++) {
      Thread.sleep(100);
      progress = owner.get("/api/organization/import/invite-planned").json();
    }
    assertThat(progress.path("state").asText()).isEqualTo("done");
    assertThat(progress.path("total").asInt()).isEqualTo(2);
    assertThat(progress.path("sent").asInt()).isEqualTo(2);
    assertThat(count("workspace_invitations", ws, "")).isEqualTo(2);
    assertThat(count("workspace_invitations", ws, "and seat_id is not null")).isEqualTo(2);

    var again = owner.post("/api/organization/import/invite-planned", Map.of());
    assertThat(again.status()).isEqualTo(202);
    assertThat(again.json().path("total").asInt()).as("nobody is left to ask").isZero();
    assertThat(count("workspace_invitations", ws, "")).isEqualTo(2);
  }

  @Test
  void onlyThoseWhoManageSeatsMayImportOrInvite() {
    AcmeApi org = new AcmeApi(port).build();
    ApiClient member = org.join("Sanjay Iyer", "USER", "Delivery/Delivery Manager");
    assertThat(member.post("/api/organization/import", Map.of("csv", HEADER, "apply", false)).status()).isEqualTo(403);
    assertThat(member.post("/api/organization/import/invite-planned", Map.of()).status()).isIn(401, 403);
    assertThat(member.get("/api/organization/import/invite-planned").status()).isEqualTo(403);
    ApiClient stranger = new AcmeApi(port).build().anita;
    assertThat(stranger.get("/api/organization/import/invite-planned").json().path("state").asText())
        .as("another account's progress is its own").isEqualTo("none");
  }
}
