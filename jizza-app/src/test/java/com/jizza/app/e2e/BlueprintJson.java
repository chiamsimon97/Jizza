package com.jizza.app.e2e;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The JSON of blueprints as the API takes it, for tests: the Feature idea and Engineering delivery
 * blueprints of spec Appendix A.3, drawn against the real ids of an {@link AcmeApi} organization.
 */
final class BlueprintJson {

  private BlueprintJson() {}

  static Map<String, Object> field(String key, String type, boolean required) {
    Map<String, Object> f = new LinkedHashMap<>();
    f.put("key", key);
    f.put("label", key);
    f.put("type", type);
    f.put("required", required);
    return f;
  }

  static Map<String, Object> choice(String key, String... choices) {
    Map<String, Object> f = field(key, "choice", true);
    f.put("choices", List.of(choices));
    return f;
  }

  static Map<String, Object> node(String id, String kind, String label, Map<String, Object> config) {
    Map<String, Object> n = new LinkedHashMap<>();
    n.put("id", id);
    n.put("kind", kind);
    n.put("label", label);
    n.put("config", config);
    return n;
  }

  static Map<String, Object> simple(String id, String kind, String label) {
    return node(id, kind, label, Map.of());
  }

  @SafeVarargs
  static Map<String, Object> stage(String id, String label, Map<String, Object> target, String rule, List<String> needs,
                                   List<String> sendBack, Map<String, Object>... returns) {
    Map<String, Object> c = new LinkedHashMap<>();
    c.put("target", target);
    c.put("rule", rule);
    c.put("needs", needs);
    c.put("returns", List.of(returns));
    c.put("sendBackTo", sendBack);
    return node(id, "stage", label, c);
  }

  static Map<String, Object> unit(String id) {
    return Map.of("kind", "unit", "unitId", id);
  }

  static Map<String, Object> edge(String from, String to) {
    Map<String, Object> e = new LinkedHashMap<>();
    e.put("from", from);
    e.put("to", to);
    e.put("branch", null);
    return e;
  }

  static Map<String, Object> edge(String from, String to, String branch) {
    Map<String, Object> e = edge(from, to);
    e.put("branch", branch);
    return e;
  }

  static Map<String, Object> graph(List<Map<String, Object>> nodes, List<Map<String, Object>> edges) {
    return Map.of("nodes", nodes, "edges", edges);
  }

