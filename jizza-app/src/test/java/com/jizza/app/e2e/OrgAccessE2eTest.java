package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.security.mfa.TotpService;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Organization Blueprints, Phase 1 acceptance through the API: effective access for the people of
 * Acme Soft, the account role as the ceiling, an Admin with no seat, and a Super Admin who is not a
 * member reaching nothing.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class OrgAccessE2eTest extends E2eSupport {

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TotpService totp;
  @Autowired @Qualifier("requestMappingHandlerMapping") private RequestMappingHandlerMapping mappings;

  private String superAdminEmail;

  @AfterEach
  void demote() {
    if (superAdminEmail != null) jdbc.update("update users set platform_role = 'none' where email = ?", superAdminEmail);
  }

  private static Set<String> permissions(JsonNode access) {
    Set<String> out = new HashSet<>();
    access.path("permissions").forEach(p -> out.add(p.asText()));
    return out;
  }

  private static JsonNode grant(JsonNode access, String permission) {
    for (JsonNode g : access.path("grants")) if (g.path("permission").asText().equals(permission)) return g;
    return null;
  }

  @Test
  void effectiveAccessFollowsPositionsScopesAndTheAccountRole() {
    AcmeApi acme = new AcmeApi(port).build();
    ApiClient vikram = acme.join("Vikram Shah", "USER", "Engineering/Engineering Head");
    ApiClient meera = acme.join("Meera Joshi", "USER", "Backend squad/Senior Software Engineer");
    ApiClient rahul = acme.join("Rahul Singh", "USER", "Frontend squad/Software Engineer");
    ApiClient nikhil = acme.join("Nikhil Verma", "ADMIN", null);
    ApiClient lakshmi = acme.join("Lakshmi Pillai", "ADMIN", "HR/HR Head");

    // The Owner holds every Blueprints permission at scope org without a position.
    JsonNode anita = acme.anita.get("/api/organization/access/me").json();
    assertThat(permissions(anita)).containsExactlyInAnyOrderElementsOf(Permissions.ORG);
    assertThat(grant(anita, "job_view_scope").path("scope").asText()).isEqualTo("ORG");
    assertThat(grant(anita, "job_view_scope").path("source").asText()).isEqualTo("OWNER");

    // Vikram: the eight grants of an Engineering Head, over his unit and below.
    JsonNode v = vikram.get("/api/organization/access/me").json();
    assertThat(permissions(v)).containsExactlyInAnyOrder("org_tree_view", "blueprint_view", "blueprint_design",
        "blueprint_publish", "job_post", "job_view_scope", "job_manage_scope", "org_insights_view");
    assertThat(grant(v, "job_view_scope").path("scope").asText()).isEqualTo("SUBTREE");
    assertThat(grant(v, "job_view_scope").path("positionName").asText()).isEqualTo("Engineering Head");
    assertThat(grant(v, "job_view_scope").path("unitName").asText()).isEqualTo("Engineering");
    assertThat(v.path("seats").get(0).path("title").asText()).isEqualTo("Engineering Head");

    // Meera (a Senior Software Engineer) sees the jobs of her own unit; Rahul only stages on his own seat.
    assertThat(grant(meera.get("/api/organization/access/me").json(), "job_view_scope").path("scope").asText())
        .isEqualTo("UNIT");
    JsonNode r = rahul.get("/api/organization/access/me").json();
    assertThat(grant(r, "job_view_scope").path("scope").asText()).isEqualTo("SEAT");
    assertThat(permissions(r)).doesNotContain("job_manage_scope", "blueprint_design");

    // An Admin with no seat holds the structure permissions and nothing about jobs.
    JsonNode n = nikhil.get("/api/organization/access/me").json();
    assertThat(permissions(n)).containsExactlyInAnyOrderElementsOf(Permissions.ORG_ADMIN_STRUCTURE);
    assertThat(n.path("seats")).isEmpty();
    assertThat(n.path("role").asText()).isEqualTo("ADMIN");

    // The HR Head's seat power takes effect because she is an account Admin.
    JsonNode l = lakshmi.get("/api/organization/access/me").json();
    assertThat(permissions(l)).contains("org_seats_manage", "job_post").doesNotContain("job_view_scope");
    boolean fromPosition = false;
    for (JsonNode g : l.path("grants")) {
      if (g.path("permission").asText().equals("org_seats_manage") && g.path("source").asText().equals("POSITION")) {
        fromPosition = true;
        assertThat(g.path("scope").asText()).isEqualTo("ORG");
      }
    }
    assertThat(fromPosition).isTrue();
    assertThat(l.path("blocked")).isEmpty();
  }

  @Test
  void aPositionNeverGivesMoreThanTheAccountRoleAllowsAndSaysWhy() {
    AcmeApi acme = new AcmeApi(port).build();
    ApiClient karan = acme.join("Karan Mehta", "USER", "Product management/Product Manager");
    Map<String, Object> unit = Map.of("parentId", acme.units.get("Acme Soft"), "kind", "TEAM", "name", "Support");
    assertThat(karan.post("/api/organization/units", unit).status()).isEqualTo(403);

    // Anita gives the Product Manager position the power to change the tree, and to manage seats.
    String position = acme.positions.get("Product Manager");
    var updated = acme.anita.put("/api/organization/positions/" + position, Map.of("grants", List.of(
        Map.of("permission", "org_tree_view"), Map.of("permission", "blueprint_view"),
        Map.of("permission", "org_tree_manage"), Map.of("permission", "org_seats_manage", "scope", "org"))));
    assertThat(updated.ok()).as(updated.body()).isTrue();
    assertThat(updated.json().path("grants")).hasSize(4);

    JsonNode access = karan.get("/api/organization/access/me").json();
    assertThat(permissions(access)).containsExactlyInAnyOrder("org_tree_view", "blueprint_view");
    Set<String> blocked = new HashSet<>();
    for (JsonNode b : access.path("blocked")) {
      blocked.add(b.path("permission").asText());
      assertThat(b.path("positionName").asText()).isEqualTo("Product Manager");
      assertThat(b.path("reason").asText()).contains("user").contains("does not allow");
    }
    assertThat(blocked).containsExactlyInAnyOrder("org_tree_manage", "org_seats_manage");
    // Still cannot add a unit or a seat, and still sees the chart.
    assertThat(karan.post("/api/organization/units", unit).status()).isEqualTo(403);
    assertThat(karan.post("/api/organization/seats", Map.of("unitId", acme.units.get("HR"),
        "positionId", acme.positions.get("HR Head"), "title", "X")).status()).isEqualTo(403);
    assertThat(karan.get("/api/organization/tree").ok()).isTrue();
    assertThat(karan.put("/api/organization/positions/" + position, Map.of("name", "Boss")).status()).isEqualTo(403);

    // "Check a person" is for the people who manage positions: Anita sees the reason, Karan is refused.
    JsonNode checked = acme.anita.get("/api/organization/access/" + acme.userIds.get("Karan Mehta")).json();
    assertThat(checked.path("blocked")).hasSize(2);
    assertThat(karan.get("/api/organization/access/" + acme.userIds.get("Karan Mehta")).status()).isEqualTo(403);
    assertThat(acme.anita.get("/api/organization/access/" + UUID.randomUUID()).status()).isEqualTo(404);
    // Someone from another organization is not a member here.
    ApiClient other = acme.signUp("other-" + UUID.randomUUID() + "@jizza.local",
        Map.of("accountType", "ORGANIZATION", "organizationName", "Other Co"));
    assertThat(other.post("/api/organization/settings/enable", Map.of()).ok()).isTrue();
    assertThat(other.get("/api/organization/access/" + acme.userIds.get("Karan Mehta")).status()).isEqualTo(404);

    // An Admin who holds it (the structure powers need no position) can change the tree.
    ApiClient nikhil = acme.join("Nikhil Verma", "ADMIN", null);
    assertThat(nikhil.post("/api/organization/units", unit).status()).isEqualTo(201);
  }

  @Test
  void grantsAreCheckedWhenAPositionIsSaved() {
    AcmeApi acme = new AcmeApi(port).build();
    String level = acme.levels.get("5");
    Map<String, Object> base = Map.of("name", "Checker", "levelId", level);
    java.util.function.Function<Object, Integer> save = grants -> {
      Map<String, Object> body = new java.util.HashMap<>(base);
      body.put("grants", grants);
      return acme.anita.post("/api/organization/positions", body).status();
    };
    assertThat(save.apply(List.of(Map.of("permission", "connector_view")))).as("not a Blueprints permission").isEqualTo(400);
    assertThat(save.apply(List.of(Map.of("permission", "job_manage_scope")))).as("needs job_view_scope").isEqualTo(400);
    assertThat(save.apply(List.of(Map.of("permission", "org_tree_view", "scope", "galaxy")))).as("bad scope").isEqualTo(400);
    assertThat(save.apply(List.of(Map.of("permission", "org_tree_view"), Map.of("permission", "org_tree_view"))))
        .as("granted twice").isEqualTo(400);
    assertThat(save.apply("not a list")).isEqualTo(400);
    assertThat(save.apply(List.of(Map.of("scope", "org")))).isEqualTo(400);
    var good = acme.anita.post("/api/organization/positions", Map.of("name", "Checker", "levelId", level,
        "grants", List.of(Map.of("permission", "org_tree_view"), Map.of("permission", "job_view_scope", "scope", "subtree"))));
    assertThat(good.status()).as(good.body()).isEqualTo(201);
    assertThat(good.json().path("grants").get(1).path("scope").asText()).isEqualTo("subtree");
  }

  @Test
  void aSuperAdminWhoIsNotAMemberGets404OnEveryBlueprintsRoute() {
    AcmeApi acme = new AcmeApi(port).build();
    acme.join("Meera Joshi", "USER", "Backend squad/Senior Software Engineer");
    superAdminEmail = "sa-" + UUID.randomUUID() + "@jizza.local";
    ApiClient sa = acme.superAdmin(jdbc, totp, superAdminEmail);
    // The Super Admin may act in any account; that must still reach nothing of an organization.
    var entered = sa.post("/api/me/active-workspace", Map.of("workspaceId", acme.workspace.toString()));
    assertThat(entered.ok()).as(entered.body()).isTrue();
    acme.stepUp(sa);

    List<String> reached = new ArrayList<>();
    int tried = 0;
    for (var entry : mappings.getHandlerMethods().entrySet()) {
      if (!entry.getValue().getBeanType().getPackageName().contains("rest.organization")) continue;
      for (String pattern : entry.getKey().getPatternValues()) {
        if (pattern.equals("/api/organization/blueprints-status")) continue; // answers organization:false, below
        if (pattern.equals("/api/me/org-work") || pattern.equals("/api/me/org-work/status")) continue; // the caller's own work, empty, below
        if (pattern.equals("/api/me/org-memory")) continue; // the caller's own accounts only, checked below
        String path = pattern.replaceAll("\\{[^/]+}", UUID.randomUUID().toString());
        var methods = entry.getKey().getMethodsCondition().getMethods();
        for (RequestMethod method : methods.isEmpty() ? Set.of(RequestMethod.GET) : methods) {
          tried++;
          var result = sa.send(method.name(), path, method == RequestMethod.GET ? null : Map.of());
          if (result.status() != 404) reached.add(method + " " + pattern + " -> " + result.status());
        }
      }
    }
    assertThat(tried).as("Blueprints routes swept").isGreaterThan(20);
    assertThat(reached).as("routes that did not answer 404 to a Super Admin").isEmpty();
    assertThat(sa.get("/api/me/org-work").json().path("open").asInt()).as("no work of their own in Acme").isZero();
    assertThat(sa.get("/api/me/org-work").json().path("groups")).isEmpty();
    assertThat(sa.get("/api/me/org-memory").body()).as("not a member of Acme").doesNotContain(acme.workspace.toString());
    var status = sa.get("/api/organization/blueprints-status");
    assertThat(status.json().path("organization").asBoolean()).as("Blueprints is not on for them here").isFalse();
    // And the real ids in Acme answer the same, and nothing changed.
    assertThat(sa.put("/api/organization/units/" + acme.units.get("HR"), Map.of("name", "Hacked")).status()).isEqualTo(404);
    assertThat(sa.post("/api/organization/seats/" + acme.seats.get("HR/HR Head") + "/vacate", Map.of()).status()).isEqualTo(404);
    assertThat(sa.get("/api/organization/access/" + acme.userIds.get("Meera Joshi")).status()).isEqualTo(404);
    assertThat(acme.anita.get("/api/organization/tree").json().toString()).doesNotContain("Hacked");
  }
}
