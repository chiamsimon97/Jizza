package com.jizza.engine.workflow.nodes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.workflow.graph.PathSteps;
import com.jizza.engine.api.workflow.graph.WorkflowGraph;
import com.jizza.engine.api.workflow.graph.WorkflowNode;
import com.jizza.engine.api.util.Json;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * A browser step's side paths, put into its command: the browser runs each path's steps itself,
 * inside the step, when the field it belongs to sets something off (see {@link PathSteps}).
 */
public final class SidePaths {
  /** The command input and the result field that carry side paths. */
  public static final String PATHS = "paths";

  private SidePaths() {}

  /**
   * Adds {@code paths} to {@code inputs}: each side path with a step wired to it, its steps with
   * their inputs filled in for this run. A path with no steps yet is left out.
   *
   * @return the number of paths added
   */
  public static int attach(WorkflowGraph graph, WorkflowNode node, ObjectNode inputs,
                           Map<String, Object> variables,
                           BiFunction<JsonNode, Map<String, Object>, JsonNode> render) {
    inputs.remove(PATHS);
    if (graph == null) return 0;
    List<PathSteps.SidePath> sides = PathSteps.sidePaths(node);
    if (sides.isEmpty()) return 0;
    ArrayNode out = Json.mapper().createArrayNode();
    for (PathSteps.SidePath side : sides) {
      List<WorkflowNode> chain = PathSteps.chain(graph, node.id(), side.id());
      if (chain.isEmpty()) continue;
      ObjectNode path = out.addObject().put("id", side.id()).put("on", side.on())
          .put("waitMs", side.waitMs());
      if (side.field() != null) path.put("field", side.field());
      if (side.value() != null) path.put("value", side.value());
      if (side.label() != null) path.put("label", side.label());
      if (!side.waits()) path.put("wait", false);
      if (side.before()) path.put("when", "before");
      ArrayNode steps = path.putArray("steps");
      for (WorkflowNode step : chain) {
        JsonNode config = step.config();
        String action = config.path("action").asText("");
        JsonNode rendered = render.apply(config.path("inputs"), variables);
        ObjectNode input = rendered.isObject() ? (ObjectNode) rendered : Json.obj();
        if (inputs.hasNonNull("session") && !input.has("session")) {
          input.set("session", inputs.get("session"));
        }
        WebStepForm.normalize(action, input);
        steps.addObject().put("key", step.id()).put("action", action)
            .put("version", Math.max(1, config.path("version").asInt(1))).set("input", input);
      }
    }
    if (out.isEmpty()) return 0;
    inputs.set(PATHS, out);
    return out.size();
  }

  /** Where an async side path failed in the browser: the step and why. */
  public record Failure(String step, String error) {}

  /**
   * The first time an async side path of the step failed in this run (the browser reports it and
   * carries on), or null.
   */
  public static Failure failureOf(JsonNode parentOutput, String pathId) {
    if (parentOutput == null) return null;
    for (JsonNode ran : parentOutput.path(PATHS)) {
      if (!pathId.equals(ran.path("id").asText()) || !ran.path("error").isTextual()) continue;
      return new Failure(ran.path("failedStep").asText(null), ran.get("error").asText());
    }
    return null;
  }

  /**
   * What one side-path step did in this run, from its parent step's result: its output the last
   * time it ran, with how many times it ran; null when it never ran.
   */
  public static ObjectNode outputOf(JsonNode parentOutput, String stepId) {
    if (parentOutput == null) return null;
    JsonNode last = null;
    int times = 0;
    for (JsonNode ran : parentOutput.path(PATHS)) {
      JsonNode steps = ran.path("steps");
      if (steps.has(stepId)) {
        last = steps.get(stepId);
        times++;
      }
    }
    if (times == 0) return null;
    ObjectNode out = last != null && last.isObject() ? ((ObjectNode) last).deepCopy() : Json.obj();
    out.put("pathRuns", times);
    return out;
  }
}