  static List<Map<String, Object>> chain(String... ids) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (int i = 0; i + 1 < ids.length; i++) out.add(edge(ids[i], ids[i + 1]));
    return out;
  }

  // ── Feature idea ──────────────────────────────────────────────────────────

  static List<Map<String, Object>> featureStartForm() {
    return List.of(field("what", "text", true), field("why", "long_text", true), field("product", "text", true));
  }

  static List<Map<String, Object>> featureHandBack() {
    return List.of(choice("priority", "P1", "P2", "P3"), field("target_release", "text", true),
        field("user_stories", "number", true), field("screens", "number", true), field("build_link", "link", true),
        field("release_version", "text", true), field("effort_days", "number", true), field("known_limits", "long_text", false));
  }

  /** Feature idea with Engineering as a plain stage (no team blueprint), or opening {@code teamBlueprint}. */
  static Map<String, Object> featureGraph(AcmeApi acme, String teamBlueprint, boolean withUi) {
    Map<String, Object> eng = stage("eng", "Engineering", unit(acme.units.get("Engineering")), "head_of_unit",
        List.of("user_stories", "screens", "priority"), List.of("ba", "ui"),
        field("build_link", "link", true), field("release_version", "text", true), field("effort_days", "number", true),
        field("known_limits", "long_text", false));
    if (teamBlueprint != null) ((Map<String, Object>) eng.get("config")).put("teamBlueprintId", teamBlueprint);
    Map<String, Object> pm = stage("pm", "PM", unit(acme.units.get("Product management")), "team_queue",
        List.of("what", "why"), List.of("start"), choice("priority", "P1", "P2", "P3"), field("target_release", "text", true));
    ((Map<String, Object>) pm.get("config")).put("positions",
        List.of(acme.positions.get("PM Head"), acme.positions.get("Product Manager")));
    List<Map<String, Object>> nodes = new ArrayList<>(List.of(simple("start", "start", "Start"), pm,
        simple("s1", "side_by_side", "Side by side"),
        stage("ba", "BA", unit(acme.units.get("Business analysis")), "least_busy", List.of("what", "priority"), List.of("pm"),
            field("user_stories", "number", true), field("stories_link", "link", false))));
    List<Map<String, Object>> edges = new ArrayList<>(chain("start", "pm", "s1"));
    edges.add(edge("s1", "ba"));
    edges.add(edge("ba", "w1"));
    if (withUi) {
      nodes.add(stage("ui", "UI", unit(acme.units.get("UI team")), "round_robin", List.of("what"), List.of("pm"),
          field("screens", "number", true), field("design_link", "link", false)));
      ((Map<String, Object>) nodes.get(nodes.size() - 1).get("config")).put("draftHints", List.of("user_stories"));
      edges.add(edge("s1", "ui"));
      edges.add(edge("ui", "w1"));
    } else {
      edges.add(edge("s1", "w1"));
    }
    nodes.add(simple("w1", "wait_for_all", "Wait for all"));
    nodes.add(eng);
    nodes.add(simple("done", "hand_back", "Hand back"));
    edges.addAll(chain("w1", "eng", "done"));
    return graph(nodes, edges);
  }

  // ── Engineering delivery ──────────────────────────────────────────────────

  static List<Map<String, Object>> deliveryStartForm() {
    return List.of(field("user_stories", "number", true), field("screens", "number", true), choice("priority", "P1", "P2", "P3"));
  }

  static List<Map<String, Object>> deliveryHandBack() {
    return List.of(field("build_link", "link", true), field("release_version", "text", true),
        field("effort_days", "number", true), field("known_limits", "long_text", false));
  }

  static Map<String, Object> deliveryGraph(AcmeApi acme) {
    String eng = acme.units.get("Engineering");
    Map<String, Object> cb = node("cb", "choose_path", "Backend needed?",
        Map.of("cases", List.of(Map.of("id", "yes", "condition", "record.needs_backend == 'yes'"))));
    Map<String, Object> cf = node("cf", "choose_path", "Frontend needed?",
        Map.of("cases", List.of(Map.of("id", "yes", "condition", "record.needs_frontend == 'yes'"))));
    Map<String, Object> review = stage("review", "Code review", Map.of("kind", "unit", "unitId", eng, "includeBelow", true),
        "team_queue", List.of(), List.of("backend", "frontend"), field("review_summary", "text", true));
    ((Map<String, Object>) review.get("config")).put("exclude", List.of("backend", "frontend"));
    ((Map<String, Object>) review.get("config")).put("positions",
        List.of(acme.positions.get("Team Head"), acme.positions.get("Senior Software Engineer")));
    Map<String, Object> qaConfig = new LinkedHashMap<>();
    qaConfig.put("target", unit(acme.units.get("QA team")));
    qaConfig.put("rule", "head_of_unit");
    qaConfig.put("sendBackTo", List.of("backend", "frontend", "review"));
    List<Map<String, Object>> nodes = List.of(simple("start", "start", "Start"),
        stage("triage", "Head triage", unit(eng), "head_of_unit", List.of("user_stories", "priority"), List.of(),
            choice("needs_backend", "yes", "no"), choice("needs_frontend", "yes", "no")),
        simple("s1", "side_by_side", "Side by side"), cb, cf,
        stage("backend", "Backend", unit(acme.units.get("Backend squad")), "team_queue", List.of("user_stories", "priority"),
            List.of("triage"), field("backend_notes", "long_text", false)),
        stage("frontend", "Frontend", unit(acme.units.get("Frontend squad")), "head_of_unit", List.of("screens", "user_stories"),
            List.of("triage"), field("frontend_notes", "long_text", false)),
        simple("w1", "wait_for_all", "Wait for all"), review, node("qa", "gate", "QA sign-off", qaConfig),
        stage("signoff", "Head sign-off", unit(eng), "head_of_unit", List.of("review_summary"), List.of("review"),
            field("build_link", "link", true), field("release_version", "text", true), field("effort_days", "number", true),
            field("known_limits", "long_text", false)),
        simple("done", "hand_back", "Hand back"));
    List<Map<String, Object>> edges = new ArrayList<>(chain("start", "triage", "s1"));
    edges.addAll(List.of(edge("s1", "cb"), edge("s1", "cf"), edge("cb", "backend", "yes"), edge("cb", "w1", "else"),
        edge("cf", "frontend", "yes"), edge("cf", "w1", "else"), edge("backend", "w1"), edge("frontend", "w1")));
    edges.addAll(chain("w1", "review", "qa", "signoff", "done"));
    return graph(nodes, edges);
  }
}
