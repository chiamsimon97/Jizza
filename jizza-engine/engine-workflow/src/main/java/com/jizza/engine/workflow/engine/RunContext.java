package com.jizza.engine.workflow.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.util.Json;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The serialized saga state stored in {@code workflow_runs.context}.
 *
 * <p>Everything a run needs to continue lives here, which is what makes resumption after a restart
 * possible: a fresh process reads the row and knows exactly as much as the one that died.
 *
 * <pre>
 * {
 *   "input":        { ... },              // what started the run
 *   "nodes":        { "nodeId": output }, // each completed node's result
 *   "instructions": { "nodeId": "text" }, // answers to intervention nodes
 *   "branch":       { "nodeId": "true" }, // which outlet a branch took
 *   "pausedFor":    "instruction",        // or "permission"
 *   "pausedNode":   "nodeId",
 *   "approvals":    { "nodeId": true }, // steps the user approved after a pause
 *   "trail":        ["nodeId"],         // steps that finished, in order (for going back)
 *   "asked":        ["nodeId"],         // steps that stopped to ask the person
 *
 *   "ready":    ["nodeId"],                       // steps that can run now, in order
 *   "parked":   { "nodeId": { "reason": "timer", "wakeAt": "..." } },
 *                                                 // steps waiting on a time, child runs or a person
 *   "arrivals": { "nodeId": { "fromId": true } }, // which incoming paths reached a step
 *                                                 // (false: a branch went the other way)
 *   "state":    { "nodeId": { ... } },            // a step's own bookkeeping between attempts
 *   "joinDeadlines": { "joinId": "..." },         // when a join stops waiting (its timer runs
 *                                                 // from the first path that reaches it)
 *   "abandoned": { "nodeId": "joinId" },          // steps a timed-out join stopped waiting for
 *   "result":   { ... },                          // what the run produced, for a parent run
 *   "parent":   { "runId": "...", "nodeId": "..." },
 *   "browser":  { "deviceId": "...", "sessionId": "...", "opened": true },
 *                                                 // browser affinity; inherited sessions are not owned
 *   "depth":    0,                                // how deep in sub-workflows this run is
 *   "stepOverrides": { "nodeId": [...] },         // settings replaced for this run (a form)
 *   "picks":    { "nodeId": [ { "list": "Trains", "source": "{{ input.trains }}", "value": "..." } ] },
 *                                                 // what each list step chose, for later steps
 *   "legacy":   true                              // started before parallel paths existed
 * }
 * </pre>
 *
 * <p>The frontier ({@code ready} and {@code parked}) is what lets several paths be in flight at
 * once: a path parked on a wait or a question does not hold up the others.
 */
public final class RunContext {

  public record Browser(java.util.UUID deviceId, java.util.UUID workspaceId, String sessionId,
                        boolean opened) {
    public Browser(java.util.UUID deviceId, String sessionId, boolean opened) {
      this(deviceId, null, sessionId, opened);
    }
  }

  private final ObjectNode root;

  private RunContext(ObjectNode root) {
    this.root = root;
  }

  public static RunContext of(JsonNode existing) {
    ObjectNode node = existing != null && existing.isObject()
        ? ((ObjectNode) existing).deepCopy() : Json.obj();
    if (!node.has("nodes")) node.putObject("nodes");
    if (!node.has("instructions")) node.putObject("instructions");
    if (!node.has("branch")) node.putObject("branch");
    return new RunContext(node);
  }

  public static RunContext start(JsonNode input) {
    RunContext context = of(null);
    context.root.set("input", input == null ? Json.obj() : input);
    return context;
  }

  public JsonNode toJson() { return root; }

  /** Settings of this run's steps replaced for this run only; see {@link StepOverrides}. */
  public JsonNode stepOverrides() { return root.path("stepOverrides"); }

  public void setStepOverrides(JsonNode overrides) {
    if (overrides != null && overrides.isObject() && !overrides.isEmpty()) {
      root.set("stepOverrides", overrides);
    }
  }

  public JsonNode input() { return root.path("input"); }

  public JsonNode outputOf(String nodeId) { return root.path("nodes").path(nodeId); }

