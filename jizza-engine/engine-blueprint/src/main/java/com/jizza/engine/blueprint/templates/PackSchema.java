package com.jizza.engine.blueprint.templates;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.FieldType;
import com.jizza.engine.api.blueprint.NodeKind;
import com.jizza.engine.api.blueprint.Rule;
import com.jizza.engine.api.blueprint.Target;
import com.jizza.engine.api.organization.OrgRecords.GrantScope;
import com.jizza.engine.api.organization.OrgRecords.UnitKind;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The shape of a pack file (spec 5.9). A pack names units, positions, seats and team blueprints by their
 * own keys; the installer turns the keys into ids. This check makes sure every key a pack uses is
 * defined once and every enum value is one the runtime knows, so a mistake stops startup and the tests,
 * never an install.
 */
public final class PackSchema {

  private PackSchema() {}

  public static void check(String key, JsonNode pack) {
    if (!key.equals(pack.path("key").asText())) fail(key, "the key does not match the file name");
    int version = pack.path("version").asInt(0);
    if (version < 1) fail(key, "version must be 1 or more");
    String plan = pack.path("plan").asText("");
    if (!plan.equals("organization") && !plan.equals("family")) fail(key, "plan must be organization or family");
    if (pack.path("name").asText("").isBlank()) fail(key, "name is missing");
    if (!pack.path("calendar").isObject() || !pack.path("calendar").has("days")) fail(key, "calendar is missing");

    Set<Integer> ranks = new HashSet<>();
    for (JsonNode l : array(key, pack, "levels")) {
      if (!ranks.add(l.path("rank").asInt(0)) || l.path("rank").asInt(0) < 1) fail(key, "level ranks are 1.. and unique");
      scope(key, l.path("scope").asText(""));
      if (l.path("name").asText("").isBlank()) fail(key, "a level has no name");
    }

    Set<String> positions = new LinkedHashSet<>();
    Set<String> positionNames = new HashSet<>();
    for (JsonNode p : array(key, pack, "positions")) {
      once(key, positions, p.path("key").asText(""), "position key");
      if (!positionNames.add(p.path("name").asText("").toLowerCase())) fail(key, "position name repeats: " + p.path("name").asText());
      if (!ranks.contains(p.path("level").asInt(0))) fail(key, "position " + p.path("key").asText() + " names no level");
      scope(key, p.path("scope").asText(""));
      if (!p.path("grants").isArray() || p.path("grants").isEmpty()) fail(key, "position " + p.path("key").asText() + " has no grants");
      for (JsonNode g : p.path("grants")) {
        if (g.path("permission").asText("").isBlank()) fail(key, "a grant has no permission");
        if (g.has("scope")) scope(key, g.path("scope").asText(""));
      }
    }

    Set<String> units = new LinkedHashSet<>();
    Set<String> seats = new LinkedHashSet<>();
    int roots = 0;
    for (JsonNode u : array(key, pack, "units")) {
      String uk = u.path("key").asText("");
      once(key, units, uk, "unit key");
      try {
        UnitKind.of(u.path("kind").asText(""));
      } catch (RuntimeException e) {
        fail(key, "unit " + uk + " has an unknown kind");
      }
      if (u.path("root").asBoolean(false)) roots++;
      else if (!units.contains(u.path("parent").asText(""))) fail(key, "unit " + uk + " names a parent that is not defined before it");
      for (JsonNode s : u.path("seats")) {
        once(key, seats, s.path("key").asText(""), "seat key");
        if (!positions.contains(s.path("position").asText(""))) fail(key, "seat " + s.path("key").asText() + " names no position");
        if (s.path("title").asText("").isBlank()) fail(key, "a seat has no title");
      }
    }
    if (roots != 1) fail(key, "exactly one unit must be the root");
    for (JsonNode u : pack.path("units")) {
      String head = u.path("head").asText("first");
      if (!head.equals("first") && !head.equals("none") && !seats.contains(head)) fail(key, "unit " + u.path("key").asText() + " head names no seat");
      if (head.equals("first") && u.path("seats").isEmpty() && !u.path("root").asBoolean(false)) {
        fail(key, "unit " + u.path("key").asText() + " has no seat to be its head");
      }
    }

    Set<String> blueprints = new LinkedHashSet<>();
    for (JsonNode b : array(key, pack, "blueprints")) {
      String bk = b.path("key").asText("");
      once(key, blueprints, bk, "blueprint key");
      String kind = b.path("kind").asText("");
      if (!kind.equals("company") && !kind.equals("team")) fail(key, "blueprint " + bk + " has an unknown kind");
      if (kind.equals("team") && !units.contains(b.path("owner").asText(""))) fail(key, "team blueprint " + bk + " names no owner unit");
      if (!b.path("prefix").asText("").matches("^[A-Z][A-Z0-9]{1,7}$")) fail(key, "blueprint " + bk + " has a bad prefix");
      for (JsonNode p : b.path("startRule").path("positions")) {
        if (!positions.contains(p.asText())) fail(key, "blueprint " + bk + " start rule names no position " + p.asText());
      }
      fields(key, bk, b.path("startForm"));
      fields(key, bk, b.path("handBack"));
      graph(key, bk, b.path("graph"), units, positions, seats);
    }
    for (JsonNode b : pack.path("blueprints")) {
      for (JsonNode n : b.path("graph").path("nodes")) {
        String team = n.path("config").path("teamBlueprint").asText("");
        if (!team.isEmpty() && !blueprints.contains(team)) fail(key, "stage " + n.path("id").asText() + " opens an unknown team blueprint");
      }
      for (JsonNode r : b.path("repeats")) {
        if (!seats.contains(r.path("seat").asText(""))) fail(key, "a repeat of " + b.path("key").asText() + " names no seat");
        String every = r.path("schedule").path("every").asText("");
        if (!Set.of("daily", "weekly", "monthly").contains(every)) fail(key, "a repeat has an unknown schedule");
      }
    }
  }

