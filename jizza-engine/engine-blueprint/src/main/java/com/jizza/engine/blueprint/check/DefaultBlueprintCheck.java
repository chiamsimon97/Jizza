package com.jizza.engine.blueprint.check;

import com.jizza.engine.api.blueprint.BlueprintCheck;
import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.BlueprintCodec.StageSpec;
import com.jizza.engine.api.blueprint.BlueprintGraph;
import com.jizza.engine.api.blueprint.BlueprintGraph.Edge;
import com.jizza.engine.api.blueprint.BlueprintGraph.Node;
import com.jizza.engine.api.blueprint.Field;
import com.jizza.engine.api.blueprint.FieldType;
import com.jizza.engine.api.blueprint.NodeKind;
import com.jizza.engine.api.blueprint.Rule;
import com.jizza.engine.api.blueprint.Target;
import com.jizza.engine.api.error.SandboxViolationException;
import com.jizza.engine.workflow.sandbox.JexlSandbox;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * The validator and contract checker of spec 5.2 and 2.7, as one pure function.
 *
 * <p>It checks the shape (one Start, a Hand back, every step reachable, no cycle, every fork meeting a
 * Wait for all or the end, every Choose path with a default), each step's own settings (targets,
 * rules, conditions, send-back targets, field visibility), and the contracts: on every path from Start
 * to Hand back, each stage's needs are produced by an earlier step or the start form, every required
 * hand-back field is produced, and no key is written twice on one path or by two side-by-side stages.
 * Errors name the step, the field and the path.
 *
 * <p>The contract rule is a dataflow over the route: the fields guaranteed on arrival are those that
 * every way in has produced, and a Wait for all has every one of its branches, so it takes their union.
 */
@Component
public class DefaultBlueprintCheck implements BlueprintCheck {

  private static final Pattern KEY = Pattern.compile("^[a-z][a-z0-9_]{0,39}$");
  private static final int MAX_NODES = 200;

  private final JexlSandbox sandbox;

  public DefaultBlueprintCheck(JexlSandbox sandbox) {
    this.sandbox = sandbox;
  }

  @Override
  public Report check(Definition def, Context ctx) {
    return new Run(def, ctx).run();
  }

  /** One check of one blueprint. */
  private final class Run {
    final Definition def;
    final Context ctx;
    final BlueprintGraph graph;
    final List<Problem> problems = new ArrayList<>();
    Map<String, Node> nodes;
    /** Every field defined anywhere: start form and returns, by key. */
    final Map<String, List<Field>> definitions = new LinkedHashMap<>();
    final Map<String, StageSpec> specs = new HashMap<>();

    Run(Definition def, Context ctx) {
      this.def = def;
      this.ctx = ctx;
      this.graph = def.graph() == null ? new BlueprintGraph(List.of(), List.of()) : def.graph();
    }

    Report run() {
      if (graph.nodes().size() > MAX_NODES) {
        error("too_big", null, null, "A blueprint can have at most " + MAX_NODES + " steps.");
        return new Report(problems);
      }
      if (!structure()) return new Report(problems);
      fields();
      degrees();
      boolean acyclic = reachability();
      for (Node n : graph.nodes()) nodeSettings(n);
      if (acyclic) dataflow();
      forks();
      return new Report(problems);
    }

    // ── Problems ──────────────────────────────────────────────────────────

    void error(String code, Node node, String field, String message) {
      problems.add(new Problem(Severity.ERROR, code, node == null ? null : node.id(), field, null, message));
    }

    void error(String code, Node node, String field, List<String> path, String message) {
      problems.add(new Problem(Severity.ERROR, code, node == null ? null : node.id(), field, path, message));
    }

    void warn(String code, Node node, String field, String message) {
      problems.add(new Problem(Severity.WARNING, code, node == null ? null : node.id(), field, null, message));
    }

    // ── Shape ─────────────────────────────────────────────────────────────

