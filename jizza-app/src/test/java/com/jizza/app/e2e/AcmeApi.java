package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Acme Soft (spec section 10) built through the API on a running server: an Organization account
 * owned by Anita Rao with Blueprints turned on, its eleven units, its positions and seats, and
 * members signed up, invited, accepted and seated on demand.
 */
final class AcmeApi {

  static final String PASSWORD = "Correct-Horse-92";

  /** Title, level rank, for every position the people of section 10 hold. */
  private static final Object[][] POSITIONS = {
      {"CEO", 1}, {"Delivery Manager", 2}, {"PM Head", 2}, {"Product Manager", 4}, {"BA Lead", 3},
      {"Business Analyst", 5}, {"UI Lead", 3}, {"UI Designer", 5}, {"Engineering Head", 2},
      {"Team Head", 3}, {"Senior Software Engineer", 4}, {"Software Engineer", 5}, {"QA Lead", 3},
      {"QA Engineer", 5}, {"HR Head", 2}, {"System Admin", 3}};

  private static final java.util.List<String> EIGHT = java.util.List.of("org_tree_view", "blueprint_view",
      "blueprint_design", "blueprint_publish", "job_post", "job_view_scope", "job_manage_scope", "org_insights_view");
  private static final java.util.List<String> FOUR = java.util.List.of("org_tree_view", "blueprint_view", "job_post",
      "job_view_scope");

  /** The grants of Appendix A.2 for the positions Acme uses; a grant may be written "permission@scope". */
  private static final Map<String, java.util.List<String>> GRANTS = Map.ofEntries(
      Map.entry("CEO", EIGHT), Map.entry("Delivery Manager", EIGHT), Map.entry("PM Head", EIGHT),
      Map.entry("Engineering Head", EIGHT), Map.entry("BA Lead", EIGHT), Map.entry("UI Lead", EIGHT),
      Map.entry("Team Head", EIGHT), Map.entry("QA Lead", EIGHT),
      Map.entry("HR Head", java.util.List.of("org_tree_view", "blueprint_view", "job_post", "org_seats_manage@org")),
      Map.entry("System Admin", java.util.List.of("org_tree_view", "blueprint_view", "job_post")),
      Map.entry("Senior Software Engineer", FOUR), Map.entry("Product Manager", FOUR),
      Map.entry("Business Analyst", FOUR), Map.entry("UI Designer", FOUR),
      Map.entry("Software Engineer", FOUR), Map.entry("QA Engineer", FOUR));

  /** Unit, kind, parent. */
  private static final String[][] UNITS = {
      {"Delivery", "DEPARTMENT", "Acme Soft"}, {"Product management", "DEPARTMENT", "Acme Soft"},
      {"Business analysis", "TEAM", "Acme Soft"}, {"UI team", "TEAM", "Acme Soft"},
      {"Engineering", "DEPARTMENT", "Acme Soft"}, {"Backend squad", "SQUAD", "Engineering"},
      {"Frontend squad", "SQUAD", "Engineering"}, {"QA team", "TEAM", "Engineering"},
      {"HR", "FUNCTION", "Acme Soft"}, {"IT and systems", "FUNCTION", "Acme Soft"}};

  /** Unit, title: the heads first. Each unit's first seat is its head seat. */
  private static final String[][] SEATS = {
      {"Acme Soft", "CEO"}, {"Delivery", "Delivery Manager"}, {"Product management", "PM Head"},
      {"Product management", "Product Manager"}, {"Business analysis", "BA Lead"},
      {"Business analysis", "Business Analyst"}, {"UI team", "UI Lead"}, {"UI team", "UI Designer"},
      {"Engineering", "Engineering Head"}, {"Backend squad", "Team Head"},
      {"Backend squad", "Senior Software Engineer"}, {"Backend squad", "Software Engineer"},
      {"Frontend squad", "Team Head"}, {"Frontend squad", "Software Engineer"},
      {"QA team", "QA Lead"}, {"QA team", "QA Engineer"}, {"HR", "HR Head"},
      {"IT and systems", "System Admin"}};

