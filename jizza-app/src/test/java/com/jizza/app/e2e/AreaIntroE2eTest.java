package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/** First-run intro slides: each person's done or skipped mark per area, and forgetting it. */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class AreaIntroE2eTest extends E2eSupport {

  @LocalServerPort private int port;

  private ApiClient signUp() {
    ApiClient c = new ApiClient(port);
    c.prime();
    String email = "intro-" + UUID.randomUUID() + "@jizza.local";
    assertThat(c.post("/api/auth/register", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    assertThat(c.post("/api/auth/login", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    return c;
  }

  @Test
  void marksAreKeptPerPersonAndArea() {
    ApiClient a = signUp();
    ApiClient b = signUp();
    assertThat(a.get("/api/me/intros").json().size()).isZero();

    assertThat(a.put("/api/me/intros/health", Map.of("status", "done")).ok()).isTrue();
    var marks = a.put("/api/me/intros/professional", Map.of("status", "skipped")).json();
    assertThat(marks.path("health").asText()).isEqualTo("done");
    assertThat(marks.path("professional").asText()).isEqualTo("skipped");
    assertThat(b.get("/api/me/intros").json().size()).as("another person's marks").isZero();

    // Done after a skip replaces it; an empty status forgets it.
    assertThat(a.put("/api/me/intros/professional", Map.of("status", "done")).json().path("professional").asText()).isEqualTo("done");
    assertThat(a.put("/api/me/intros/health", Map.of("status", "")).json().has("health")).isFalse();

    assertThat(a.put("/api/me/intros/garden", Map.of("status", "done")).status()).isEqualTo(400);
    assertThat(a.put("/api/me/intros/finance", Map.of("status", "later")).status()).isEqualTo(400);
    assertThat(a.put("/api/me/intros/finance", Map.of()).status()).isEqualTo(400);
  }
}