    /** Ids and edges make sense; false stops the deeper checks, which would only repeat the noise. */
    boolean structure() {
      boolean ok = true;
      Map<String, Node> byId = new LinkedHashMap<>();
      for (Node n : graph.nodes()) {
        if (n.id() == null || n.id().isBlank()) {
          error("node_id", null, null, "A step has no id.");
          ok = false;
        } else if (byId.putIfAbsent(n.id(), n) != null) {
          error("node_id", n, null, "Two steps share the id '" + n.id() + "'.");
          ok = false;
        }
        if (n.kind() == null) {
          error("node_kind", n, null, "Step '" + n.name() + "' is not one of start, stage, side_by_side, "
              + "wait_for_all, choose_path, gate, notify or hand_back.");
          ok = false;
        }
      }
      nodes = byId;
      for (Edge e : graph.edges()) {
        if (!byId.containsKey(e.from()) || !byId.containsKey(e.to())) {
          error("edge", null, null, "A line joins '" + e.from() + "' to '" + e.to() + "', and one of them is not a step.");
          ok = false;
        } else if (e.from().equals(e.to())) {
          error("edge", byId.get(e.from()), null, "Step '" + byId.get(e.from()).name() + "' leads to itself.");
          ok = false;
        }
      }
      long starts = graph.nodes().stream().filter(n -> n.kind() == NodeKind.START).count();
      if (starts != 1) {
        error("start_count", null, null, starts == 0 ? "The blueprint needs a Start step."
            : "The blueprint has " + starts + " Start steps; it needs exactly one.");
        ok = false;
      }
      if (graph.nodes().stream().noneMatch(n -> n.kind() == NodeKind.HAND_BACK)) {
        error("hand_back_count", null, null, "The blueprint needs at least one Hand back step.");
        ok = false;
      }
      return ok;
    }

    void degrees() {
      for (Node n : graph.nodes()) {
        int in = graph.in(n.id()).size();
        int out = graph.out(n.id()).size();
        String name = n.name();
        switch (n.kind()) {
          case START -> {
            if (in > 0) error("degree", n, null, "Nothing may lead into the Start step.");
            if (out != 1) error("degree", n, null, "The Start step must lead to exactly one step.");
          }
          case HAND_BACK -> {
            if (out > 0) error("degree", n, null, "Hand back ends the job; nothing may follow '" + name + "'.");
          }
          case STAGE, GATE, NOTIFY -> {
            if (out != 1) error("degree", n, null, "'" + name + "' must lead to exactly one step (it leads to " + out + ").");
          }
          case SIDE_BY_SIDE -> {
            if (out < 2) error("degree", n, null, "'" + name + "' starts paths side by side, so it needs at least two.");
          }
          case WAIT_FOR_ALL -> {
            if (out != 1) error("degree", n, null, "'" + name + "' must lead to exactly one step.");
            if (in < 2) warn("wait_single", n, null, "'" + name + "' waits for only one path, which is the same as no wait.");
          }
          case CHOOSE_PATH -> choosePath(n, out);
        }
        // A step reached by several lines (not a Wait for all) must be the meeting of exclusive choices.
        if (in > 1 && n.kind() != NodeKind.WAIT_FOR_ALL && n.kind() != NodeKind.START) joinsMustBeExclusive(n);
      }
    }

    void choosePath(Node n, int out) {
      var cases = BlueprintCodec.cases(n);
      Set<String> ids = new LinkedHashSet<>();
      for (var c : cases) {
        if (c.id() == null || c.id().isBlank()) error("choose_case", n, null, "A case of '" + n.name() + "' has no id.");
        else if (!ids.add(c.id())) error("choose_case", n, c.id(), "'" + n.name() + "' has two cases called '" + c.id() + "'.");
        if (c.condition() == null || c.condition().isBlank()) {
          error("choose_condition", n, c.id(), "Case '" + c.id() + "' of '" + n.name() + "' has no condition.");
        }
      }
      Map<String, Integer> byBranch = new HashMap<>();
      for (Edge e : graph.out(n.id())) {
        String branch = e.branch();
        if (branch == null || branch.isBlank()) {
          error("choose_branch", n, null, "A line leaving '" + n.name() + "' does not say which case it is for.");
        } else if (!BlueprintGraph.ELSE.equals(branch) && !ids.contains(branch)) {
          error("choose_branch", n, branch, "A line leaving '" + n.name() + "' is for case '" + branch + "', which does not exist.");
        } else {
          byBranch.merge(branch, 1, Integer::sum);
        }
      }
      if (!byBranch.containsKey(BlueprintGraph.ELSE)) {
        error("choose_default", n, null, "'" + n.name() + "' needs a default path (the 'else' line) for when no case holds.");
      }
      for (String id : ids) {
        if (!byBranch.containsKey(id)) error("choose_branch", n, id, "Case '" + id + "' of '" + n.name() + "' leads nowhere.");
      }
      byBranch.forEach((b, count) -> {
        if (count > 1) error("choose_branch", n, b, "Case '" + b + "' of '" + n.name() + "' has " + count + " lines; it needs one.");
      });
      if (out < 2) error("degree", n, null, "'" + n.name() + "' needs at least a case and a default.");
    }