  final int port;
  final ApiClient anita;
  final UUID workspace;
  final Map<String, String> units = new LinkedHashMap<>();
  final Map<String, String> levels = new LinkedHashMap<>();
  final Map<String, String> positions = new LinkedHashMap<>();
  final Map<String, String> seats = new LinkedHashMap<>();
  final Map<String, ApiClient> people = new LinkedHashMap<>();
  final Map<String, String> emails = new LinkedHashMap<>();
  final Map<String, String> userIds = new LinkedHashMap<>();

  AcmeApi(int port) {
    this.port = port;
    this.anita = signUp("anita-" + UUID.randomUUID() + "@acme.test",
        Map.of("accountType", "ORGANIZATION", "organizationName", "Acme Soft"));
    this.workspace = UUID.fromString(anita.get("/api/me/context").json()
        .path("activeWorkspace").path("id").asText());
    people.put("Anita Rao", anita);
  }

  ApiClient signUp(String email, Map<String, Object> extra) {
    ApiClient client = new ApiClient(port);
    client.prime();
    Map<String, Object> body = new java.util.HashMap<>(extra);
    body.put("email", email);
    body.put("password", PASSWORD);
    assertThat(client.post("/api/auth/register", body).ok()).isTrue();
    assertThat(client.post("/api/auth/login", Map.of("email", email, "password", PASSWORD)).ok()).isTrue();
    return client;
  }

  void stepUp(ApiClient client) {
    assertThat(client.post("/api/auth/step-up", Map.of("password", PASSWORD)).ok()).isTrue();
  }

  /** Turns Blueprints on for the account and builds all eleven units, the positions and the seats. */
  AcmeApi build() {
    var enabled = anita.post("/api/organization/settings/enable", Map.of());
    assertThat(enabled.ok()).as(enabled.body()).isTrue();
    JsonNode tree = anita.get("/api/organization/tree").json();
    units.put("Acme Soft", tree.path("units").get(0).path("id").asText());
    for (JsonNode level : tree.path("levels")) levels.put(level.path("rank").asText(), level.path("id").asText());
    for (String[] u : UNITS) {
      var created = anita.post("/api/organization/units",
          Map.of("parentId", units.get(u[2]), "kind", u[1], "name", u[0]));
      assertThat(created.status()).as(created.body()).isEqualTo(201);
      units.put(u[0], created.json().path("id").asText());
    }
    for (Object[] p : POSITIONS) {
      var grants = new java.util.ArrayList<Map<String, String>>();
      for (String g : GRANTS.get((String) p[0])) {
        String[] parts = g.split("@");
        grants.add(parts.length > 1 ? Map.of("permission", parts[0], "scope", parts[1]) : Map.of("permission", parts[0]));
      }
      var created = anita.post("/api/organization/positions",
          Map.of("name", p[0], "levelId", levels.get(String.valueOf(p[1])), "grants", grants));
      assertThat(created.status()).as(created.body()).isEqualTo(201);
      positions.put((String) p[0], created.json().path("id").asText());
    }
    for (String[] s : SEATS) {
      var created = anita.post("/api/organization/seats", Map.of("unitId", units.get(s[0]),
          "positionId", positions.get(s[1]), "title", s[1]));
      assertThat(created.status()).as(created.body()).isEqualTo(201);
      seats.put(s[0] + "/" + s[1], created.json().path("id").asText());
    }
    // The first seat of each unit is its head seat.
    java.util.Set<String> done = new java.util.HashSet<>();
    for (String[] s : SEATS) {
      if (!done.add(s[0])) continue;
      var head = anita.put("/api/organization/units/" + units.get(s[0]),
          Map.of("headSeatId", seats.get(s[0] + "/" + s[1])));
      assertThat(head.ok()).as(head.body()).isTrue();
    }
    return this;
  }