  public void recordOutput(String nodeId, JsonNode output) {
    ((ObjectNode) root.get("nodes")).set(nodeId, output == null ? Json.obj() : output);
  }

  public void recordBranch(String nodeId, String outlet) {
    ((ObjectNode) root.get("branch")).put(nodeId, outlet);
  }

  public String branchOf(String nodeId) {
    JsonNode value = root.path("branch").path(nodeId);
    return value.isTextual() ? value.asText() : null;
  }

  public void recordInstruction(String nodeId, String instruction) {
    ((ObjectNode) root.get("instructions")).put(nodeId, instruction);
  }

  public String instructionFor(String nodeId) {
    JsonNode value = root.path("instructions").path(nodeId);
    return value.isTextual() ? value.asText() : null;
  }

  public void pause(String reason, String nodeId) {
    root.put("pausedFor", reason);
    root.put("pausedNode", nodeId);
  }

  /**
   * Records that the user approved the action this step paused for, so running the step again
   * goes ahead instead of asking a second time. It covers this step of this run only.
   */
  public void recordApproval(String nodeId) {
    ObjectNode approvals = root.has("approvals") && root.get("approvals").isObject()
        ? (ObjectNode) root.get("approvals") : root.putObject("approvals");
    approvals.put(nodeId, true);
  }

  public boolean approved(String nodeId) {
    return root.path("approvals").path(nodeId).asBoolean(false);
  }

  /**
   * Values the person set on the approval card for this step (a field they changed, or one that
   * was empty), kept as plain values the step applies over its own.
   */
  public void recordApprovedInputs(String nodeId, JsonNode inputs) {
    ObjectNode edits = root.has("approvedInputs") && root.get("approvedInputs").isObject()
        ? (ObjectNode) root.get("approvedInputs") : root.putObject("approvedInputs");
    // A step can ask more than once (the site refused the form, the item is gone): later changes
    // add to earlier ones rather than undo them.
    if (edits.path(nodeId).isObject()) ((ObjectNode) edits.get(nodeId)).setAll((ObjectNode) inputs.deepCopy());
    else edits.set(nodeId, inputs.deepCopy());
  }

  public JsonNode approvedInputs(String nodeId) {
    JsonNode value = root.path("approvedInputs").path(nodeId);
    return value.isObject() ? value : null;
  }

  public void clearPause() {
    root.remove("pausedFor");
    root.remove("pausedNode");
  }

  public String pausedFor() {
    return root.path("pausedFor").isTextual() ? root.get("pausedFor").asText() : null;
  }

  public String pausedNode() {
    return root.path("pausedNode").isTextual() ? root.get("pausedNode").asText() : null;
  }

  // ── the frontier: which steps can run, and which are waiting ─────────────

  /** Whether the run already tracks its frontier; runs from before parallel paths do not. */
  public boolean hasFrontier() { return root.has("ready"); }

  /**
   * Starts tracking a run that predates the frontier, from the one step it was on. Such a run
   * keeps the old rule that a step runs when the first path reaches it, because paths its
   * branches skipped were never recorded.
   */
  public void startFrontier(String nodeId, boolean legacy) {
    ArrayNode ready = root.putArray("ready");
    if (nodeId != null) ready.add(nodeId);
    root.putObject("parked");
    root.putObject("arrivals");
    if (legacy) root.put("legacy", true);
  }

  public boolean legacy() { return root.path("legacy").asBoolean(false); }

  public List<String> ready() {
    List<String> ids = new ArrayList<>();
    root.path("ready").forEach(n -> ids.add(n.asText()));
    return ids;
  }

  public void enqueue(String nodeId) {
    ArrayNode ready = readyArray();
    for (JsonNode n : ready) if (n.asText().equals(nodeId)) return;
    ready.add(nodeId);
  }

  public void dequeue(String nodeId) {
    ArrayNode ready = readyArray();
    for (int i = ready.size() - 1; i >= 0; i--) {
      if (ready.get(i).asText().equals(nodeId)) ready.remove(i);
    }
  }