    void joinsMustBeExclusive(Node n) {
      List<Edge> ins = graph.in(n.id());
      for (int i = 0; i < ins.size(); i++) {
        for (int j = i + 1; j < ins.size(); j++) {
          if (!exclusive(ins.get(i), ins.get(j))) {
            error("join", n, null, "Paths through '" + nodes.get(ins.get(i).from()).name() + "' and '"
                + nodes.get(ins.get(j).from()).name() + "' meet at '" + n.name() + "' without a Wait for all.");
            return;
          }
        }
      }
    }

    /** Two lines are exclusive when some Choose path sends them down different branches. */
    boolean exclusive(Edge a, Edge b) {
      for (Node c : graph.nodes()) {
        if (c.kind() != NodeKind.CHOOSE_PATH) continue;
        Set<String> branchesA = branchesOf(c, a);
        Set<String> branchesB = branchesOf(c, b);
        for (String x : branchesA) for (String y : branchesB) if (!x.equals(y)) return true;
      }
      return false;
    }

    /** The branches of the Choose path under which the line lies: its own, or that of anything that leads to it. */
    Set<String> branchesOf(Node choose, Edge line) {
      Set<String> out = new HashSet<>();
      for (Edge e : graph.out(choose.id())) {
        boolean own = line.from().equals(choose.id()) && String.valueOf(line.branch()).equals(String.valueOf(e.branch()));
        if (own || forward(e.to()).contains(line.from())) out.add(String.valueOf(e.branch()));
      }
      return out;
    }

    Set<String> forward(String from) {
      Set<String> seen = new HashSet<>();
      Deque<String> work = new ArrayDeque<>(List.of(from));
      while (!work.isEmpty()) {
        String id = work.pop();
        if (!seen.add(id)) continue;
        for (Edge e : graph.out(id)) work.push(e.to());
      }
      return seen;
    }

    Set<String> backward(String from) {
      Set<String> seen = new HashSet<>();
      Deque<String> work = new ArrayDeque<>(List.of(from));
      while (!work.isEmpty()) {
        String id = work.pop();
        if (!seen.add(id)) continue;
        for (Edge e : graph.in(id)) work.push(e.from());
      }
      return seen;
    }

    /** Every step reached from Start, every step reaching a Hand back, and no cycle. Returns true when acyclic. */
    boolean reachability() {
      Node start = graph.start();
      Set<String> reached = forward(start.id());
      Set<String> ends = new HashSet<>();
      for (Node n : graph.nodes()) if (n.kind() == NodeKind.HAND_BACK) ends.addAll(backward(n.id()));
      for (Node n : graph.nodes()) {
        if (!reached.contains(n.id())) error("unreachable", n, null, "'" + n.name() + "' can never be reached from Start.");
        else if (!ends.contains(n.id())) error("dead_end", n, null, "'" + n.name() + "' never reaches a Hand back.");
      }
      return topological() != null;
    }

    /** Steps in an order where every step follows all that lead to it; null (with an error) on a cycle. */
    List<String> topological() {
      Map<String, Integer> indegree = new HashMap<>();
      for (Node n : graph.nodes()) indegree.put(n.id(), graph.in(n.id()).size());
      Deque<String> ready = new ArrayDeque<>();
      for (Node n : graph.nodes()) if (indegree.get(n.id()) == 0) ready.add(n.id());
      List<String> order = new ArrayList<>();
      while (!ready.isEmpty()) {
        String id = ready.poll();
        order.add(id);
        for (Edge e : graph.out(id)) if (indegree.merge(e.to(), -1, Integer::sum) == 0) ready.add(e.to());
      }
      if (order.size() != graph.nodes().size()) {
        List<String> stuck = new ArrayList<>();
        for (Node n : graph.nodes()) if (!order.contains(n.id())) stuck.add(n.name());
        error("cycle", null, null, "The route goes round in a circle through " + String.join(", ", stuck)
            + ". Going back is done with 'can send back to', not with a line.");
        return null;
      }
      return order;
    }

