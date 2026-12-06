package com.jizza.engine.api.workflow.graph;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.enums.NodeType;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Branch paths on browser steps.
 *
 * <p>A <b>side path</b> belongs to a whole step or to one field inside it (a column of
 * {@code browser.fillRows}, a field of {@code browser.fillForm} or {@code browser.fillLayer}). It
 * handles something setting that field sets off, such as a confirmation popup, then comes back to
 * the step, which carries on. The step lists its side paths in {@code config.paths}; each starts at
 * an edge marked {@code "path:<id>"} and goes on along plain edges to a step with no way out. The
 * device runs its steps inside the step's own command, so they are browser steps only.
 *
 * <p>A <b>choice path</b> is the way out of a choice step ({@code browser.clickOneOf},
 * {@code selectOption}, {@code selectRadio}, {@code chooseOption}) for one of its choices, marked
 * {@code "choice:<name>"} and listed in {@code config.choicePaths}. The run takes it when the step
 * chose that option; any other choice takes the usual way out.
 *
 * <p>An <b>async sub wire</b> ({@code "async:<id>"}, listed in {@code config.asyncPaths}) may leave
 * any step but Start and End: when the step finishes (and, with a {@code choice}, only when the step
 * chose it) it starts a sub thread that nothing on the main line waits for. It holds no browser
 * steps: the main line goes on using the run's browser, and two threads can't share a tab.
 *
 * <p>Which path runs is decided by what the page did, never by AI.
 */
public final class PathSteps {
  public static final String SIDE = "path:";
  public static final String CHOICE = "choice:";
  /** An async sub wire: starts a sub thread that nothing waits for. */
  public static final String ASYNC = "async:";
  public static final int DEFAULT_WAIT_MS = 2_000;
  public static final int MAX_WAIT_MS = 10_000;
  public static final int MAX_PATHS = 30;
  public static final int MAX_PATH_STEPS = 20;
  private static final Pattern ID = Pattern.compile("[a-z][a-z0-9_-]{0,39}");

  /** Each choice action and where its result names what it chose. */
  private static final Map<String, String[]> CHOSEN = Map.of(
      "browser.clickOneOf", new String[] {"clicked"},
      "browser.selectOption", new String[] {"selected"},
      "browser.selectRadio", new String[] {"selected/value", "selected/label", "selected"},
      "browser.chooseOption", new String[] {"chosen"});

  private PathSteps() {}

  /** One side path as the step lists it. */
  /**
   * @param waits false for an async side path: the browser runs its steps in the background, in
   *              the same tab, and the step goes on (config {@code "wait": false})
   */
  public record SidePath(String id, String field, String value, String on, int waitMs,
                         String label, boolean waits, boolean before) {
    public boolean always() { return "always".equals(on); }

    /** What the person calls it: its label, else its field, else "the step". */
    public String name() {
      if (label != null && !label.isBlank()) return label;
      return field == null ? "the step" : field;
    }
  }

  /** One async sub wire as the step lists it. */
  public record AsyncPath(String id, String choice, String label) {
    public String name() {
      if (label != null && !label.isBlank()) return label;
      return choice == null ? "the step" : choice;
    }
  }

  /** The step's async sub wires, in order; entries without a usable id are left out. */
  public static List<AsyncPath> asyncPaths(WorkflowNode node) {
    List<AsyncPath> out = new ArrayList<>();
    if (node == null || node.config() == null || node.type() == NodeType.TRIGGER
        || node.type() == NodeType.END) {
      return out;
    }
    for (JsonNode p : node.config().path("asyncPaths")) {
      String id = p.path("id").asText("").strip();
      if (validId(id)) out.add(new AsyncPath(id, text(p.get("choice")), text(p.get("label"))));
    }
    return out;
  }

  public static boolean isAsyncEdge(WorkflowEdge edge) {
    return edge != null && edge.branch() != null && edge.branch().startsWith(ASYNC);
  }

  public static String asyncId(WorkflowEdge edge) {
    return isAsyncEdge(edge) ? edge.branch().substring(ASYNC.length()) : null;
  }

  /** The steps of one async sub wire, in order (see {@link #chain}). */
  public static List<WorkflowNode> asyncChain(WorkflowGraph graph, String stepId, String pathId) {
    return line(graph, stepId, ASYNC + pathId);
  }

  /** Every step on some async sub wire. */
  public static Set<String> asyncPathStepIds(WorkflowGraph graph) {
    Set<String> out = new LinkedHashSet<>();
    for (WorkflowEdge edge : graph.edges()) {
      if (!isAsyncEdge(edge)) continue;
      for (WorkflowNode node : asyncChain(graph, edge.from(), asyncId(edge))) out.add(node.id());
    }
    return out;
  }

  /**
   * Whether an async sub wire of {@code node} starts now that the step is done: always, or with a
   * choice only when the step chose it.
   */
  public static boolean asyncFires(WorkflowNode node, AsyncPath path, JsonNode output) {
    if (path.choice() == null) return true;
    return same(path.choice(), chosen(node, output));
  }

  public static boolean isBrowserStep(WorkflowNode node) {
    return node != null && node.type() == NodeType.DEVICE_ACTION && node.config() != null
        && node.config().path("action").asText("").startsWith("browser.");
  }