  private ArrayNode readyArray() {
    return root.has("ready") && root.get("ready").isArray()
        ? (ArrayNode) root.get("ready") : root.putArray("ready");
  }

  /** A step that cannot go on yet. {@code wakeAt} is set for a timer, null otherwise. */
  public void park(String nodeId, String reason, Instant wakeAt) {
    dequeue(nodeId);
    ObjectNode entry = parkedObject().putObject(nodeId);
    entry.put("reason", reason);
    if (wakeAt != null) entry.put("wakeAt", wakeAt.toString());
  }

  /** Moves a parked step back to the ready list. */
  public void unpark(String nodeId) {
    parkedObject().remove(nodeId);
    enqueue(nodeId);
  }

  public boolean isParked(String nodeId) { return parkedObject().has(nodeId); }

  /** Parked step id to why it is parked. */
  public Map<String, String> parked() {
    Map<String, String> out = new LinkedHashMap<>();
    parkedObject().fields().forEachRemaining(e ->
        out.put(e.getKey(), e.getValue().path("reason").asText()));
    return out;
  }

  public Instant wakeAt(String nodeId) {
    JsonNode value = parkedObject().path(nodeId).path("wakeAt");
    return value.isTextual() ? Instant.parse(value.asText()) : null;
  }

  private ObjectNode parkedObject() {
    return root.has("parked") && root.get("parked").isObject()
        ? (ObjectNode) root.get("parked") : root.putObject("parked");
  }

  /**
   * Records that the path from {@code from} reached {@code to}, or was cut off on the way. Two
   * edges between the same pair (a branch sending both outlets to one step) count as one path,
   * live if either was.
   */
  public void arrive(String to, String from, boolean live) {
    ObjectNode arrivals = root.has("arrivals") && root.get("arrivals").isObject()
        ? (ObjectNode) root.get("arrivals") : root.putObject("arrivals");
    ObjectNode forNode = arrivals.has(to) && arrivals.get(to).isObject()
        ? (ObjectNode) arrivals.get(to) : arrivals.putObject(to);
    forNode.put(from, live || forNode.path(from).asBoolean(false));
  }

  /** Incoming step id to whether its path arrived live, for the paths that have resolved. */
  public Map<String, Boolean> arrivals(String nodeId) {
    Map<String, Boolean> out = new LinkedHashMap<>();
    root.path("arrivals").path(nodeId).fields().forEachRemaining(e ->
        out.put(e.getKey(), e.getValue().asBoolean()));
    return out;
  }

  /** The steps whose paths actually reached {@code nodeId}, in arrival order. */
  public List<String> liveInputs(String nodeId) {
    return arrivals(nodeId).entrySet().stream().filter(Map.Entry::getValue)
        .map(Map.Entry::getKey).toList();
  }

  // ── join timeouts: when a join stops waiting, and the work it left behind ─

  /** When the join gives up on the paths still missing; null while its timer has not started. */
  public Instant joinDeadline(String joinId) {
    JsonNode value = root.path("joinDeadlines").path(joinId);
    return value.isTextual() ? Instant.parse(value.asText()) : null;
  }

  /** Every join whose timer is running, by id. */
  public Map<String, Instant> joinDeadlines() {
    Map<String, Instant> out = new LinkedHashMap<>();
    root.path("joinDeadlines").fields().forEachRemaining(e -> {
      if (e.getValue().isTextual()) out.put(e.getKey(), Instant.parse(e.getValue().asText()));
    });
    return out;
  }

  public void startJoinTimer(String joinId, Instant deadline) {
    ObjectNode deadlines = root.has("joinDeadlines") && root.get("joinDeadlines").isObject()
        ? (ObjectNode) root.get("joinDeadlines") : root.putObject("joinDeadlines");
    deadlines.put(joinId, deadline.toString());
  }

  public void stopJoinTimer(String joinId) {
    if (root.path("joinDeadlines").isObject()) ((ObjectNode) root.get("joinDeadlines")).remove(joinId);
  }

