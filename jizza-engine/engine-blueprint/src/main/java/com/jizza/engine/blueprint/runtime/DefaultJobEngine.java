package com.jizza.engine.blueprint.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.BlueprintGraph;
import com.jizza.engine.api.blueprint.BlueprintGraph.Edge;
import com.jizza.engine.api.blueprint.BlueprintGraph.Node;
import com.jizza.engine.api.blueprint.Field;
import com.jizza.engine.api.blueprint.FieldType;
import com.jizza.engine.api.blueprint.JobEngine;
import com.jizza.engine.api.blueprint.NodeKind;
import com.jizza.engine.api.error.SandboxViolationException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.workflow.sandbox.JexlSandbox;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The job runtime's state machine (spec 5.3, 2.6). Deterministic: the route, the tokens and the
 * values decide everything. See {@link JobEngine} for what the tokens mean.
 */
@Component
public class DefaultJobEngine implements JobEngine {

  private final JexlSandbox sandbox;

  public DefaultJobEngine(JexlSandbox sandbox) {
    this.sandbox = sandbox;
  }

  @Override
  public Advance begin(Input in) {
    Run run = new Run(in);
    run.leave(run.start());
    return run.advance();
  }

  @Override
  public Advance finished(Input in, String nodeId) {
    Run run = new Run(in);
    Node node = run.nodes.get(nodeId);
    if (node == null || !node.kind().human()) throw new ValidationException("'" + nodeId + "' is not a stage or gate.");
    run.leave(node);
    return run.advance();
  }

  @Override
  public Advance resend(Input in) {
    Run run = new Run(in);
    run.awaitingPoster = false;
    run.leave(run.start());
    return run.advance();
  }

  @Override
  public SendBack sendBack(Input in, String senderId, String targetId) {
    Run run = new Run(in);
    Node sender = run.nodes.get(senderId);
    boolean toStart = BlueprintGraph.START_TARGET.equals(targetId);
    Node target = toStart ? null : run.nodes.get(targetId);
    if (sender == null || !sender.kind().human() || (!toStart && (target == null || !target.kind().human()))) {
      throw new ValidationException("That send back does not go between stages.");
    }
    Set<String> back = run.backward(senderId);
    Set<String> segment = new HashSet<>();
    if (toStart) {
      segment.addAll(back);
      segment.remove(run.start().id());
    } else {
      Set<String> forward = run.forward(targetId);
      for (String id : back) if (forward.contains(id)) segment.add(id);
    }
    List<String> ordered = new ArrayList<>();
    for (Node n : in.graph().nodes()) if (segment.contains(n.id())) ordered.add(n.id());
    List<String> blocked = new ArrayList<>();
    for (String id : ordered) {
      Node n = run.nodes.get(id);
      if (n.kind().human() && run.attempts.getOrDefault(id, 0) >= BlueprintCodec.stage(n).maxAttempts()) {
        blocked.add(id);
      }
    }
    // Clear the lines that carry the re-run: those inside the segment, those the sender leaves, and
    // a Choose path's, which is decided again. Lines of other side-by-side paths keep their results.
    Set<String> clearFrom = new HashSet<>(segment);
    if (toStart) clearFrom.add(run.start().id());
    for (Edge e : in.graph().edges()) {
      if (!clearFrom.contains(e.from())) continue;
      boolean inside = segment.contains(e.to());
      boolean choose = run.nodes.get(e.from()).kind() == NodeKind.CHOOSE_PATH;
      if (inside || e.from().equals(senderId) || choose || (toStart && e.from().equals(run.start().id()))) {
        run.edges.remove(JobEngine.key(e));
      }
    }
    for (String id : segment) if (run.nodes.get(id).kind() == NodeKind.CHOOSE_PATH) run.chosen.remove(id);
    if (toStart) {
      run.awaitingPoster = true;
    } else {
      run.enter(target);
    }
    return new SendBack(ordered, blocked, run.advance());
  }

  /** One transition, on copies of the tokens. */
  private final class Run {
    final Input in;
    final Map<String, Node> nodes;
    final Map<String, String> edges;
    final Map<String, String> chosen;
    final Map<String, Integer> attempts;
    final List<Effect> effects = new ArrayList<>();
    boolean awaitingPoster;

    Run(Input in) {
      this.in = in;
      this.nodes = in.graph().byId();
      this.edges = new LinkedHashMap<>(in.tokens().edges());
      this.chosen = new LinkedHashMap<>(in.tokens().chosen());
      this.attempts = new HashMap<>(in.attempts() == null ? Map.of() : in.attempts());
      this.awaitingPoster = in.tokens().awaitingPoster();
    }

    Advance advance() {
      return new Advance(new Tokens(edges, chosen, awaitingPoster), List.copyOf(effects));
    }

    Node start() {
      return in.graph().start();
    }

