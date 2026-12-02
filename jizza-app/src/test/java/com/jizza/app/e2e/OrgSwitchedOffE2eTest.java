package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * With {@code jizza.org-blueprints.enabled} off, no Blueprints route exists: every one answers 404
 * like any unknown path, even to the Owner of an organization, while the routes that were already
 * under /api/organization keep working.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class OrgSwitchedOffE2eTest extends E2eSupport {

  @DynamicPropertySource
  static void off(DynamicPropertyRegistry registry) {
    registry.add("e2e.org-blueprints-enabled", () -> "false");
  }

  @LocalServerPort private int port;
  @Autowired private org.springframework.context.ApplicationContext context;
  @Autowired @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping mappings;

  @Test
  void theClockJobDoesNotExistWhileTheSwitchIsOff() {
    assertThat(context.getBeansOfType(com.jizza.platform.api.jobs.OrgClockJob.class)).isEmpty();
  }

  @Test
  void everyBlueprintsRouteAnswers404AndTheOldOrganizationRoutesStillExist() {
    ApiClient owner = new ApiClient(port);
    owner.prime();
    String email = "org-off-" + UUID.randomUUID() + "@jizza.local";
    assertThat(owner.post("/api/auth/register", Map.of("email", email, "password", AcmeApi.PASSWORD,
        "accountType", "ORGANIZATION", "organizationName", "Switched Off Co")).ok()).isTrue();
    assertThat(owner.post("/api/auth/login", Map.of("email", email, "password", AcmeApi.PASSWORD)).ok()).isTrue();

    for (String path : new String[] {"/api/organization/blueprints-status", "/api/organization/tree",
        "/api/organization/settings", "/api/organization/levels", "/api/organization/positions"}) {
      assertThat(owner.get(path).status()).as(path).isEqualTo(404);
    }
    assertThat(owner.post("/api/organization/settings/enable", Map.of()).status()).isEqualTo(404);
    assertThat(owner.get("/api/organization/templates").status()).isEqualTo(404);
    assertThat(owner.post("/api/organization/import", Map.of("csv", "unit_path,seat_title,position\n", "apply", false)).status()).isEqualTo(404);
    assertThat(owner.get("/api/organization/import/invite-planned").status()).isEqualTo(404);
    assertThat(owner.post("/api/organization/import/invite-planned", Map.of()).status()).isEqualTo(404);
    assertThat(owner.post("/api/organization/templates/it-firm/install", Map.of()).status()).isEqualTo(404);
    assertThat(owner.get("/api/organization/blueprints/" + UUID.randomUUID() + "/repeats").status()).isEqualTo(404);
    assertThat(owner.post("/api/organization/units", Map.of()).status()).isEqualTo(404);
    assertThat(owner.post("/api/organization/seats", Map.of()).status()).isEqualTo(404);
    assertThat(owner.get("/api/me/org-memory").status()).isEqualTo(404);
    assertThat(owner.post("/api/me/org-memory/" + UUID.randomUUID() + "/forget", Map.of()).status()).isEqualTo(404);
    assertThat(owner.get("/api/organization/units/" + UUID.randomUUID() + "/notes").status()).isEqualTo(404);
    assertThat(owner.post("/api/organization/units/" + UUID.randomUUID() + "/notes", Map.of("body", "x")).status()).isEqualTo(404);
    assertThat(owner.post("/api/me/org-work/" + UUID.randomUUID() + "/jobs", Map.of()).status()).isEqualTo(404);
    assertThat(owner.post("/api/organization/jobs/" + UUID.randomUUID() + "/to-blueprint", Map.of()).status()).isEqualTo(404);
    assertThat(owner.post("/api/organization/jobs/" + UUID.randomUUID() + "/stages/" + UUID.randomUUID() + "/pass-on", Map.of()).status()).isEqualTo(404);
    assertThat(owner.get("/api/organization/panel").status()).isEqualTo(404);
    assertThat(owner.get("/api/organization/insights").status()).isEqualTo(404);
    assertThat(owner.post("/api/organization/blueprints/" + UUID.randomUUID() + "/replay", Map.of()).status()).isEqualTo(404);
    assertThat(owner.get("/api/organization/listing").status()).as("the public listing is unaffected").isNotEqualTo(404);
    assertThat(owner.get("/api/organization/agent-templates").status()).isNotEqualTo(404);

    // No handler of this work is registered at all.
    for (var e : mappings.getHandlerMethods().entrySet()) {
      assertThat(e.getValue().getBeanType().getPackageName())
          .as("%s is registered with Blueprints off", e.getKey())
          .doesNotContain("rest.organization");
      assertThat(e.getKey().getPatternValues()).noneMatch(p -> p.startsWith("/api/me/org-work")
          || p.startsWith("/api/me/org-memory") || p.equals("/api/organization/tree"));
    }
  }
}