  /** Records that {@code nodeId} was dropped because {@code joinId} stopped waiting for it. */
  public void abandon(String nodeId, String joinId) {
    ObjectNode abandoned = root.has("abandoned") && root.get("abandoned").isObject()
        ? (ObjectNode) root.get("abandoned") : root.putObject("abandoned");
    abandoned.put(nodeId, joinId);
  }

  /** The join that dropped this step, or null when it was not dropped. */
  public String abandonedBy(String nodeId) {
    JsonNode value = root.path("abandoned").path(nodeId);
    return value.isTextual() ? value.asText() : null;
  }

  /** Removes a step from the waiting list without making it ready again. */
  public void forgetParked(String nodeId) { parkedObject().remove(nodeId); }

  // ── a step's own bookkeeping, and what the run produced ──────────────────

  /** Scratch space a step keeps between its attempts, such as the child runs it started. */
  public ObjectNode state(String nodeId) {
    ObjectNode all = root.has("state") && root.get("state").isObject()
        ? (ObjectNode) root.get("state") : root.putObject("state");
    return all.has(nodeId) && all.get(nodeId).isObject()
        ? (ObjectNode) all.get(nodeId) : all.putObject(nodeId);
  }

  public boolean hasState(String nodeId) { return root.path("state").has(nodeId); }

  /** A step's state, read without creating it; a missing node when it has none. */
  public JsonNode peekState(String nodeId) { return root.path("state").path(nodeId); }

  /** Every run a step of this run started, as recorded in the steps' {@code children} lists. */
  public List<java.util.UUID> childRunIds() {
    List<java.util.UUID> ids = new ArrayList<>();
    root.path("state").forEach(state -> state.path("children").forEach(child -> {
      if (child.path("runId").isTextual()) {
        ids.add(java.util.UUID.fromString(child.get("runId").asText()));
      }
    }));
    return ids;
  }

  public void recordLast(String nodeId) { root.put("last", nodeId); }

  public String last() { return root.path("last").isTextual() ? root.get("last").asText() : null; }

  // ── going back: the order steps finished in, and which of them asked the person ──

  /** Records that a step finished, at the end of the run's trail (once, at its latest place). */
  public void recordTrail(String nodeId) {
    removeFrom(root.withArray("trail"), nodeId);
    root.withArray("trail").add(nodeId);
  }

  /** The steps that finished, in the order they finished. */
  public List<String> trail() {
    List<String> ids = new ArrayList<>();
    root.path("trail").forEach(n -> ids.add(n.asText()));
    return ids;
  }

  /** Records that a step stopped to ask the person (an approval card, a choice from a list). */
  public void recordAsked(String nodeId) {
    for (JsonNode n : root.withArray("asked")) if (n.asText().equals(nodeId)) return;
    root.withArray("asked").add(nodeId);
  }

  public boolean asked(String nodeId) {
    for (JsonNode n : root.path("asked")) if (n.asText().equals(nodeId)) return true;
    return false;
  }

  /**
   * Forgets what this run knew about a step, as if it had not run yet: its result, its answers,
   * its bookkeeping and its place on the frontier. The paths that reached it are kept (see
   * {@link #forgetArrivalsFrom}). Used when the person goes back to an earlier step, so that step
   * and the ones after it run again.
   */
  public void forgetStep(String nodeId) {
    for (String key : List.of("nodes", "instructions", "branch", "approvals", "approvedInputs",
        "state", "parked", "joinDeadlines", "abandoned", "picks")) {
      if (root.path(key).isObject()) ((ObjectNode) root.get(key)).remove(nodeId);
    }
    if (root.path("ready").isArray()) removeFrom((ArrayNode) root.get("ready"), nodeId);
    if (root.path("trail").isArray()) removeFrom((ArrayNode) root.get("trail"), nodeId);
    if (root.path("asked").isArray()) removeFrom((ArrayNode) root.get("asked"), nodeId);
    if (nodeId.equals(pausedNode())) clearPause();
    if (nodeId.equals(last())) root.remove("last");
  }

  /**
   * Counts that the person went back to before a step, so it runs again: what it sends a device
   * then is new, never mistaken for what it sent the first time. Kept when the step is forgotten.
   */
  public void recordRound(String nodeId) {
    root.withObject("/rounds").put(nodeId, round(nodeId) + 1);
  }