    // ── Fields ────────────────────────────────────────────────────────────

    void fields() {
      Node start = graph.start();
      checkFieldList(start, def.startForm(), "start form");
      for (Field f : def.startForm()) if (f.key() != null) definitions.computeIfAbsent(f.key(), k -> new ArrayList<>()).add(f);
      checkFieldList(null, def.handBack(), "hand-back contract");
      for (Node n : graph.nodes()) {
        if (n.kind() == NodeKind.STAGE) {
          StageSpec spec = BlueprintCodec.stage(n);
          specs.put(n.id(), spec);
          checkFieldList(n, spec.returns(), "returns of '" + n.name() + "'");
          for (Field f : spec.returns()) if (f.key() != null) definitions.computeIfAbsent(f.key(), k -> new ArrayList<>()).add(f);
        } else if (n.kind() == NodeKind.GATE) {
          specs.put(n.id(), BlueprintCodec.stage(n));
          for (Field f : BlueprintCodec.gateReturns(n)) definitions.computeIfAbsent(f.key(), k -> new ArrayList<>()).add(f);
        }
      }
      // A field "only these stages" must name stages (or gates) that exist.
      List<Field> all = new ArrayList<>(def.startForm());
      all.addAll(def.handBack());
      specs.forEach((id, spec) -> all.addAll(spec.returns()));
      for (Field f : all) {
        for (String stage : f.onlyStages()) {
          Node target = nodes.get(stage);
          if (target == null || !target.kind().human()) {
            error("field_visibility", target, f.key(), "Field '" + f.key() + "' is limited to '" + stage
                + "', which is not a stage or gate of this blueprint.");
          }
        }
      }
    }

    void checkFieldList(Node node, List<Field> list, String where) {
      Set<String> seen = new HashSet<>();
      for (Field f : list) {
        String key = f.key();
        if (key == null || !KEY.matcher(key).matches()) {
          error("field_key", node, key, "A field in the " + where + " has the key '" + key
              + "'; a key is lower-case letters, digits and underscores, starting with a letter.");
          continue;
        }
        if (!seen.add(key)) error("field_key", node, key, "Field '" + key + "' appears twice in the " + where + ".");
        if (f.type() == null) error("field_type", node, key, "Field '" + key + "' has no valid type.");
        if (f.label() == null || f.label().isBlank()) error("field_label", node, key, "Field '" + key + "' has no label.");
        if (f.type() == FieldType.CHOICE && f.choices().isEmpty()) {
          error("field_choices", node, key, "Choice field '" + key + "' needs at least one choice.");
        }
        if (f.subject() && f.type() != FieldType.PERSON) {
          error("field_subject", node, key, "Only a person field can be the subject of a job ('" + key + "').");
        }
      }
    }

    // ── Settings of each step ─────────────────────────────────────────────

    void nodeSettings(Node n) {
      switch (n.kind()) {
        case STAGE, GATE -> stageSettings(n, specs.get(n.id()));
        case NOTIFY -> notifySettings(n);
        case CHOOSE_PATH -> conditions(n);
        default -> { }
      }
    }

