package com.jizza.engine.api.blueprint;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Reads and writes the JSON of blueprints (graph, forms, stage settings) into the records of this
 * package. Reading is forgiving, so a half-drawn draft can be saved and checked; what is wrong is
 * reported by the checker, not thrown here. Only JSON of the wrong overall shape is refused.
 */
public final class BlueprintCodec {

  public static final int DEFAULT_MAX_ATTEMPTS = 5;

  private BlueprintCodec() {}

  // ── Graph ─────────────────────────────────────────────────────────────────

  public static BlueprintGraph graph(JsonNode json) {
    if (json == null || json.isNull()) return new BlueprintGraph(List.of(), List.of());
    if (!json.isObject()) throw new ValidationException("The blueprint's route must be an object with nodes and edges.");
    List<BlueprintGraph.Node> nodes = new ArrayList<>();
    for (JsonNode n : array(json.path("nodes"), "nodes")) {
      NodeKind kind = NodeKind.of(n.path("kind").asText(""));
      nodes.add(new BlueprintGraph.Node(text(n, "id"), kind, text(n, "label"),
          n.path("config").isObject() ? n.path("config") : Json.obj()));
    }
    List<BlueprintGraph.Edge> edges = new ArrayList<>();
    for (JsonNode e : array(json.path("edges"), "edges")) {
      edges.add(new BlueprintGraph.Edge(text(e, "from"), text(e, "to"), text(e, "branch")));
    }
    return new BlueprintGraph(nodes, edges);
  }

  // ── Fields ────────────────────────────────────────────────────────────────

  public static List<Field> fields(JsonNode json) {
    List<Field> out = new ArrayList<>();
    if (json == null || json.isNull() || json.isMissingNode()) return out;
    for (JsonNode f : array(json, "fields")) {
      List<String> choices = strings(f.path("choices"));
      out.add(new Field(text(f, "key"), text(f, "label"), FieldType.of(f.path("type").asText("")),
          f.path("required").asBoolean(false), f.path("sensitive").asBoolean(false),
          f.path("subject").asBoolean(false), choices, strings(f.path("onlyStages"))));
    }
    return out;
  }

  public static JsonNode fieldsJson(List<Field> fields) {
    ArrayNode out = Json.mapper().createArrayNode();
    for (Field f : fields) {
      ObjectNode n = out.addObject().put("key", f.key()).put("label", f.label())
          .put("type", f.type() == null ? null : f.type().json()).put("required", f.required());
      if (f.sensitive()) n.put("sensitive", true);
      if (f.subject()) n.put("subject", true);
      if (!f.choices().isEmpty()) n.set("choices", Json.toNode(f.choices()));
      if (!f.onlyStages().isEmpty()) n.set("onlyStages", Json.toNode(f.onlyStages()));
    }
    return out;
  }

  // ── Stage and gate settings ───────────────────────────────────────────────

  /** The settings of a Stage or a Gate; fields not present read as empty, never as an error. */
  public record StageSpec(Target target, Rule rule, List<String> exclude, List<String> needs,
                          List<String> draftHints, List<Field> returns, List<String> checklist,
                          JsonNode clock, List<String> sendBackTo, int maxAttempts, UUID teamBlueprintId,
                          List<UUID> positionIds, boolean targetInvalid) {}

  public static StageSpec stage(BlueprintGraph.Node node) {
    JsonNode c = node.config();
    Target target = target(c.path("target"));
    JsonNode attempts = c.path("maxAttempts");
    return new StageSpec(target, Rule.of(c.path("rule").asText("")), strings(c.path("exclude")),
        strings(c.path("needs")), strings(c.path("draftHints")), fields(c.path("returns")),
        strings(c.path("checklist")), c.path("clock"), strings(c.path("sendBackTo")),
        attempts.isInt() && attempts.asInt() > 0 ? attempts.asInt() : DEFAULT_MAX_ATTEMPTS,
        uuid(c.path("teamBlueprintId")), uuids(c.path("positions")), c.has("target") && target == null);
  }

  /** What a Gate hands back: its own decision and comment, kept apart from every other gate's. */
  public static List<Field> gateReturns(BlueprintGraph.Node gate) {
    return List.of(
        new Field(gate.id() + "_decision", "Decision", FieldType.CHOICE, true, false, false,
            List.of("approved", "declined"), List.of()),
        new Field(gate.id() + "_comment", "Comment", FieldType.LONG_TEXT, false, false, false, List.of(),
            List.of()));
  }

  public record Case(String id, String label, String condition) {}

  public static List<Case> cases(BlueprintGraph.Node choose) {
    List<Case> out = new ArrayList<>();
    for (JsonNode c : choose.config().path("cases")) {
      out.add(new Case(text(c, "id"), text(c, "label"), text(c, "condition")));
    }
    return out;
  }

  /** The people a Notify step tells. */
  public static List<Target> notifyTargets(BlueprintGraph.Node notify) {
    List<Target> out = new ArrayList<>();
    for (JsonNode t : notify.config().path("to")) {
      Target target = target(t);
      if (target != null) out.add(target);
    }
    return out;
  }

  // ── Targets ───────────────────────────────────────────────────────────────

  /** A target, or null when the JSON names no known kind. */
  public static Target target(JsonNode t) {
    if (t == null || !t.isObject()) return null;
    Target.Kind kind = Target.Kind.of(t.path("kind").asText(""));
    if (kind == null) return null;
    List<Target.Row> rows = new ArrayList<>();
    for (JsonNode r : t.path("rows")) rows.add(row(r));
    JsonNode def = t.path("default");
    return new Target(kind, uuid(t.path("seatId")), uuid(t.path("unitId")),
        t.path("includeBelow").asBoolean(false), text(t, "field"), rows,
        def.isObject() ? row(def) : null, t.path("headOnly").asBoolean(false));
  }

  private static Target.Row row(JsonNode r) {
    return new Target.Row(text(r, "value"), uuid(r.path("unitId")), uuid(r.path("seatId")));
  }

  // ── Helpers ───────────────────────────────────────────────────────────────

  public static String text(JsonNode n, String key) {
    JsonNode v = n.path(key);
    return v.isTextual() ? v.asText() : null;
  }

  public static List<String> strings(JsonNode n) {
    List<String> out = new ArrayList<>();
    if (n != null && n.isArray()) for (JsonNode v : n) if (v.isTextual()) out.add(v.asText());
    return out;
  }

  public static UUID uuid(JsonNode n) {
    if (n == null || !n.isTextual()) return null;
    try {
      return UUID.fromString(n.asText());
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  public static List<UUID> uuids(JsonNode n) {
    List<UUID> out = new ArrayList<>();
    if (n != null && n.isArray()) for (JsonNode v : n) {
      UUID id = uuid(v);
      if (id != null) out.add(id);
    }
    return out;
  }

  private static Iterable<JsonNode> array(JsonNode n, String what) {
    if (n == null || n.isMissingNode() || n.isNull()) return List.of();
    if (!n.isArray()) throw new ValidationException("'" + what + "' must be a list.");
    return n;
  }
}
