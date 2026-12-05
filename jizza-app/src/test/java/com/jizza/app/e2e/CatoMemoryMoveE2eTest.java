package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.llm.LlmResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Agent Structures in the memory review (spec 3.8, fixture S9): a loose fact that fits Cato's
 * record becomes a "move" suggestion, the first switch-on pass sorts what the user already had,
 * and approving moves the fact into the record and leaves a pointer in its place.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class CatoMemoryMoveE2eTest extends E2eSupport {

  @LocalServerPort private int port;
  @Autowired private E2eSupport.ScriptedLlmClient model;
  @Autowired private JdbcTemplate jdbc;

  private ApiClient api;

  @BeforeEach
  void signUp() {
    model.reset();
    api = new ApiClient(port);
    api.prime();
    String email = "cato-move-" + UUID.randomUUID() + "@jizza.local";
    assertThat(api.post("/api/auth/register", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    assertThat(api.post("/api/auth/login", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
  }

  private static JsonNode ok(ApiClient.Result r) {
    assertThat(r.ok()).as(r.body()).isTrue();
    return r.json();
  }

  private static final String MOVE_KOTLIN = """
      {"proposals":[{"kind":"move","facts":["f1"],"slot":"professional.skill",
        "values":{"name":"Kotlin","skillGroup":"language","note":"Used for about 4 years"},
        "reason":"It is one of your work skills."}]}""";

  @Test
  void s9ALooseFactIsSuggestedOnceAndApprovingMovesItIntoTheRecord() {
    JsonNode fact = ok(api.post("/api/memory", Map.of("category", "PROFESSIONAL",
        "content", "Chiam has used Kotlin for 4 years"))).path("memory");
    String factId = fact.path("id").asText();
    // The nightly-style review and the first switch-on pass both see the fact; it is suggested once.
    model.script(LlmResponse.text(MOVE_KOTLIN), LlmResponse.text(MOVE_KOTLIN));

    ok(api.post("/api/memory/review/run", Map.of()));
    assertThat(model.everythingTheModelSaw()).contains("record_slots").contains("professional.skill");
    JsonNode open = ok(api.get("/api/memory/review/proposals"));
    assertThat(open).hasSize(1);
    JsonNode move = open.get(0);
    assertThat(move.path("kind").asText()).isEqualTo("move");
    assertThat(move.path("summary").asText()).isEqualTo("Move to Cato · Skills: “Chiam has used Kotlin for 4 years”");
    UUID user = jdbc.queryForObject("select user_id from memories where id = ?", UUID.class,
        UUID.fromString(factId));
    assertThat(jdbc.queryForObject("select count(*) from structure_backfill where user_id = ? and agent_key = 'professional'",
        Integer.class, user)).isEqualTo(1);
    assertThat(ok(api.get("/api/cato/skills"))).as("nothing moves before the user says so").isEmpty();

    JsonNode done = ok(api.post("/api/memory/review/proposals/" + move.path("id").asText() + "/approve", Map.of()));
    assertThat(done.path("status").asText()).isEqualTo("approved");
    assertThat(done.path("resultRef").asText()).startsWith("structure:cato_skill:");

    JsonNode skills = ok(api.get("/api/cato/skills"));
    assertThat(skills).hasSize(1);
    assertThat(skills.get(0).path("name").asText()).isEqualTo("Kotlin");
    assertThat(skills.get(0).path("note").asText()).isEqualTo("Used for about 4 years");

    assertThat(ok(api.get("/api/memory/" + factId)).path("memory").path("status").asText()).isEqualToIgnoringCase("retired");
    Integer pointers = jdbc.queryForObject("""
        select count(*) from memories where user_id = ? and status = 'active'
          and data -> 'structure' ->> 'slot' = 'professional.skill'""", Integer.class, user);
    assertThat(pointers).as("the fact became a pointer to the row").isEqualTo(1);

    // The first switch-on pass is remembered, so it never runs again for Cato.
    assertThat(jdbc.queryForObject("select suggestions from structure_backfill where user_id = ? and agent_key = 'professional'",
        Integer.class, user)).as("its one suggestion was the review's own, so it added none").isZero();
  }

  @Test
  void aMoveIntoASlotOrFieldTheReviewWasNotOfferedIsDropped() {
    ok(api.post("/api/memory", Map.of("category", "PROFESSIONAL", "content", "Works at Zoho as a backend engineer")));
    model.script(LlmResponse.text("""
        {"proposals":[
          {"kind":"move","facts":["f1"],"slot":"professional.salary_secret","values":{"name":"x"}},
          {"kind":"move","facts":["f1"],"slot":"professional.skill","values":{"name":"Java","password":"hunter2"}},
          {"kind":"move","facts":["f9"],"slot":"professional.skill","values":{"name":"Java"}}]}"""),
        LlmResponse.text("{\"proposals\":[]}"));
    ok(api.post("/api/memory/review/run", Map.of()));
    assertThat(ok(api.get("/api/memory/review/proposals"))).isEmpty();
  }
}