    void leave(Node n) {
      for (Edge e : in.graph().out(n.id())) arrive(e);
    }

    void arrive(Edge e) {
      edges.put(JobEngine.key(e), DONE);
      Node to = nodes.get(e.to());
      switch (to.kind()) {
        case STAGE, GATE -> enter(to);
        case NOTIFY -> {
          effects.add(new Notify(to.id()));
          leave(to);
        }
        case CHOOSE_PATH -> choose(to);
        case SIDE_BY_SIDE -> {
          for (Edge out : in.graph().out(to.id())) if (!edges.containsKey(JobEngine.key(out))) arrive(out);
        }
        case WAIT_FOR_ALL -> wait(to);
        case HAND_BACK -> effects.add(new Complete(to.id()));
        case START -> { }
      }
    }

    void enter(Node n) {
      int attempt = attempts.merge(n.id(), 1, Integer::sum);
      effects.add(new Enter(n.id(), attempt));
    }

    void choose(Node n) {
      String branch = BlueprintGraph.ELSE;
      String note = null;
      Map<String, Object> vars = variables();
      for (BlueprintCodec.Case c : BlueprintCodec.cases(n)) {
        try {
          JsonNode result = sandbox.evaluate(c.condition(), vars);
          if (result != null && result.asBoolean(false)) {
            branch = c.id();
            break;
          }
        } catch (SandboxViolationException e) {
          // A condition that cannot be read (a missing value in strict mode) counts as false.
          note = "Case '" + c.id() + "' could not be read (" + e.getMessage() + ") and counted as false.";
        }
      }
      chosen.put(n.id(), branch);
      effects.add(new Chose(n.id(), branch, note));
      for (Edge e : in.graph().out(n.id())) {
        if (branch.equals(e.branch())) arrive(e);
        else kill(e);
      }
    }

    /** A line whose path will not be taken: a Wait for all counts it as finished. */
    void kill(Edge e) {
      String key = JobEngine.key(e);
      if (edges.containsKey(key)) return;
      edges.put(key, DEAD);
      Node to = nodes.get(e.to());
      if (to.kind() == NodeKind.WAIT_FOR_ALL) {
        wait(to);
      } else if (in.graph().in(to.id()).stream().allMatch(x -> DEAD.equals(edges.get(JobEngine.key(x))))) {
        for (Edge out : in.graph().out(to.id())) kill(out);
      }
    }

    void wait(Node w) {
      List<Edge> incoming = in.graph().in(w.id());
      for (Edge e : incoming) if (!edges.containsKey(JobEngine.key(e))) return;
      Edge out = in.graph().out(w.id()).get(0);
      if (edges.containsKey(JobEngine.key(out))) return;
      boolean any = incoming.stream().anyMatch(e -> DONE.equals(edges.get(JobEngine.key(e))));
      if (any) arrive(out);
      else kill(out);
    }

    Set<String> forward(String from) {
      Set<String> seen = new HashSet<>();
      Deque<String> work = new ArrayDeque<>(List.of(from));
      while (!work.isEmpty()) {
        String id = work.pop();
        if (!seen.add(id)) continue;
        for (Edge e : in.graph().out(id)) work.push(e.to());
      }
      return seen;
    }

    Set<String> backward(String from) {
      Set<String> seen = new HashSet<>();
      Deque<String> work = new ArrayDeque<>(List.of(from));
      while (!work.isEmpty()) {
        String id = work.pop();
        if (!seen.add(id)) continue;
        for (Edge e : in.graph().in(id)) work.push(e.from());
      }
      return seen;
    }

    // ── Conditions read start.*, record.* and job.priority, with an empty value for what is not filled ──

    Map<String, Object> variables() {
      Map<String, Field> declared = new LinkedHashMap<>();
      for (Field f : in.startForm()) if (f.key() != null) declared.put(f.key(), f);
      for (Node n : in.graph().nodes()) {
        if (n.kind() == NodeKind.STAGE) for (Field f : BlueprintCodec.stage(n).returns()) if (f.key() != null) declared.put(f.key(), f);
      }
      Map<String, Object> vars = new HashMap<>();
      vars.put("start", values(in.startValues(), declared));
      vars.put("record", values(in.record(), declared));
      vars.put("job", Map.of("priority", in.priority() == null ? "normal" : in.priority()));
      return vars;
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> values(JsonNode json, Map<String, Field> declared) {
      Map<String, Object> out = new LinkedHashMap<>();
      for (var f : declared.entrySet()) out.put(f.getKey(), empty(f.getValue().type()));
      if (json != null && json.isObject()) {
        Map<String, Object> given = Json.mapper().convertValue(json, Map.class);
        out.putAll(given);
      }
      return out;
    }

    Object empty(FieldType type) {
      if (type == null) return "";
      if (type.numeric()) return 0;
      if (type == FieldType.TEXT_LIST) return List.of();
      return "";
    }
  }
}
