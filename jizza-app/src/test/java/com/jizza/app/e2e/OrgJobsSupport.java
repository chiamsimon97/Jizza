package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.test.web.server.LocalServerPort;

/** The calls the Blueprints job tests share: publish a blueprint, post a job, and act on stages as a person of Acme Soft. */
abstract class OrgJobsSupport extends E2eSupport {

  @LocalServerPort protected int port;

  protected AcmeApi acme;

  // ── Helpers ───────────────────────────────────────────────────────────────

  protected ApiClient who(String name) {
    return acme.people.get(name);
  }

  protected String publish(ApiClient by, Map<String, Object> create, Map<String, Object> graph,
                         List<Map<String, Object>> startForm, List<Map<String, Object>> handBack) {
    var created = by.post("/api/organization/blueprints", create);
    assertThat(created.status()).as(created.body()).isEqualTo(201);
    String id = created.json().path("summary").path("id").asText();
    Map<String, Object> draft = new HashMap<>();
    draft.put("graph", graph);
    draft.put("startForm", startForm);
    draft.put("handBack", handBack);
    var saved = by.put("/api/organization/blueprints/" + id, draft);
    assertThat(saved.ok()).as(saved.body()).isTrue();
    var published = by.post("/api/organization/blueprints/" + id + "/publish", Map.of());
    assertThat(published.status()).as(published.body()).isEqualTo(200);
    return id;
  }

  protected JsonNode post(ApiClient by, String blueprint, String title, Map<String, Object> values, Map<String, Object> extra) {
    Map<String, Object> body = new HashMap<>(extra);
    body.put("blueprintId", blueprint);
    body.put("title", title);
    body.put("startValues", values);
    var r = by.post("/api/organization/jobs", body);
    assertThat(r.status()).as(r.body()).isEqualTo(201);
    return r.json();
  }

  protected JsonNode job(ApiClient by, String id) {
    var r = by.get("/api/organization/jobs/" + id);
    assertThat(r.status()).as(r.body()).isEqualTo(200);
    return r.json();
  }

  /** The latest stage run of a step: its id, status, assignee, attempt. */
  protected JsonNode stage(JsonNode job, String nodeId) {
    JsonNode found = null;
    for (JsonNode s : job.path("stages")) {
      if (s.path("nodeId").asText().equals(nodeId) && (found == null || s.path("attempt").asInt() > found.path("attempt").asInt())) found = s;
    }
    return found;
  }

  protected List<JsonNode> stages(JsonNode job, String nodeId) {
    List<JsonNode> out = new ArrayList<>();
    for (JsonNode s : job.path("stages")) if (s.path("nodeId").asText().equals(nodeId)) out.add(s);
    return out;
  }

  protected JsonNode act(ApiClient by, String job, JsonNode stage, String action, Object body) {
    var r = by.post("/api/organization/jobs/" + job + "/stages/" + stage.path("id").asText() + "/" + action, body == null ? Map.of() : body);
    assertThat(r.status()).as(action + ": " + r.body()).isEqualTo(200);
    return r.json();
  }

  protected JsonNode handBack(ApiClient by, String job, String nodeId, Map<String, Object> returns) {
    JsonNode current = job(by, job);
    JsonNode s = stage(current, nodeId);
    return act(by, job, s, "hand-back", Map.of("returns", returns));
  }

  protected String assignee(JsonNode job, String nodeId) {
    return stage(job, nodeId).path("assigneeName").asText(null);
  }

  /** Claims a queued stage the way the unit's queue shows it. */
  protected JsonNode claim(ApiClient by, String unit, String job, String nodeId) {
    var queue = by.get("/api/organization/units/" + acme.units.get(unit) + "/queue");
    assertThat(queue.ok()).as(queue.body()).isTrue();
    JsonNode item = null;
    for (JsonNode q : queue.json()) if (q.path("jobId").asText().equals(job) && q.path("stage").asText().length() > 0) item = q;
    assertThat(item).as("a queue entry for %s in %s: %s", job, unit, queue.body()).isNotNull();
    var r = by.post("/api/organization/jobs/" + job + "/stages/" + item.path("runId").asText() + "/claim", Map.of());
    assertThat(r.status()).as(r.body()).isEqualTo(200);
    return r.json();
  }

  /** Claims a queued stage from its job page, for a person who holds no seat in the unit that owns the queue. */
  protected JsonNode claimFromJob(ApiClient by, String job, String nodeId) {
    JsonNode queued = stage(job(acme.anita, job), nodeId);
    assertThat(queued.path("status").asText()).isEqualTo("queued");
    var r = by.post("/api/organization/jobs/" + job + "/stages/" + queued.path("id").asText() + "/claim", Map.of());
    assertThat(r.status()).as(r.body()).isEqualTo(200);
    return r.json();
  }

  /** Hands a stage back as whoever holds it. */
  protected JsonNode handBackAsHolder(String job, String nodeId, Map<String, Object> returns) {
    String holder = assignee(job(acme.anita, job), nodeId);
    return handBack(who(holder), job, nodeId, returns);
  }


  protected Map<String, Object> idea(String title) {
    return Map.of("what", title, "why", "Customers ask for it", "product", "Checkout");
  }

}
