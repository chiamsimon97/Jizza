package com.jizza.engine.api.workflow.graph;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A browser recording that repeats steps for each item of a list ("Repeat for each invoice") is
 * saved as two workflows: the recording, whose For each step is marked {@code recordedEach}, and
 * the steps it repeats, whose Start step carries the same mark. The repeated steps are part of the
 * recording, not a module of their own: lists leave them out, deleting the recording deletes them,
 * and they run unattended exactly when the recording does (the For each step pins their graph's
 * fingerprint, so a change to them alone is not covered by the recording's approval).
 */
public final class RecordedLoops {

  /** On a recording's For each step, and on the Start step of the steps it repeats. */
  public static final String MARK = "recordedEach";
  /** On the For each step: the fingerprint of the repeated steps' graph it was saved with. */
  public static final String FINGERPRINT = "childFingerprint";

  private RecordedLoops() {}

  /** Whether {@code graph} is the steps a recording repeats for each item. */
  public static boolean isLoopChild(JsonNode graph) {
    if (graph == null) return false;
    for (JsonNode node : graph.path("nodes")) {
      if ("TRIGGER".equals(node.path("type").asText())) {
        return node.path("config").path(MARK).asBoolean(false);
      }
    }
    return false;
  }

  /** The workflows a recording's For each steps repeat, in graph order. */
  public static List<UUID> children(JsonNode graph) {
    List<UUID> out = new ArrayList<>();
    if (graph == null) return out;
    for (JsonNode node : graph.path("nodes")) {
      if (!"FOR_EACH".equals(node.path("type").asText())
          || !node.path("config").path(MARK).asBoolean(false)) {
        continue;
      }
      try {
        UUID id = UUID.fromString(node.path("config").path("workflowId").asText(""));
        if (!out.contains(id)) out.add(id);
      } catch (IllegalArgumentException ignored) {
        // names no workflow
      }
    }
    return out;
  }

  /**
   * Whether a recording's step {@code node} runs {@code child} with the graph it was saved with,
   * so the child runs under the recording's own approval.
   */
  public static boolean covers(WorkflowNode node, UUID child, String childFingerprint) {
    if (node == null || node.type() != com.jizza.engine.api.enums.NodeType.FOR_EACH
        || node.config() == null || child == null || childFingerprint == null) {
      return false;
    }
    JsonNode config = node.config();
    return config.path(MARK).asBoolean(false)
        && child.toString().equals(config.path("workflowId").asText(""))
        && childFingerprint.equals(config.path(FINGERPRINT).asText(null));
  }
}