  private static void graph(String key, String bp, JsonNode graph, Set<String> units, Set<String> positions, Set<String> seats) {
    Set<String> ids = new HashSet<>();
    int starts = 0;
    for (JsonNode n : array(key, graph, "nodes")) {
      String id = n.path("id").asText("");
      if (!ids.add(id)) fail(key, bp + ": node id repeats: " + id);
      NodeKind kind = NodeKind.of(n.path("kind").asText(""));
      if (kind == null) fail(key, bp + ": node " + id + " has an unknown kind");
      if (kind == NodeKind.START) starts++;
      JsonNode c = n.path("config");
      if (kind == NodeKind.STAGE || kind == NodeKind.GATE) {
        target(key, bp, id, c.path("target"), units, seats);
        if (Rule.of(c.path("rule").asText("")) == null) fail(key, bp + ": node " + id + " has no valid rule");
        for (JsonNode p : c.path("positions")) if (!positions.contains(p.asText())) fail(key, bp + ": node " + id + " names no position " + p.asText());
        fields(key, bp, c.get("returns"));
      }
      if (kind == NodeKind.NOTIFY) for (JsonNode t : c.path("to")) target(key, bp, id, t, units, seats);
    }
    if (starts != 1) fail(key, bp + ": a blueprint has one Start");
    for (JsonNode e : array(key, graph, "edges")) {
      if (!ids.contains(e.path("from").asText()) || !ids.contains(e.path("to").asText())) fail(key, bp + ": an edge names no node");
    }
    for (JsonNode n : graph.path("nodes")) {
      for (JsonNode s : n.path("config").path("sendBackTo")) {
        if (!ids.contains(s.asText())) fail(key, bp + ": node " + n.path("id").asText() + " sends back to no node");
      }
      for (JsonNode s : n.path("config").path("exclude")) {
        if (!ids.contains(s.asText())) fail(key, bp + ": node " + n.path("id").asText() + " excludes no node");
      }
    }
  }

  private static void target(String key, String bp, String node, JsonNode t, Set<String> units, Set<String> seats) {
    Target.Kind kind = Target.Kind.of(t.path("kind").asText(""));
    if (kind == null) fail(key, bp + ": node " + node + " has no valid target");
    if (t.has("unit") && !units.contains(t.path("unit").asText())) fail(key, bp + ": node " + node + " names no unit " + t.path("unit").asText());
    if (t.has("seat") && !seats.contains(t.path("seat").asText())) fail(key, bp + ": node " + node + " names no seat " + t.path("seat").asText());
    if ((kind == Target.Kind.UNIT && !t.has("unit")) || (kind == Target.Kind.SEAT && !t.has("seat"))) {
      fail(key, bp + ": node " + node + " target needs a " + kind.json());
    }
    if (t.has("unitId") || t.has("seatId")) fail(key, bp + ": node " + node + " uses an id; a pack names keys only");
  }

  private static void fields(String key, String bp, JsonNode fields) {
    if (fields == null || fields.isMissingNode()) return;
    if (!fields.isArray()) fail(key, bp + ": fields must be a list");
    Set<String> seen = new HashSet<>();
    for (JsonNode f : fields) {
      String k = BlueprintCodec.text(f, "key");
      if (k == null || !k.matches("^[a-z][a-z0-9_]*$") || !seen.add(k)) fail(key, bp + ": bad or repeated field key " + k);
      if (FieldType.of(f.path("type").asText("")) == null) fail(key, bp + ": field " + k + " has an unknown type");
      if (f.path("label").asText("").isBlank()) fail(key, bp + ": field " + k + " has no label");
    }
  }

  private static void scope(String key, String scope) {
    try {
      GrantScope.of(scope);
    } catch (RuntimeException e) {
      fail(key, "unknown scope '" + scope + "'");
    }
  }

  private static void once(String key, Set<String> seen, String value, String what) {
    if (value.isBlank() || !seen.add(value)) fail(key, what + " is empty or repeated: '" + value + "'");
  }

  private static Iterable<JsonNode> array(String key, JsonNode parent, String name) {
    JsonNode n = parent.path(name);
    if (!n.isArray()) fail(key, "'" + name + "' must be a list");
    return n;
  }

  private static void fail(String key, String message) {
    throw new IllegalStateException("Template pack '" + key + "' is invalid: " + message);
  }
}
