package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.memory.Actor;
import com.jizza.engine.api.structure.SlotWrite;
import com.jizza.engine.api.structure.SlotWriteResult;
import com.jizza.engine.api.structure.Structures;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.jobs.CatoPay;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Cato's Work record, Phase 3 (spec 4.4, 5.3, 5.5, fixtures C11-C13): applications with their
 * rounds, the people behind a referral, CV versions built only from the record, interview prep,
 * documents, and offers that Kai never reads as pay.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class CatoJobSearchE2eTest extends E2eSupport {

  @LocalServerPort private int port;
  @Autowired private Structures structures;
  @Autowired private CatoPay pay;
  @Autowired private JdbcTemplate jdbc;

  private record Account(ApiClient api, UUID id) {}

  private Account signUp() {
    ApiClient c = new ApiClient(port);
    c.prime();
    String email = "cato-jobs-" + UUID.randomUUID() + "@jizza.local";
    assertThat(c.post("/api/auth/register", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    assertThat(c.post("/api/auth/login", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    return new Account(c, jdbc.queryForObject("select id from users where email = ?", UUID.class, email));
  }

  private static JsonNode ok(ApiClient.Result r) {
    assertThat(r.ok()).as(r.body()).isTrue();
    return r.json();
  }

  private SlotWriteResult write(Account a, String slot, JsonNode values) {
    return structures.write(a.id(), new SlotWrite("professional." + slot, (com.fasterxml.jackson.databind.node.ObjectNode) values,
        slot, null, false), Actor.system()).result();
  }

  @Test
  void c11AReferralCreatesTheApplicationAndLinksTheReferrer() {
    Account a = signUp();
    var r = write(a, "application", Json.obj().put("company", "Freshworks").put("role", "SDE-3")
        .put("stage", "applied").put("referrerName", "Arun"));
    assertThat(r.status()).isEqualTo(SlotWriteResult.Status.SAVED);

    JsonNode apps = ok(a.api().get("/api/cato/applications"));
    assertThat(apps).hasSize(1);
    JsonNode app = apps.get(0);
    assertThat(app.path("stage").asText()).isEqualTo("applied");
    assertThat(app.path("channel").asText()).isEqualTo("referral");
    assertThat(app.path("appliedOn").isNull()).isFalse();
    JsonNode people = ok(a.api().get("/api/cato/contacts"));
    assertThat(people).hasSize(1);
    assertThat(people.get(0).path("name").asText()).isEqualTo("Arun");
    assertThat(people.get(0).path("relation").asText()).isEqualTo("referrer");
    assertThat(app.path("referrerContactId").asText()).isEqualTo(people.get(0).path("id").asText());
    JsonNode events = ok(a.api().get("/api/cato/application-events"));
    assertThat(events).hasSize(1);
    assertThat(events.get(0).path("kind").asText()).isEqualTo("stage_change");

    // Saying it again changes nothing; a round at that company lands on the same application.
    assertThat(write(a, "application", Json.obj().put("company", "freshworks").put("role", "SDE-3")
        .put("stage", "applied")).status()).isEqualTo(SlotWriteResult.Status.DUPLICATE);
    assertThat(write(a, "application_event", Json.obj().put("company", "Freshworks").put("kind", "interview")
        .put("roundName", "System design")).status()).isEqualTo(SlotWriteResult.Status.SAVED);
    assertThat(ok(a.api().get("/api/cato/application-events"))).hasSize(2);
    assertThat(ok(a.api().get("/api/cato/contacts"))).as("Arun is not added twice").hasSize(1);
    assertThat(write(a, "application", Json.obj().put("company", "Zoho").put("role", "SDE-2").put("referrerName", "Arun"))
        .status()).isEqualTo(SlotWriteResult.Status.SAVED);
    assertThat(ok(a.api().get("/api/cato/contacts"))).hasSize(1);

    // Moving the application on leaves an update, and prep lists Arun.
    ok(a.api().patch("/api/cato/applications/" + app.path("id").asText(), Map.of("stage", "interviewing")));
    JsonNode prep = ok(a.api().get("/api/cato/applications/" + app.path("id").asText() + "/prep"));
    assertThat(prep.path("people").get(0).path("name").asText()).isEqualTo("Arun");
    assertThat(prep.path("rounds").toString()).contains("System design").contains("interviewing");
  }

  @Test
  void c12ACvUsesOnlyTheRecordAndListsWhatItDoesNotBack() {
    Account a = signUp();
    ok(a.api().put("/api/cato/profile", Map.of("headline", "Backend engineer", "summary", "Builds payment systems.")));
    ok(a.api().post("/api/cato/positions", Map.of("employer", "Acme", "title", "Senior Engineer", "startMonth", "2021-04",
        "bullets", List.of("Led the billing rewrite in Kotlin", "Ran the on-call rota", "Moved reports to PostgreSQL"),
        "skills", List.of("Kotlin", "PostgreSQL"))));
    ok(a.api().post("/api/cato/projects", Map.of("name", "Ledger service", "role", "Lead", "outcome", "Cut month-end close to a day",
        "skills", List.of("Kafka"))));
    ok(a.api().post("/api/cato/achievements", Map.of("title", "Cut build time from 20 to 8 minutes", "metricText", "60% faster")));
    ok(a.api().post("/api/cato/certifications", Map.of("name", "AWS Solutions Architect", "issuer", "Amazon")));
    String jd = """
        Senior Backend Engineer
        Requirements:
        - 5+ years with Kotlin or Java
        - Strong PostgreSQL skills
        - Experience with Kubernetes in production
        - AWS Solutions Architect certification preferred
        """;
    JsonNode row = ok(a.api().post("/api/cato/cv-versions/build", Map.of("target", "Freshworks", "description", jd)));
    assertThat(row.path("name").asText()).isEqualTo("CV for Freshworks");
    JsonNode cv = row.path("content");

    // Every line of the CV is a row's own text.
    Set<String> fromRecord = new HashSet<>(List.of("Led the billing rewrite in Kotlin", "Ran the on-call rota",
        "Moved reports to PostgreSQL", "Ledger service", "Lead", "Cut month-end close to a day",
        "Cut build time from 20 to 8 minutes", "60% faster", "Backend engineer", "Builds payment systems."));
    List<String> lines = new ArrayList<>();
    cv.path("experience").forEach(e -> e.path("bullets").forEach(b -> lines.add(b.asText())));
    cv.path("projects").forEach(p -> { lines.add(p.path("name").asText()); lines.add(p.path("outcome").asText()); });
    cv.path("achievements").forEach(x -> lines.add(x.path("title").asText()));
    lines.add(cv.path("summary").asText());
    assertThat(fromRecord).containsAll(lines);
    assertThat(cv.path("experience").get(0).path("bullets").get(2).asText()).as("least relevant last")
        .isEqualTo("Ran the on-call rota");

    JsonNode match = cv.path("match");
    assertThat(match.path("notBacked").toString()).contains("Kubernetes");
    assertThat(match.path("backed").toString()).contains("PostgreSQL").contains("AWS Solutions Architect");

    String text = ok(a.api().get("/api/cato/cv-versions/" + row.path("id").asText() + "/text")).path("text").asText();
    assertThat(text).contains("EXPERIENCE").contains("Senior Engineer, Acme").doesNotContain("Kubernetes");

    // The user's own edit is kept as sent.
    var edited = cv.deepCopy();
    ((com.fasterxml.jackson.databind.node.ObjectNode) edited).put("summary", "My own words.");
    ok(a.api().put("/api/cato/cv-versions/" + row.path("id").asText() + "/content", edited));
    assertThat(ok(a.api().get("/api/cato/cv-versions/" + row.path("id").asText())).path("content").path("summary").asText())
        .isEqualTo("My own words.");
  }

  @Test
  void c13AnOfferAsksFirstAndKaiReadsOnlyThePayOfAJobHeld() {
    Account a = signUp();
    JsonNode acme = ok(a.api().post("/api/cato/positions", Map.of("employer", "Acme", "title", "Engineer", "startMonth", "2021-04")));
    ok(a.api().post("/api/cato/compensation", Map.of("positionId", acme.path("id").asText(), "kind", "ctc",
        "amount", 1800000, "effectiveFrom", "2024-04-01")));
    assertThat(write(a, "application", Json.obj().put("company", "Freshworks").put("role", "SDE-3").put("stage", "offer"))
        .status()).isEqualTo(SlotWriteResult.Status.SAVED);

    var offer = write(a, "compensation", Json.obj().put("company", "Freshworks").put("amount", 3200000));
    assertThat(offer.status()).isEqualTo(SlotWriteResult.Status.NEEDS_CONFIRM);
    JsonNode values = offer.form().payload().path("values");
    assertThat(values.path("kind").asText()).isEqualTo("offer");
    assertThat(values.path("applicationId").asText()).isNotBlank();
    assertThat(values.has("positionId")).isFalse();
    assertThat(ok(a.api().get("/api/cato/compensation"))).as("nothing saved before Save").hasSize(1);

    // The user presses Save: the offer is kept, but current pay is still Acme's.
    ok(a.api().post("/api/cato/compensation", values));
    var now = pay.currentCtc(a.id()).orElseThrow();
    assertThat(now.amount()).isEqualByComparingTo(new BigDecimal("1800000"));
    assertThat(now.employer()).isEqualTo("Acme");

    // An offer can't also be pay on a job.
    assertThat(a.api().post("/api/cato/compensation", Map.of("positionId", acme.path("id").asText(),
        "applicationId", values.path("applicationId").asText(), "kind", "ctc", "amount", 1)).ok()).isFalse();

    // After the user joins and records the new job's pay, Kai reads that.
    assertThat(write(a, "position", Json.obj().put("employer", "Freshworks").put("title", "SDE-3")
        .put("startMonth", "2026-01")).status()).isEqualTo(SlotWriteResult.Status.SAVED);
    JsonNode fw = ok(a.api().get("/api/cato/positions")).get(0);
    assertThat(fw.path("employer").asText()).isEqualTo("Freshworks");
    ok(a.api().post("/api/cato/compensation", Map.of("positionId", fw.path("id").asText(), "kind", "ctc",
        "amount", 3200000, "effectiveFrom", "2026-01-01")));
    now = pay.currentCtc(a.id()).orElseThrow();
    assertThat(now.employer()).isEqualTo("Freshworks");
    assertThat(now.amount()).isEqualByComparingTo(new BigDecimal("3200000"));
  }

  @Test
  void documentsKeepTheFileForTheirOwnerOnly() {
    Account a = signUp();
    byte[] pdf = "%PDF-1.4 fictional offer letter".getBytes(StandardCharsets.UTF_8);
    JsonNode doc = ok(a.api().upload("/api/cato/documents", Map.of("details",
        "{\"title\":\"Freshworks offer\",\"kind\":\"offer_letter\"}"), "offer.pdf", "application/pdf", pdf));
    assertThat(doc.path("kind").asText()).isEqualTo("offer_letter");
    assertThat(doc.path("sizeBytes").asInt()).isEqualTo(pdf.length);
    var file = a.api().get("/api/cato/documents/" + doc.path("id").asText() + "/file");
    assertThat(file.ok()).isTrue();
    assertThat(file.body()).startsWith("%PDF");

    Account other = signUp();
    assertThat(other.api().get("/api/cato/documents/" + doc.path("id").asText() + "/file").status()).isEqualTo(404);
    assertThat(a.api().upload("/api/cato/documents", Map.of(), "run.sh", "text/x-sh", pdf).ok()).isFalse();
    assertThat(a.api().post("/api/cato/documents", Map.of("title", "x")).ok()).isFalse();

    assertThat(a.api().delete("/api/cato/documents/" + doc.path("id").asText()).ok()).isTrue();
    assertThat(ok(a.api().get("/api/cato/documents"))).isEmpty();
    assertThat(jdbc.queryForObject("select count(*) from files where id = ?", Integer.class,
        UUID.fromString(doc.path("fileId").asText()))).isZero();
  }
}