  /** How many times the run went back to before this step; 0 when it never did. */
  public int round(String nodeId) {
    return root.path("rounds").path(nodeId).asInt(0);
  }

    /**
   * Forgets the paths that came from these steps, wherever they arrived, so the steps after them
   * wait for them again. Paths from other steps (another branch into a join) still count.
   */
  public void forgetArrivalsFrom(java.util.Collection<String> from) {
    if (!root.path("arrivals").isObject()) return;
    root.get("arrivals").forEach(forNode -> {
      if (forNode.isObject()) from.forEach(((ObjectNode) forNode)::remove);
    });
  }

  private static void removeFrom(ArrayNode array, String value) {
    for (int i = array.size() - 1; i >= 0; i--) {
      if (array.get(i).asText().equals(value)) array.remove(i);
    }
  }

  public void recordResult(JsonNode result) {
    root.set("result", result == null ? Json.obj() : result);
  }

  /** What the run produced, which a parent run's step receives as its output. */
  public JsonNode result() { return root.path("result"); }

  public void recordParent(java.util.UUID parentRunId, String parentNodeId, int depth) {
    root.putObject("parent").put("runId", parentRunId.toString()).put("nodeId", parentNodeId);
    root.put("depth", depth);
  }

  public java.util.UUID parentRunId() {
    JsonNode value = root.path("parent").path("runId");
    return value.isTextual() ? java.util.UUID.fromString(value.asText()) : null;
  }

  public int depth() { return root.path("depth").asInt(0); }

  /**
   * How many copies of this run its run tree can hold at most: the product of the item counts of
   * the For each steps above it (1 for a run nobody started as a step).
   */
  public long fanOut() { return Math.max(1, root.path("fanOut").asLong(1)); }

  public void setFanOut(long fanOut) { root.put("fanOut", fanOut); }

  /** Sets a run variable, which later steps read as {@code vars.<name>}. */
  public void setVar(String name, JsonNode value) {
    ObjectNode vars = root.has("vars") && root.get("vars").isObject()
        ? (ObjectNode) root.get("vars") : root.putObject("vars");
    vars.set(name, value == null ? com.fasterxml.jackson.databind.node.NullNode.getInstance() : value);
  }

  public JsonNode vars() { return root.path("vars"); }

  /** One choice a list step made in this run: the list's name, the value mapped to it, the pick. */
  public record Pick(String nodeId, String list, String source, String value) {}

  /**
   * Keeps what a list step chose (the card it chose inside, the item it chose), so a later step
   * that chooses inside the same list, or follows it, carries the choice on instead of asking
   * again. A step that runs again replaces its own picks, which then count as the latest.
   */
  public void recordPicks(String nodeId, List<Pick> picks) {
    ObjectNode all = root.withObject("/picks");
    all.remove(nodeId);
    if (picks.isEmpty()) return;
    ArrayNode out = all.putArray(nodeId);
    for (Pick pick : picks) {
      if (pick.value() == null || pick.value().isBlank()) continue;
      ObjectNode one = out.addObject().put("value", pick.value());
      if (pick.list() != null && !pick.list().isBlank()) one.put("list", pick.list());
      if (pick.source() != null && !pick.source().isBlank()) one.put("source", pick.source());
    }
  }

  /** Every pick of this run, the earliest first; a step that ran again counts from its last run. */
  public List<Pick> picks() {
    List<Pick> out = new ArrayList<>();
    root.path("picks").fields().forEachRemaining(e -> e.getValue().forEach(p -> out.add(new Pick(
        e.getKey(), p.path("list").asText(null), p.path("source").asText(null),
        p.path("value").asText("")))));
    return out;
  }