    void stageSettings(Node n, StageSpec spec) {
      String name = n.name();
      if (spec.target() == null) {
        error("target", n, "target", "'" + name + "' has no valid target: choose who the work is for.");
      } else {
        checkTarget(n, spec.target(), spec.rule());
      }
      if (spec.rule() == null) error("rule", n, "rule", "'" + name + "' has no assignment rule.");
      for (var p : spec.positionIds()) {
        if (!ctx.positionIds().contains(p)) error("position", n, "positions", "'" + name + "' names a position that does not exist.");
      }
      for (String ex : spec.exclude()) {
        Node other = nodes.get(ex);
        if (other == null || !other.kind().human()) {
          error("exclude", n, "exclude", "'" + name + "' keeps away the holder of '" + ex + "', which is not a stage or gate.");
        }
      }
      Set<String> before = backward(n.id());
      before.remove(n.id());
      for (String target : spec.sendBackTo()) {
        if (BlueprintGraph.START_TARGET.equals(target)) continue;
        Node t = nodes.get(target);
        if (t == null || !t.kind().human() || !before.contains(t.id())) {
          error("send_back", n, "sendBackTo", "'" + name + "' can send back to '" + target
              + "', which is not an earlier stage on its own path (or Start).");
        }
      }
      if (n.kind() == NodeKind.STAGE && spec.teamBlueprintId() != null) {
        var team = ctx.teamBlueprints().get(spec.teamBlueprintId());
        if (team == null) error("team_blueprint", n, "teamBlueprintId", "'" + name + "' opens a team blueprint that does not exist.");
        else if (!team.team()) error("team_blueprint", n, "teamBlueprintId", "'" + name + "' opens '" + team.name() + "', which is not a team blueprint.");
        else if (!team.published()) error("team_blueprint", n, "teamBlueprintId", "'" + name + "' opens '" + team.name() + "', which is not published.");
        else if (ctx.selfId() != null && ctx.selfId().equals(team.id())) {
          error("team_blueprint", n, "teamBlueprintId", "'" + name + "' opens its own blueprint.");
        }
      }
    }

    void checkTarget(Node n, Target t, Rule rule) {
      String name = n.name();
      switch (t.kind()) {
        case SEAT -> {
          if (t.seatId() == null || !ctx.seatIds().contains(t.seatId())) {
            error("target_missing", n, "target", "'" + name + "' is for a seat that does not exist.");
          }
        }
        case UNIT -> {
          if (t.unitId() == null || !ctx.unitIds().contains(t.unitId())) {
            error("target_missing", n, "target", "'" + name + "' is for a unit that does not exist.");
          }
        }
        case POSTER_MANAGER -> { }
        case UNIT_IN_FIELD -> fieldTarget(n, t, FieldType.UNIT, "a unit");
        case PERSON_IN_FIELD, MANAGER_OF_PERSON_IN_FIELD -> fieldTarget(n, t, FieldType.PERSON, "a person");
        case ROUTING_TABLE -> routingTable(n, t, rule);
      }
      if (rule != null && t.kind() != Target.Kind.ROUTING_TABLE) {
        boolean seatKinds = t.kind() == Target.Kind.SEAT || t.kind() == Target.Kind.POSTER_MANAGER
            || t.kind() == Target.Kind.PERSON_IN_FIELD || t.kind() == Target.Kind.MANAGER_OF_PERSON_IN_FIELD;
        if (rule.unitRule() && seatKinds) {
          error("rule_target", n, "rule", "'" + name + "' picks among the people of a unit but its target is a seat.");
        }
        if (!rule.unitRule() && t.unitBased()) {
          error("rule_target", n, "rule", "'" + name + "' gives the work to a seat holder but its target is a unit.");
        }
      }
    }

    /** A field named by a target must exist with the right type and be required, so it is always filled. */
    void fieldTarget(Node n, Target t, FieldType type, String what) {
      List<Field> defs = definitions.get(t.field());
      if (t.field() == null || defs == null) {
        error("target_field", n, "target", "'" + n.name() + "' reads field '" + t.field() + "', which no step defines.");
        return;
      }
      if (defs.stream().noneMatch(f -> f.type() == type)) {
        error("target_field", n, t.field(), "Field '" + t.field() + "' is not " + what + " field, so '" + n.name() + "' cannot use it.");
      }
      if (defs.stream().noneMatch(Field::required)) {
        error("target_field", n, t.field(), "Field '" + t.field() + "' is optional, so '" + n.name() + "' may have nobody to go to.");
      }
    }

