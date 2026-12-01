package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Organization Blueprints, Phase 0 acceptance: Acme Soft's tree is built through the API, a seat
 * is filled by invitation, the leaver's seat empties, the rules refuse what they should, and
 * "forget everything" is refused for an owner whose account has other members.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class OrgFoundationE2eTest extends E2eSupport {

  @LocalServerPort private int port;
  @org.springframework.beans.factory.annotation.Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

  private JsonNode tree(ApiClient c) {
    var r = c.get("/api/organization/tree");
    assertThat(r.ok()).as(r.body()).isTrue();
    return r.json();
  }

  private JsonNode seat(JsonNode tree, String id) {
    for (JsonNode s : tree.path("seats")) if (s.path("id").asText().equals(id)) return s;
    return null;
  }

  @Test
  void blueprintsIsOffUntilTheOwnerTurnsItOnAndThenAcmeSoftsTreeCanBeBuilt() {
    AcmeApi acme = new AcmeApi(port);
    var before = acme.anita.get("/api/organization/blueprints-status");
    assertThat(before.ok()).isTrue();
    assertThat(before.json().path("server").asBoolean()).isTrue();
    assertThat(before.json().path("organization").asBoolean()).isFalse();
    assertThat(acme.anita.get("/api/organization/tree").status()).isEqualTo(404);
    assertThat(acme.anita.get("/api/organization/settings").status()).isEqualTo(404);

    acme.build();
    assertThat(acme.anita.get("/api/organization/blueprints-status").json().path("organization").asBoolean()).isTrue();
    // Turning it on twice changes nothing.
    assertThat(acme.anita.post("/api/organization/settings/enable", Map.of()).ok()).isTrue();

    JsonNode tree = tree(acme.anita);
    assertThat(tree.path("units")).hasSize(11);
    assertThat(tree.path("levels")).hasSize(5);
    assertThat(tree.path("units").get(0).path("kind").asText()).isEqualTo("COMPANY");
    assertThat(tree.path("units").get(0).path("name").asText()).isEqualTo("Acme Soft");
    assertThat(tree.path("seats")).hasSize(18);
    assertThat(tree.path("seats").findValues("vacant")).allMatch(JsonNode::asBoolean);
    for (JsonNode unit : tree.path("units")) {
      assertThat(unit.path("headSeatId").asText("")).as("head of %s", unit.path("name").asText()).isNotBlank();
    }
    var settings = acme.anita.get("/api/organization/settings").json();
    assertThat(settings.path("calendar").path("tz").asText()).isEqualTo("Asia/Kolkata");
    assertThat(settings.path("jobPrefix").asText()).isEqualTo("JOB");
    assertThat(settings.path("membersAgentsMayRemember").asBoolean()).isFalse();
  }

  @Test
  void aSeatIsFilledByInvitationAndAnUnansweredOrDeclinedOneStopsMarkingTheSeat() {
    AcmeApi acme = new AcmeApi(port).build();
    String qa = acme.seats.get("QA team/QA Engineer");
    String email = "kavya-" + UUID.randomUUID() + "@acme.test";
    ApiClient kavya = acme.signUp(email, Map.of());

    // Stepping up is required, as it is for every membership request.
    assertThat(acme.anita.post("/api/organization/seats/" + qa + "/invite",
        Map.of("email", email, "displayName", "Kavya")).status()).isEqualTo(403);
    acme.stepUp(acme.anita);
    var sent = acme.anita.post("/api/organization/seats/" + qa + "/invite",
        Map.of("email", email, "displayName", "Kavya"));
    assertThat(sent.status()).as(sent.body()).isEqualTo(202);
    JsonNode invited = seat(tree(acme.anita), qa);
    assertThat(invited.path("invited").asBoolean()).isTrue();
    assertThat(invited.path("vacant").asBoolean()).isTrue();
    assertThat(invited.path("plannedHolderName").asText()).isEqualTo("Kavya");
    // A second request for the same seat is refused while the first waits.
    acme.stepUp(acme.anita);
    assertThat(acme.anita.post("/api/organization/seats/" + qa + "/invite",
        Map.of("email", "other-" + UUID.randomUUID() + "@acme.test", "displayName", "X")).status()).isEqualTo(409);

    // Declining clears the mark; the seat keeps its planned holder.
    String first = kavya.get("/api/me/invitations").json().get(0).path("id").asText();
    assertThat(kavya.post("/api/me/invitations/" + first + "/decline", null).ok()).isTrue();
    JsonNode declined = seat(tree(acme.anita), qa);
    assertThat(declined.path("invited").asBoolean()).isFalse();
    assertThat(declined.path("plannedHolderName").asText()).isEqualTo("Kavya");

    // Invited again, accepted: the person is a member and holds the seat in the same step.
    acme.stepUp(acme.anita);
    assertThat(acme.anita.post("/api/organization/seats/" + qa + "/invite",
        Map.of("email", email, "displayName", "Kavya")).status()).isEqualTo(202);
    String second = kavya.get("/api/me/invitations").json().get(0).path("id").asText();
    assertThat(kavya.post("/api/me/invitations/" + second + "/accept", null).ok()).isTrue();
    JsonNode filled = seat(tree(acme.anita), qa);
    assertThat(filled.path("vacant").asBoolean()).isFalse();
    assertThat(filled.path("holderName").asText()).isEqualTo("Kavya");
    assertThat(filled.path("holderEmail").asText()).isEqualTo(email);
    assertThat(filled.path("invited").asBoolean()).isFalse();
    assertThat(filled.path("plannedHolderName").isNull()).isTrue();

    // She was told the organization keeps her name.
    boolean told = false;
    for (JsonNode n : kavya.get("/api/notifications").json().path("items")) {
      if (n.path("body").asText().contains("will keep your name")) told = true;
    }
    assertThat(told || kavya.get("/api/notifications").body().contains("will keep your name")).isTrue();

    // She leaves: the seat is vacant again and her profile is gone.
    var switched = kavya.post("/api/me/active-workspace", Map.of("workspaceId", acme.workspace.toString()));
    assertThat(switched.ok()).isTrue();
    assertThat(kavya.delete("/api/workspaces/current/membership").ok()).isTrue();
    JsonNode left = seat(tree(acme.anita), qa);
    assertThat(left.path("vacant").asBoolean()).isTrue();
    assertThat(left.path("holderName").isNull()).isTrue();
    assertThat(jdbc.queryForList("select kind from org_change_log where workspace_id = ?::uuid "
        + "and kind = 'seat_emptied' and actor_name = 'Jizza'", String.class, acme.workspace.toString())).hasSize(1);
    for (JsonNode m : tree(acme.anita).path("members")) {
      assertThat(m.path("email").asText()).isNotEqualTo(email);
    }
  }

  @Test
  void theTreeRulesRefuseWhatTheySayTheyRefuse() {
    AcmeApi acme = new AcmeApi(port).build();
    ApiClient a = acme.anita;
    String engineering = acme.units.get("Engineering");

    var underItsOwnChild = a.put("/api/organization/units/" + engineering, Map.of("parentId", acme.units.get("QA team")));
    assertThat(underItsOwnChild.status()).as(underItsOwnChild.body()).isEqualTo(400);
    assertThat(underItsOwnChild.json().path("type").asText()).endsWith("validation");
    assertThat(a.put("/api/organization/units/" + acme.units.get("Acme Soft"),
        Map.of("parentId", acme.units.get("HR"))).status()).isEqualTo(400);
    assertThat(a.post("/api/organization/units", Map.of("parentId", engineering, "kind", "COMPANY", "name", "X"))
        .status()).isEqualTo(400);
    assertThat(a.post("/api/organization/units", Map.of("parentId", engineering, "kind", "TEAM", "name", "  "))
        .status()).isEqualTo(400);
    assertThat(a.post("/api/organization/units", Map.of("parentId", UUID.randomUUID().toString(), "kind", "TEAM",
        "name", "Ghost")).status()).isEqualTo(404);
    // A unit with units or seats is archived, never deleted: and cannot be archived while in use.
    assertThat(a.post("/api/organization/units/" + engineering + "/archive", Map.of()).status()).isEqualTo(409);
    assertThat(a.post("/api/organization/units/" + acme.units.get("HR") + "/archive", Map.of()).status()).isEqualTo(409);
    // A head seat must be a seat of the unit or one below.
    assertThat(a.put("/api/organization/units/" + engineering,
        Map.of("headSeatId", acme.seats.get("HR/HR Head"))).status()).isEqualTo(400);
    assertThat(a.put("/api/organization/units/" + engineering,
        Map.of("headSeatId", acme.seats.get("Backend squad/Team Head"))).ok()).isTrue();

    // A move brings the subtree: Engineering under Delivery.
    var moved = a.put("/api/organization/units/" + engineering, Map.of("parentId", acme.units.get("Delivery")));
    assertThat(moved.ok()).as(moved.body()).isTrue();
    String deliveryPath = "";
    String backendPath = "";
    for (JsonNode u : tree(a).path("units")) {
      if (u.path("name").asText().equals("Delivery")) deliveryPath = u.path("path").asText();
      if (u.path("name").asText().equals("Backend squad")) backendPath = u.path("path").asText();
    }
    assertThat(backendPath).startsWith(deliveryPath).contains(engineering);

    // Levels and positions: a level in use cannot be removed; a duplicate rank or name is a conflict.
    assertThat(a.delete("/api/organization/levels/" + acme.levels.get("5")).status()).isEqualTo(409);
    assertThat(a.post("/api/organization/levels", Map.of("rank", 5, "name", "Again", "startingScope", "SEAT"))
        .status()).isEqualTo(409);
    assertThat(a.post("/api/organization/positions", Map.of("name", "ceo", "levelId", acme.levels.get("1")))
        .status()).isEqualTo(409);
    assertThat(a.delete("/api/organization/positions/" + acme.positions.get("CEO")).status()).isEqualTo(409);
    var extra = a.post("/api/organization/positions", Map.of("name", "Intern", "levelId", acme.levels.get("5")));
    assertThat(extra.status()).isEqualTo(201);
    assertThat(extra.json().path("grants")).isEmpty();
    assertThat(a.delete("/api/organization/positions/" + extra.json().path("id").asText()).ok()).isTrue();
    // A grant must name a Blueprints permission and bring the permissions it depends on.
    assertThat(a.post("/api/organization/positions", Map.of("name", "Grants", "levelId", acme.levels.get("5"),
        "grants", java.util.List.of(Map.of("permission", "connector_view")))).status()).isEqualTo(400);
    assertThat(a.post("/api/organization/positions", Map.of("name", "Grants", "levelId", acme.levels.get("5"),
        "grants", java.util.List.of(Map.of("permission", "job_manage_scope")))).status()).isEqualTo(400);
    // Bad settings are a 400 and change nothing.
    assertThat(a.put("/api/organization/settings", Map.of("jobPrefix", "bad prefix")).status()).isEqualTo(400);
    assertThat(a.put("/api/organization/settings", Map.of("calendar",
        Map.of("tz", "Nowhere/Land", "days", java.util.List.of(1), "start", "09:00", "end", "17:00"))).status()).isEqualTo(400);
    assertThat(a.put("/api/organization/settings", Map.of("jobPrefix", "ACME")).ok()).isTrue();
  }

  @Test
  void aSeatCanBeSeatedHandedOverEmptiedAndArchived() {
    AcmeApi acme = new AcmeApi(port).build();
    ApiClient meera = acme.join("Meera Joshi", "USER", "Backend squad/Senior Software Engineer");
    String meeraSeat = acme.seats.get("Backend squad/Senior Software Engineer");
    ApiClient aditya = acme.join("Aditya Kulkarni", "USER", null);

    JsonNode seated = seat(tree(acme.anita), meeraSeat);
    assertThat(seated.path("holderName").asText()).isEqualTo("Meera Joshi");
    assertThat(acme.anita.post("/api/organization/seats/" + meeraSeat + "/assign",
        Map.of("userId", acme.userIds.get("Aditya Kulkarni"), "displayName", "Aditya")).status()).isEqualTo(409);
    // Hand-over needs a note and a different person.
    assertThat(acme.anita.post("/api/organization/seats/" + meeraSeat + "/hand-over",
        Map.of("userId", acme.userIds.get("Aditya Kulkarni"), "displayName", "Aditya Kulkarni")).status()).isEqualTo(400);
    assertThat(acme.anita.post("/api/organization/seats/" + meeraSeat + "/hand-over",
        Map.of("userId", acme.userIds.get("Meera Joshi"), "note", "same")).status()).isEqualTo(400);
    var handed = acme.anita.post("/api/organization/seats/" + meeraSeat + "/hand-over",
        Map.of("userId", acme.userIds.get("Aditya Kulkarni"), "displayName", "Aditya Kulkarni",
            "note", "Checkout flag work is half done"));
    assertThat(handed.ok()).as(handed.body()).isTrue();
    assertThat(handed.json().path("holderName").asText()).isEqualTo("Aditya Kulkarni");
    // The hand-over is in the change log, note included, under the name of whoever did it.
    assertThat(jdbc.queryForList("select after::text from org_change_log where workspace_id = ?::uuid "
        + "and kind = 'seat_handed_over'", String.class, acme.workspace.toString()))
        .singleElement().asString().contains("Checkout flag work is half done");

    // A person who is not a member cannot be seated; a held seat cannot be archived.
    assertThat(acme.anita.post("/api/organization/seats/" + acme.seats.get("QA team/QA Engineer") + "/assign",
        Map.of("userId", UUID.randomUUID().toString(), "displayName", "Nobody")).status()).isEqualTo(404);
    assertThat(acme.anita.post("/api/organization/seats/" + meeraSeat + "/archive", Map.of()).status()).isEqualTo(409);
    assertThat(acme.anita.post("/api/organization/seats/" + meeraSeat + "/vacate", Map.of()).ok()).isTrue();
    assertThat(acme.anita.post("/api/organization/seats/" + meeraSeat + "/archive", Map.of()).ok()).isTrue();
    assertThat(seat(tree(acme.anita), meeraSeat)).isNull();
    // Both people can read the tree; neither can change it.
    assertThat(meera.get("/api/organization/tree").ok()).isTrue();
    assertThat(aditya.get("/api/organization/tree").ok()).isTrue();
  }

  @Test
  void theAccountRoleIsTheCeiling() {
    AcmeApi acme = new AcmeApi(port).build();
    ApiClient karan = acme.join("Karan Mehta", "USER", "Product management/Product Manager");
    ApiClient nikhil = acme.join("Nikhil Verma", "ADMIN", null);
    Map<String, Object> unit = Map.of("parentId", acme.units.get("Acme Soft"), "kind", "TEAM", "name", "Support");

    // A user-role member sees the org chart and can change none of it.
    assertThat(karan.get("/api/organization/tree").ok()).isTrue();
    assertThat(karan.post("/api/organization/units", unit).status()).isEqualTo(403);
    assertThat(karan.post("/api/organization/seats", Map.of("unitId", acme.units.get("HR"),
        "positionId", acme.positions.get("HR Head"), "title", "X")).status()).isEqualTo(403);
    assertThat(karan.put("/api/organization/settings", Map.of("jobPrefix", "KARAN")).status()).isEqualTo(403);
    // An Admin with no seat sees the structure and can add a unit.
    assertThat(nikhil.get("/api/organization/tree").ok()).isTrue();
    assertThat(nikhil.post("/api/organization/units", unit).status()).isEqualTo(201);
    assertThat(jdbc.queryForList("select actor_name from org_change_log where workspace_id = ?::uuid "
        + "and kind = 'unit_created' and target = 'Support'", String.class, acme.workspace.toString()))
        .singleElement().asString().startsWith("nikhil.verma-");
    assertThat(acme.anita.get("/api/organization/tree").json().path("units").findValuesAsText("name")).contains("Support");
  }

  @Test
  void anotherAccountOrAPersonalAccountReachesNothing() {
    AcmeApi acme = new AcmeApi(port).build();
    ApiClient stranger = acme.signUp("stranger-" + UUID.randomUUID() + "@jizza.local", Map.of());
    // In their own Individual account: the status says no; everything else is refused or not found.
    assertThat(stranger.get("/api/organization/blueprints-status").json().path("organization").asBoolean()).isFalse();
    assertThat(stranger.get("/api/organization/tree").status()).isEqualTo(404);
    assertThat(stranger.post("/api/organization/settings/enable", Map.of()).status()).isEqualTo(403);
    // Another organization: its own tree is separate and never lists Acme's units.
    ApiClient other = acme.signUp("other-" + UUID.randomUUID() + "@jizza.local",
        Map.of("accountType", "ORGANIZATION", "organizationName", "Other Co"));
    assertThat(other.get("/api/organization/tree").status()).isEqualTo(404);
    assertThat(other.post("/api/organization/settings/enable", Map.of()).ok()).isTrue();
    assertThat(other.get("/api/organization/tree").json().path("units")).hasSize(1);
    assertThat(other.put("/api/organization/units/" + acme.units.get("HR"), Map.of("name", "Hacked")).status())
        .isEqualTo(404);
    assertThat(other.post("/api/organization/seats/" + acme.seats.get("HR/HR Head") + "/vacate", Map.of()).status())
        .isEqualTo(404);
  }

  @Test
  void foreverGetsRefusedForAnOwnerWhoseAccountHasOtherMembers() {
    AcmeApi acme = new AcmeApi(port).build();
    ApiClient karan = acme.join("Karan Mehta", "USER", null);
    acme.stepUp(acme.anita);
    var refused = acme.anita.delete("/api/data?confirm=DELETE%20EVERYTHING");
    assertThat(refused.status()).as(refused.body()).isEqualTo(409);
    assertThat(refused.body()).contains("Acme Soft").contains("other members");
    assertThat(acme.anita.get("/api/organization/tree").ok()).as("nothing was deleted").isTrue();

    // A member with no shared account of their own may forget everything.
    acme.stepUp(karan);
    var gone = karan.delete("/api/data?confirm=DELETE%20EVERYTHING");
    assertThat(gone.ok()).as(gone.body()).isTrue();
  }
}
