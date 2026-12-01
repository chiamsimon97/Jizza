package com.jizza.engine.blueprint.check;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.BlueprintGraph;
import com.jizza.engine.api.blueprint.BlueprintGraph.Edge;
import com.jizza.engine.api.blueprint.BlueprintGraph.Node;
import com.jizza.engine.api.blueprint.Field;
import com.jizza.engine.api.blueprint.FieldType;
import com.jizza.engine.api.blueprint.NodeKind;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A tiny way to draw a blueprint in a test: steps and lines, with the settings a stage takes. */
final class Draw {

  final List<Node> nodes = new ArrayList<>();
  final List<Edge> edges = new ArrayList<>();

  static Draw blueprint() {
    return new Draw();
  }

  BlueprintGraph graph() {
    return new BlueprintGraph(nodes, edges);
  }

  Draw start() {
    nodes.add(new Node("start", NodeKind.START, "Start", Json.obj()));
    return this;
  }

  Draw handBack() {
    return handBack("done");
  }

  Draw handBack(String id) {
    nodes.add(new Node(id, NodeKind.HAND_BACK, "Hand back", Json.obj()));
    return this;
  }

  Draw side(String id) {
    nodes.add(new Node(id, NodeKind.SIDE_BY_SIDE, "Side by side", Json.obj()));
    return this;
  }

  Draw wait(String id) {
    nodes.add(new Node(id, NodeKind.WAIT_FOR_ALL, "Wait for all", Json.obj()));
    return this;
  }

  Draw choose(String id, String... caseIdAndCondition) {
    ObjectNode c = Json.obj();
    ArrayNode cases = c.putArray("cases");
    for (int i = 0; i < caseIdAndCondition.length; i += 2) {
      cases.addObject().put("id", caseIdAndCondition[i]).put("condition", caseIdAndCondition[i + 1]);
    }
    nodes.add(new Node(id, NodeKind.CHOOSE_PATH, "Choose " + id, c));
    return this;
  }

  Draw notify(String id, ObjectNode... to) {
    ObjectNode c = Json.obj();
    ArrayNode arr = c.putArray("to");
    for (ObjectNode t : to) arr.add(t);
    nodes.add(new Node(id, NodeKind.NOTIFY, "Tell " + id, c));
    return this;
  }

  /** A stage: its settings are built by the {@link Stage} helper. */
  Draw stage(String id, Stage s) {
    nodes.add(new Node(id, NodeKind.STAGE, s.label == null ? id : s.label, s.config));
    return this;
  }

  Draw gate(String id, Stage s) {
    nodes.add(new Node(id, NodeKind.GATE, s.label == null ? id : s.label, s.config));
    return this;
  }

  Draw edge(String from, String to) {
    edges.add(new Edge(from, to, null));
    return this;
  }

  Draw edge(String from, String to, String branch) {
    edges.add(new Edge(from, to, branch));
    return this;
  }

  /** Lines through the steps in order. */
  Draw chain(String... ids) {
    for (int i = 0; i + 1 < ids.length; i++) edge(ids[i], ids[i + 1]);
    return this;
  }

  // ── Targets ───────────────────────────────────────────────────────────────

  static ObjectNode unit(UUID id) {
    return Json.obj().put("kind", "unit").put("unitId", id.toString());
  }

  static ObjectNode unitAndBelow(UUID id) {
    return Json.obj().put("kind", "unit").put("unitId", id.toString()).put("includeBelow", true);
  }

  static ObjectNode seat(UUID id) {
    return Json.obj().put("kind", "seat").put("seatId", id.toString());
  }

  static ObjectNode poster() {
    return Json.obj().put("kind", "poster_manager");
  }

  static ObjectNode field(String kind, String field) {
    return Json.obj().put("kind", kind).put("field", field);
  }

  static ObjectNode routing(String field, UUID defaultUnit, Object... valueAndUnit) {
    ObjectNode t = Json.obj().put("kind", "routing_table").put("field", field);
    ArrayNode rows = t.putArray("rows");
    for (int i = 0; i < valueAndUnit.length; i += 2) {
      rows.addObject().put("value", (String) valueAndUnit[i]).put("unitId", valueAndUnit[i + 1].toString());
    }
    if (defaultUnit != null) t.putObject("default").put("unitId", defaultUnit.toString());
    return t;
  }

  static Field f(String key, FieldType type, boolean required) {
    return Field.of(key, key, type, required);
  }

  /** A stage's or gate's settings. */
  static final class Stage {
    final ObjectNode config = Json.obj();
    String label;

    static Stage to(ObjectNode target, String rule) {
      Stage s = new Stage();
      s.config.set("target", target);
      s.config.put("rule", rule);
      return s;
    }

    Stage label(String l) {
      this.label = l;
      return this;
    }

    Stage needs(String... keys) {
      ArrayNode a = config.putArray("needs");
      for (String k : keys) a.add(k);
      return this;
    }

    Stage hint(String... keys) {
      ArrayNode a = config.putArray("draftHints");
      for (String k : keys) a.add(k);
      return this;
    }

    Stage returns(Field... fields) {
      config.set("returns", BlueprintCodec.fieldsJson(List.of(fields)));
      return this;
    }

    Stage sendBack(String... targets) {
      ArrayNode a = config.putArray("sendBackTo");
      for (String t : targets) a.add(t);
      return this;
    }

    Stage exclude(String... nodes) {
      ArrayNode a = config.putArray("exclude");
      for (String t : nodes) a.add(t);
      return this;
    }

    Stage team(UUID blueprint) {
      config.put("teamBlueprintId", blueprint.toString());
      return this;
    }

    Stage positions(UUID... ids) {
      ArrayNode a = config.putArray("positions");
      for (UUID id : ids) a.add(id.toString());
      return this;
    }
  }
}