    void routingTable(Node n, Target t, Rule rule) {
      String name = n.name();
      if (t.field() == null || !definitions.containsKey(t.field())) {
        error("routing_field", n, "target", "The routing table of '" + name + "' reads field '" + t.field() + "', which no step defines.");
      } else if (definitions.get(t.field()).stream().noneMatch(Field::required)) {
        error("routing_field", n, t.field(), "The routing table of '" + name + "' reads optional field '" + t.field() + "'.");
      }
      if (t.defaultRow() == null) {
        error("routing_default", n, "target", "The routing table of '" + name + "' has no default row, so some values would go nowhere.");
      }
      List<Target.Row> rows = new ArrayList<>(t.rows());
      if (t.defaultRow() != null) rows.add(t.defaultRow());
      for (Target.Row row : rows) {
        boolean unit = row.unitId() != null;
        boolean seat = row.seatId() != null;
        if (unit == seat) {
          error("routing_row", n, "target", "A row of the routing table of '" + name + "' must go to a unit or a seat.");
        } else if (unit && !ctx.unitIds().contains(row.unitId())) {
          error("routing_row", n, "target", "A row of the routing table of '" + name + "' goes to a unit that does not exist.");
        } else if (seat && !ctx.seatIds().contains(row.seatId())) {
          error("routing_row", n, "target", "A row of the routing table of '" + name + "' goes to a seat that does not exist.");
        }
        if (rule != null && ((rule.unitRule() && seat) || (!rule.unitRule() && unit))) {
          error("rule_target", n, "rule", "A row of the routing table of '" + name + "' does not fit the rule: "
              + (rule.unitRule() ? "a unit rule needs rows that go to units." : "a seat holder needs rows that go to seats."));
        }
      }
    }

    void notifySettings(Node n) {
      var to = BlueprintCodec.notifyTargets(n);
      if (to.isEmpty()) error("notify_target", n, "to", "'" + n.name() + "' does not say whom to tell.");
      for (Target t : to) {
        if (t.kind() == Target.Kind.SEAT && (t.seatId() == null || !ctx.seatIds().contains(t.seatId()))) {
          error("target_missing", n, "to", "'" + n.name() + "' tells a seat that does not exist.");
        } else if (t.kind() == Target.Kind.UNIT && (t.unitId() == null || !ctx.unitIds().contains(t.unitId()))) {
          error("target_missing", n, "to", "'" + n.name() + "' tells a unit that does not exist.");
        } else if (t.kind() != Target.Kind.SEAT && t.kind() != Target.Kind.UNIT) {
          error("notify_target", n, "to", "'" + n.name() + "' can tell seats and units.");
        }
      }
    }

    void conditions(Node n) {
      for (var c : BlueprintCodec.cases(n)) {
        if (c.condition() == null || c.condition().isBlank()) continue;
        for (String why : ConditionRules.violations(c.condition())) {
          error("condition", n, c.id(), "Case '" + c.id() + "' of '" + n.name() + "': " + why + ".");
        }
        try {
          sandbox.check(c.condition());
        } catch (SandboxViolationException e) {
          error("condition", n, c.id(), "Case '" + c.id() + "' of '" + n.name() + "' is not a valid condition: " + e.getMessage());
        }
      }
    }

    // ── Contracts ─────────────────────────────────────────────────────────

    /** Fields a step returns that its holder must fill: a stage's required returns, a gate's decision. */
    Set<String> required(Node n) {
      Set<String> out = new LinkedHashSet<>();
      if (n.kind() == NodeKind.STAGE) {
        for (Field f : specs.get(n.id()).returns()) if (f.required() && f.key() != null) out.add(f.key());
      } else if (n.kind() == NodeKind.GATE) {
        out.add(n.id() + "_decision");
      }
      return out;
    }

    Set<String> written(Node n) {
      Set<String> out = new LinkedHashSet<>();
      if (n.kind() == NodeKind.STAGE) {
        for (Field f : specs.get(n.id()).returns()) if (f.key() != null) out.add(f.key());
      } else if (n.kind() == NodeKind.GATE) {
        out.add(n.id() + "_decision");
        out.add(n.id() + "_comment");
      }
      return out;
    }