  /**
   * Signs a person up, makes them a member with the account role and puts them in the seat.
   * Returns their signed-in client, acting in Acme Soft.
   */
  ApiClient join(String name, String role, String seatKey) {
    String email = name.toLowerCase().replace(' ', '.') + "-" + UUID.randomUUID() + "@acme.test";
    ApiClient client = signUp(email, Map.of());
    stepUp(anita);
    var invited = anita.post("/api/workspaces/current/invitations", Map.of("email", email, "role", role));
    assertThat(invited.status()).as(invited.body()).isEqualTo(202);
    String invitation = client.get("/api/me/invitations").json().get(0).path("id").asText();
    assertThat(client.post("/api/me/invitations/" + invitation + "/accept", null).ok()).isTrue();
    var switched = client.post("/api/me/active-workspace", Map.of("workspaceId", workspace.toString()));
    assertThat(switched.ok()).as(switched.body()).isTrue();
    String userId = switched.json().path("user").path("id").asText(null);
    for (JsonNode m : anita.get("/api/organization/tree").json().path("members")) {
      if (m.path("email").asText().equals(email)) userId = m.path("userId").asText();
    }
    people.put(name, client);
    emails.put(name, email);
    userIds.put(name, userId);
    if (seatKey != null) {
      var seated = anita.post("/api/organization/seats/" + seats.get(seatKey) + "/assign",
          Map.of("userId", userId, "displayName", name));
      assertThat(seated.ok()).as(seated.body()).isTrue();
    }
    return client;
  }

  /** The whole staff of section 10 with seats (Nikhil without one); Kavya's seat stays vacant. */
  AcmeApi staff() {
    String[][] everyone = {
        {"Sanjay Iyer", "USER", "Delivery/Delivery Manager"}, {"Priya Nair", "USER", "Product management/PM Head"},
        {"Karan Mehta", "USER", "Product management/Product Manager"}, {"Farah Khan", "USER", "Business analysis/BA Lead"},
        {"Rohit Bansal", "USER", "Business analysis/Business Analyst"}, {"Arjun Das", "USER", "UI team/UI Lead"},
        {"Isha Sen", "USER", "UI team/UI Designer"}, {"Vikram Shah", "USER", "Engineering/Engineering Head"},
        {"Ravi Kumar", "USER", "Backend squad/Team Head"}, {"Meera Joshi", "USER", "Backend squad/Senior Software Engineer"},
        {"Neha Gupta", "USER", "Frontend squad/Team Head"}, {"Rahul Singh", "USER", "Frontend squad/Software Engineer"},
        {"Divya Menon", "USER", "QA team/QA Lead"}, {"Lakshmi Pillai", "ADMIN", "HR/HR Head"},
        {"Joseph Thomas", "ADMIN", "IT and systems/System Admin"}, {"Nikhil Verma", "ADMIN", null}};
    for (String[] p : everyone) join(p[0], p[1], p[2]);
    return this;
  }

  /**
   * A session of the person acting in their own Individual account (not in the shared account), as
   * the phone and the My work tab use.
   */
  ApiClient individual(String name) {
    ApiClient c = new ApiClient(port);
    c.prime();
    assertThat(c.post("/api/auth/login", Map.of("email", emails.get(name), "password", PASSWORD)).ok()).isTrue();
    String personal = null;
    for (JsonNode m : c.get("/api/me/context").json().path("workspaces")) {
      if ("PERSONAL".equals(m.path("type").asText())) personal = m.path("id").asText();
    }
    assertThat(personal).isNotNull();
    assertThat(c.post("/api/me/active-workspace", Map.of("workspaceId", personal)).ok()).isTrue();
    return c;
  }

  /**
   * A Super Admin signed in with two-step verification, as the bootstrapper would make one from
   * configuration: the role is set in the database, which the caller undoes afterwards.
   */
  ApiClient superAdmin(org.springframework.jdbc.core.JdbcTemplate jdbc, com.jizza.engine.security.mfa.TotpService totp,
                       String email) {
    ApiClient client = signUp(email, Map.of());
    jdbc.update("update users set platform_role = 'super_admin' where email = ?", email);
    stepUp(client);
    var setup = client.post("/api/auth/mfa/setup", null);
    assertThat(setup.ok()).as(setup.body()).isTrue();
    var confirmed = client.post("/api/auth/mfa/confirm",
        Map.of("code", totp.code(setup.json().path("secret").asText(), java.time.Instant.now().getEpochSecond())));
    assertThat(confirmed.ok()).as(confirmed.body()).isTrue();
    String recovery = confirmed.json().path("codes").get(0).asText();
    ApiClient signedIn = new ApiClient(port);
    signedIn.prime();
    String token = signedIn.post("/api/auth/login", Map.of("email", email, "password", PASSWORD))
        .json().path("mfaToken").asText();
    assertThat(signedIn.post("/api/auth/mfa/verify", Map.of("mfaToken", token, "code", recovery)).ok()).isTrue();
    return signedIn;
  }
}
