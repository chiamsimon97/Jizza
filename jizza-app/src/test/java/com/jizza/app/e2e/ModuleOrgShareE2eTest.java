package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Module Builder decision D3: a member builds a page on their own account; sharing it with the
 * organization waits for the Owner or an Admin, and only then do other members see it. Members
 * see only the fields the page shows.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ModuleOrgShareE2eTest extends OrgJobsSupport {

  @Autowired private AgentDirectory agents;

  @BeforeAll
  void setUp() {
    acme = new AcmeApi(port).build().staff();
  }

  private UUID jizzaOf(String name) {
    return agents.orchestrator(UUID.fromString(acme.userIds.get(name))).id();
  }

  private static JsonNode ok(ApiClient.Result r) {
    assertThat(r.ok()).as(r.body()).isTrue();
    return r.json();
  }

  @Test
  void sharingAPageWithTheOrganizationNeedsAnAdminsYes() {
    ApiClient priya = who("Priya Nair");
    ApiClient karan = who("Karan Mehta");
    ApiClient admin = who("Lakshmi Pillai");

    String typeId = ok(priya.post("/api/record-types", Map.of("agentId", jizzaOf("Priya Nair").toString(),
        "name", "Release", "fields", List.of(Map.of("name", "title", "kind", "text"),
            Map.of("name", "owner", "kind", "text"), Map.of("name", "budget", "kind", "money")))))
        .path("id").asText();
    ok(priya.post("/api/record-types/" + typeId + "/rows", Map.of("title", "R1", "owner", "Priya", "budget", 90000)));

    JsonNode m = ok(priya.post("/api/modules", Map.of("agentId", jizzaOf("Priya Nair").toString(),
        "name", "Releases", "firstPage", "Releases", "definition", Map.of("components", List.of(
            Map.of("id", "rel", "kind", "table", "variant", "compact", "title", "Releases",
                "source", Map.of("kind", "records", "recordTypeId", typeId),
                "fields", List.of(Map.of("field", "title"), Map.of("field", "owner"))))))));
    String moduleId = m.path("id").asText();
    String base = "/api/modules/" + moduleId + "/pages/releases";
    ok(priya.post(base + "/publish", Map.of()));

    // Not shared yet: Karan can't see it.
    assertThat(karan.get(base).status()).isEqualTo(404);

    JsonNode asked = ok(priya.post("/api/modules/" + moduleId + "/org",
        Map.of("orgId", acme.workspace.toString(), "note", "For the delivery team")));
    assertThat(asked.path("orgStatus").asText()).isEqualTo("pending");
    assertThat(karan.get(base).status()).as("waiting for approval").isEqualTo(404);
    assertThat(ok(karan.get("/api/modules")).path("shared").toString()).doesNotContain(moduleId);

    // A plain member can't approve; an Admin sees the request and approves it.
    assertThat(ok(karan.get("/api/modules/org-reviews"))).isEmpty();
    assertThat(karan.post("/api/modules/org-reviews/" + moduleId, Map.of("approve", true)).status())
        .isIn(403, 404);
    JsonNode reviews = ok(admin.get("/api/modules/org-reviews"));
    assertThat(reviews).hasSize(1);
    assertThat(reviews.get(0).path("note").asText()).isEqualTo("For the delivery team");
    ok(admin.post("/api/modules/org-reviews/" + moduleId, Map.of("approve", true, "note", "Looks good")));

    assertThat(ok(karan.get("/api/modules")).path("shared").toString()).contains(moduleId);
    JsonNode page = ok(karan.get(base));
    assertThat(page.path("canEdit").asBoolean()).isFalse();
    assertThat(page.path("draft").isNull() || page.path("draft").isMissingNode()).as("members see no draft").isTrue();
    JsonNode data = ok(karan.post(base + "/data", Map.of("componentId", "rel")));
    assertThat(data.path("rows")).hasSize(1);
    assertThat(data.path("rows").get(0).has("budget")).as("not shown, not sent").isFalse();
    assertThat(karan.post(base + "/data", Map.of("componentId", "rel", "draft", true)).status()).isEqualTo(404);
    assertThat(karan.patch(base, Map.of("title", "Mine now")).status()).isIn(403, 404);

    // Taking it back hides it again.
    ok(priya.delete("/api/modules/" + moduleId + "/org"));
    assertThat(karan.get(base).status()).isEqualTo(404);
  }

  @Test
  void anAdminsOwnShareNeedsNoSecondYes() {
    ApiClient admin = who("Joseph Thomas");
    JsonNode m = ok(admin.post("/api/modules", Map.of("agentId", jizzaOf("Joseph Thomas").toString(),
        "name", "IT notes", "firstPage", "Notes", "definition", Map.of("components", List.of(
            Map.of("id", "t", "kind", "text", "variant", "plain", "title", "Hello"))))));
    JsonNode asked = ok(admin.post("/api/modules/" + m.path("id").asText() + "/org",
        Map.of("orgId", acme.workspace.toString())));
    assertThat(asked.path("orgStatus").asText()).isEqualTo("approved");
  }
}