    void dataflow() {
      List<String> order = topological();
      if (order == null) return;
      Map<String, Set<String>> guaranteed = new HashMap<>();
      Map<String, Map<String, Set<String>>> writers = new HashMap<>();
      for (String id : order) {
        Node n = nodes.get(id);
        List<String> preds = graph.in(id).stream().map(Edge::from).distinct().toList();
        Set<String> in = guaranteedIn(n, preds, guaranteed);
        Map<String, Set<String>> wIn = mergeWriters(preds, writers);
        if (n.kind() == NodeKind.START) {
          Set<String> g = new LinkedHashSet<>();
          Map<String, Set<String>> w = new HashMap<>();
          for (Field f : def.startForm()) {
            if (f.key() == null) continue;
            if (f.required()) g.add(f.key());
            w.computeIfAbsent(f.key(), k -> new LinkedHashSet<>()).add(n.id());
          }
          guaranteed.put(id, g);
          writers.put(id, w);
          continue;
        }
        switch (n.kind()) {
          case STAGE -> stageContract(n, in, wIn);
          case WAIT_FOR_ALL -> parallelConflicts(n, preds, writers);
          case CHOOSE_PATH -> conditionReads(n, in);
          case HAND_BACK -> handBackContract(n, in, wIn);
          default -> { }
        }
        Set<String> out = new LinkedHashSet<>(in);
        out.addAll(required(n));
        Map<String, Set<String>> wOut = new HashMap<>();
        wIn.forEach((k, v) -> wOut.put(k, new LinkedHashSet<>(v)));
        for (String key : written(n)) wOut.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(n.id());
        guaranteed.put(id, out);
        writers.put(id, wOut);
      }
    }

    /** What every way into the step has produced; a Wait for all has all its branches, so it unites them. */
    Set<String> guaranteedIn(Node n, List<String> preds, Map<String, Set<String>> guaranteed) {
      Set<String> in = null;
      for (String p : preds) {
        Set<String> g = guaranteed.get(p);
        if (in == null) in = new LinkedHashSet<>(g);
        else if (n.kind() == NodeKind.WAIT_FOR_ALL) in.addAll(g);
        else in.retainAll(g);
      }
      return in == null ? new LinkedHashSet<>() : in;
    }

    Map<String, Set<String>> mergeWriters(List<String> preds, Map<String, Map<String, Set<String>>> writers) {
      Map<String, Set<String>> merged = new HashMap<>();
      for (String p : preds) {
        writers.get(p).forEach((k, v) -> merged.computeIfAbsent(k, x -> new LinkedHashSet<>()).addAll(v));
      }
      return merged;
    }

    void stageContract(Node n, Set<String> in, Map<String, Set<String>> wIn) {
      StageSpec spec = specs.get(n.id());
      for (String need : spec.needs()) {
        List<Field> defs = definitions.get(need);
        if (defs == null) {
          error("need_unknown", n, need, "'" + n.name() + "' needs field '" + need + "', which no step defines.");
        } else if (defs.stream().noneMatch(Field::required)) {
          error("need_optional", n, need, "'" + n.name() + "' needs field '" + need
              + "', but it is optional; only required fields can be needs.");
        } else if (!in.contains(need)) {
          error("need_missing", n, need, witness(n, need), "'" + n.name() + "' needs '" + need
              + "', which is not produced before it on every path: " + String.join(" > ", witness(n, need)) + ".");
        }
      }
      for (String hint : spec.draftHints()) {
        if (!definitions.containsKey(hint)) warn("hint_unknown", n, hint, "'" + n.name() + "' hints at field '" + hint + "', which no step defines.");
      }
      for (Field f : spec.returns()) {
        if (f.key() != null && wIn.containsKey(f.key())) {
          error("written_twice", n, f.key(), witness(n, null), "Field '" + f.key() + "' is written by '" + n.name()
              + "' and also earlier on the same path, by " + names(wIn.get(f.key())) + ".");
        }
      }
      for (Target t : targetsOf(spec)) {
        if (t.field() != null && definitions.containsKey(t.field()) && !in.contains(t.field())) {
          error("target_field", n, t.field(), witness(n, t.field()), "'" + n.name() + "' reads field '" + t.field()
              + "' to find its target, but it is not filled before the stage on every path.");
        }
      }
    }

    List<Target> targetsOf(StageSpec spec) {
      return spec.target() == null ? List.of() : List.of(spec.target());
    }

    void parallelConflicts(Node wait, List<String> preds, Map<String, Map<String, Set<String>>> writers) {
      Set<String> keys = new LinkedHashSet<>();
      for (String p : preds) keys.addAll(writers.get(p).keySet());
      for (String key : keys) {
        Set<String> first = null;
        for (String p : preds) {
          Set<String> w = writers.get(p).get(key);
          if (w == null) continue;
          if (first == null) first = w;
          else if (!first.equals(w)) {
            error("parallel_same_key", wait, key, "Field '" + key + "' is returned by two stages that run side by side: "
                + names(first) + " and " + names(w) + ".");
            break;
          }
        }
      }
    }