  public static boolean isChoiceStep(WorkflowNode node) {
    return node != null && node.type() == NodeType.DEVICE_ACTION && node.config() != null
        && CHOSEN.containsKey(node.config().path("action").asText(""));
  }

  public static boolean validId(String id) { return id != null && ID.matcher(id).matches(); }

  /** The step's side paths, in order; entries without a usable id are left out. */
  public static List<SidePath> sidePaths(WorkflowNode node) {
    List<SidePath> out = new ArrayList<>();
    if (!isBrowserStep(node)) return out;
    for (JsonNode p : node.config().path("paths")) {
      String id = p.path("id").asText("").strip();
      if (!validId(id)) continue;
      String field = text(p.get("field"));
      String value = text(p.get("value"));
      String on = "always".equals(p.path("on").asText("")) ? "always" : "popup";
      int wait = p.path("waitMs").canConvertToInt()
          ? Math.max(0, Math.min(MAX_WAIT_MS, p.path("waitMs").asInt())) : DEFAULT_WAIT_MS;
      boolean waits = !p.path("wait").isBoolean() || p.get("wait").asBoolean();
      boolean before = "before".equals(p.path("when").asText(""));
      // Before its field is set there is no pop-up to watch for: it runs every time (for its value).
      if (before) on = "always";
      out.add(new SidePath(id, field, value, on, wait, text(p.get("label")), waits, before));
    }
    return out;
  }

  /** The choices that have a way out of their own, by name. */
  public static List<String> choicePaths(WorkflowNode node) {
    Set<String> out = new LinkedHashSet<>();
    if (!isChoiceStep(node)) return new ArrayList<>(out);
    for (JsonNode c : node.config().path("choicePaths")) {
      String name = c.asText("").strip();
      if (!name.isEmpty()) out.add(name);
    }
    return new ArrayList<>(out);
  }

  public static boolean isSideEdge(WorkflowEdge edge) {
    return edge != null && edge.branch() != null && edge.branch().startsWith(SIDE);
  }

  public static boolean isChoiceEdge(WorkflowEdge edge) {
    return edge != null && edge.branch() != null && edge.branch().startsWith(CHOICE);
  }

  public static String sideId(WorkflowEdge edge) {
    return isSideEdge(edge) ? edge.branch().substring(SIDE.length()) : null;
  }

  public static String choiceName(WorkflowEdge edge) {
    return isChoiceEdge(edge) ? edge.branch().substring(CHOICE.length()) : null;
  }

  /**
   * The steps of one side path, in order: from the edge marked with its id along plain edges until
   * a step with no way out. Stops (without looping) at anything that isn't a straight line; the
   * validator refuses those.
   */
  public static List<WorkflowNode> chain(WorkflowGraph graph, String stepId, String pathId) {
    return line(graph, stepId, SIDE + pathId);
  }

  private static List<WorkflowNode> line(WorkflowGraph graph, String stepId, String branch) {
    List<WorkflowNode> out = new ArrayList<>();
    String next = graph.outgoing(stepId).stream()
        .filter(e -> branch.equals(e.branch())).map(WorkflowEdge::to)
        .findFirst().orElse(null);
    Set<String> seen = new LinkedHashSet<>();
    while (next != null && seen.add(next) && out.size() <= MAX_PATH_STEPS) {
      WorkflowNode node = graph.node(next).orElse(null);
      if (node == null) break;
      out.add(node);
      List<WorkflowEdge> onward = graph.outgoing(next);
      next = onward.size() == 1 && onward.get(0).branch() == null ? onward.get(0).to() : null;
    }
    return out;
  }

  /** Every step that is on some side path: they run inside their step's command, not on their own. */
  public static Set<String> sidePathStepIds(WorkflowGraph graph) {
    Set<String> out = new LinkedHashSet<>();
    for (WorkflowEdge edge : graph.edges()) {
      if (!isSideEdge(edge)) continue;
      for (WorkflowNode node : chain(graph, edge.from(), sideId(edge))) out.add(node.id());
    }
    return out;
  }

  /** What a choice step chose, from its result; null when it says nothing. */
  public static String chosen(WorkflowNode node, JsonNode output) {
    if (!isChoiceStep(node) || output == null) return null;
    for (String path : CHOSEN.get(node.config().path("action").asText(""))) {
      JsonNode at = output;
      for (String part : path.split("/")) at = at.path(part);
      if (at.isValueNode() && !at.asText("").isBlank()) return at.asText().strip();
    }
    return null;
  }

  /** The choice path a choice step takes for what it chose, by its name as wired; null for the usual way. */
  public static String choiceTaken(WorkflowNode node, List<WorkflowEdge> outgoing, JsonNode output) {
    String chose = chosen(node, output);
    if (chose == null) return null;
    for (WorkflowEdge edge : outgoing) {
      String name = choiceName(edge);
      if (name != null && same(name, chose)) return name;
    }
    return null;
  }

  public static boolean same(String a, String b) {
    return a != null && b != null
        && a.strip().toLowerCase(Locale.ROOT).equals(b.strip().toLowerCase(Locale.ROOT));
  }

  private static String text(JsonNode node) {
    if (node == null || node.isNull() || node.isMissingNode()) return null;
    String s = node.asText("").strip();
    return s.isEmpty() ? null : s;
  }
}