  public Browser browser() {
    JsonNode value = root.path("browser");
    if (!value.isObject() || !value.path("deviceId").isTextual()
        || !value.path("sessionId").isTextual()) return null;
    try {
      return new Browser(java.util.UUID.fromString(value.get("deviceId").asText()),
          uuid(value.path("workspaceId")), value.get("sessionId").asText(),
          value.path("opened").asBoolean(false));
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  public void setBrowser(Browser browser) {
    if (browser == null) {
      root.remove("browser");
      return;
    }

    ObjectNode value = root.putObject("browser").put("deviceId", browser.deviceId().toString())
        .put("sessionId", browser.sessionId()).put("opened", browser.opened());
    if (browser.workspaceId() != null) value.put("workspaceId", browser.workspaceId().toString());
  }

  /**
   * The browser the person chose for this run when they started it (from chat), used by its first
   * browser step in place of whichever browser is free; null when they did not choose one.
   */
  public java.util.UUID preferredBrowser() {
    return uuid(root.path("_preferBrowser"));
  }

  public void preferBrowser(java.util.UUID deviceId) {
    if (deviceId == null) root.remove("_preferBrowser");
    else root.put("_preferBrowser", deviceId.toString());
  }

  public boolean needsNewBrowserSession() {
    return root.path("_browserNeedsNewSession").asBoolean(false);
  }

  public void requireNewBrowserSession() {
    root.put("_browserNeedsNewSession", true);
  }

  void browserSessionStarted() {
    root.remove("_browserNeedsNewSession");
  }

  void rememberOwnedBrowser(Browser browser) {
    if (browser == null || !browser.opened()) return;
    var owned = root.withArray("_browserOwned");
    for (JsonNode value : owned) {
      if (sameBrowser(value, browser.deviceId(), browser.sessionId())) return;
    }
    ObjectNode value = owned.addObject().put("deviceId", browser.deviceId().toString())
        .put("sessionId", browser.sessionId());
    if (browser.workspaceId() != null) value.put("workspaceId", browser.workspaceId().toString());
  }

  void forgetOwnedBrowser(java.util.UUID deviceId, String sessionId) {
    var owned = root.withArray("_browserOwned");
    for (int i = owned.size() - 1; i >= 0; i--) {
      if (sameBrowser(owned.get(i), deviceId, sessionId)) owned.remove(i);
    }
  }

  java.util.List<Browser> ownedBrowsers() {
    java.util.LinkedHashMap<String, Browser> browsers = new java.util.LinkedHashMap<>();
    for (JsonNode value : root.withArray("_browserOwned")) {
      java.util.UUID deviceId = uuid(value.path("deviceId"));
      if (deviceId != null && value.path("sessionId").isTextual()) {
        Browser browser = new Browser(deviceId, uuid(value.path("workspaceId")),
            value.get("sessionId").asText(), true);
        browsers.put(deviceId + ":" + browser.sessionId(), browser);
      }
    }
    Browser current = browser();
    if (current != null && current.opened()) {
      browsers.put(current.deviceId() + ":" + current.sessionId(), current);
    }
    return java.util.List.copyOf(browsers.values());
  }

  private boolean sameBrowser(JsonNode value, java.util.UUID deviceId, String sessionId) {
    return value.path("deviceId").asText().equals(deviceId.toString())
        && value.path("sessionId").asText().equals(sessionId);
  }

  private java.util.UUID uuid(JsonNode value) {
    if (!value.isTextual()) return null;
    try {
      return java.util.UUID.fromString(value.asText());
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  void recordBrowserAction(String action) { root.put("_browserLastAction", action); }

  String lastBrowserAction() {
    return root.path("_browserLastAction").isTextual()
        ? root.get("_browserLastAction").asText() : null;
  }

  boolean browserCleanupDone() { return root.path("_browserCleanupDone").asBoolean(false); }

  void recordBrowserCleanup() { root.put("_browserCleanupDone", true); }

  /** The variable bindings every expression and template in a run is evaluated against. */
  public Map<String, Object> variables() {
    Map<String, Object> variables = new HashMap<>();
    variables.put("input", Json.mapper().convertValue(input(), Object.class));
    variables.put("nodes", Json.mapper().convertValue(root.path("nodes"), Object.class));
    variables.put("instructions", Json.mapper().convertValue(root.path("instructions"), Object.class));
    variables.put("vars", root.path("vars").isObject()
        ? Json.mapper().convertValue(root.path("vars"), Object.class) : new HashMap<>());
    return variables;
  }
}