    void conditionReads(Node choose, Set<String> in) {
      for (var c : BlueprintCodec.cases(choose)) {
        if (c.condition() == null) continue;
        for (var read : ConditionRules.reads(c.condition())) {
          boolean start = read.root().equals("start");
          List<Field> defs = definitions.get(read.key());
          boolean inStart = def.startForm().stream().anyMatch(f -> read.key().equals(f.key()));
          if (start && !inStart) {
            warn("condition_field", choose, read.key(), "Case '" + c.id() + "' reads start." + read.key() + ", which the start form does not have.");
          } else if (!start && defs == null) {
            warn("condition_field", choose, read.key(), "Case '" + c.id() + "' reads record." + read.key() + ", which no step returns.");
          } else if (!start && !in.contains(read.key())) {
            warn("condition_field", choose, read.key(), "Case '" + c.id() + "' reads record." + read.key()
                + ", which may not be filled yet on every path.");
          }
        }
      }
    }

    void handBackContract(Node n, Set<String> in, Map<String, Set<String>> wIn) {
      for (Field f : def.handBack()) {
        if (f.key() == null) continue;
        List<Field> defs = definitions.get(f.key());
        if (f.required()) {
          if (defs == null) {
            error("hand_back_missing", n, f.key(), witness(n, f.key()), "The hand-back promises '" + f.key()
                + "', but no step produces it.");
          } else if (!in.contains(f.key())) {
            error("hand_back_missing", n, f.key(), witness(n, f.key()), "The hand-back promises '" + f.key()
                + "', but the path " + String.join(" > ", witness(n, f.key())) + " can finish without it.");
          }
        } else if (defs == null) {
          warn("hand_back_unproduced", n, f.key(), "The optional hand-back field '" + f.key() + "' is never produced.");
        }
        if (defs != null && defs.stream().noneMatch(d -> d.type() == f.type())) {
          warn("hand_back_type", n, f.key(), "The hand-back lists '" + f.key() + "' as " + f.type() + ", but the step that produces it uses another type.");
        }
      }
    }

    /** Every fork must lead to a Wait for all or the end; a path that dies is already an error above. */
    void forks() {
      for (Node n : graph.nodes()) {
        if (n.kind() != NodeKind.SIDE_BY_SIDE) continue;
        for (Edge e : graph.out(n.id())) {
          boolean meets = forward(e.to()).stream().map(nodes::get)
              .anyMatch(x -> x.kind() == NodeKind.WAIT_FOR_ALL || x.kind() == NodeKind.HAND_BACK);
          if (!meets) error("fork", n, null, "A path from '" + n.name() + "' reaches neither a Wait for all nor a Hand back.");
        }
      }
    }

    // ── Paths ─────────────────────────────────────────────────────────────

    /**
     * One path from Start to the step along which {@code key} is not produced (or, with a null key,
     * any path), as step names, for errors that must say which path.
     */
    List<String> witness(Node target, String key) {
      Node start = graph.start();
      List<String> path = new ArrayList<>();
      if (search(start.id(), target.id(), key, new HashSet<>(), path)) return path;
      List<String> fallback = new ArrayList<>();
      fallback.add(start.name());
      fallback.add(target.name());
      return fallback;
    }

    boolean search(String at, String target, String key, Set<String> seen, List<String> path) {
      Node n = nodes.get(at);
      path.add(n.name());
      if (at.equals(target)) return true;
      if (seen.add(at) && !(key != null && producesOnPath(n, key))) {
        for (Edge e : graph.out(at)) if (search(e.to(), target, key, seen, path)) return true;
      }
      path.remove(path.size() - 1);
      return false;
    }

    boolean producesOnPath(Node n, String key) {
      if (n.kind() == NodeKind.START) return def.startForm().stream().anyMatch(f -> key.equals(f.key()) && f.required());
      return required(n).contains(key);
    }

    String names(Collection<String> ids) {
      List<String> out = new ArrayList<>();
      for (String id : ids) out.add("'" + (nodes.containsKey(id) ? nodes.get(id).name() : id) + "'");
      return String.join(" and ", out);
    }
  }
}
