package com.jizza.engine.webauto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the reviewed steps of a recording into the graph JSON the canvas saves, so a recording
 * becomes an ordinary workflow module: a Start with the inputs the person chose, one web step per
 * kept step, a Close browser step, and an End that returns what the recording read. The browser
 * only closes because of that step: a person who wants the page left open removes it.
 *
 * <p>A desktop recording compiles the same way, without the browser steps: each step runs on the
 * PC it was recorded on.
 *
 * <p>Pure on purpose: the same steps always compile to the same graph, and nothing here talks to a
 * browser, a database or a model. A step that holds a secret never carries its value; it must name
 * a saved login before it can be saved.
 */
final class StepCompiler {

  static final String OPEN = "browser.open";
  static final String CLOSE = "browser.close";
  private static final Pattern FIELD = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");
  private static final Set<String> VALUE_FIELDS = Set.of("text", "value", "password", "secret",
      "promptText");
  static final String ASSERT = "browser.assert";
  static final String DIALOG = "browser.handleDialog";

  private StepCompiler() {}

  /**
   * A step's saved login as the action takes it. The browser agent takes the login and which of
   * its fields to type ({@code {"login","field"}}): a password box types the password, any other
   * box the username. The PC agent takes the secret's name.
   */
  static JsonNode secretInput(String ref, boolean sensitive, boolean web) {
    if (!web) return Json.mapper().getNodeFactory().textNode(ref);
    return Json.obj().put("login", ref).put("field", sensitive ? "password" : "username");
  }

  /** The saved login id of a step's {@code secretRef} input, in either shape. */
  static String secretId(JsonNode secretRef) {
    if (secretRef == null || secretRef.isNull()) return "";
    return secretRef.isObject() ? secretRef.path("login").asText("") : secretRef.asText("");
  }

  /**
   * Saves the steps a loop repeats ({@code flow.each} … {@code flow.endEach}) as a workflow of
   * their own and says what it was saved as. Called once per loop, before the steps after the
   * loop compile, so the loop's step can name the workflow it runs.
   */
  interface Children {
    Child save(String name, ObjectNode graph, JsonNode each);
  }

  /** A loop's saved steps: the workflow, its name, and the fingerprint of the graph saved. */
  record Child(UUID id, String name, String fingerprint) {}

  /**
   * @param steps the live steps in review order; each is the stored step JSON, with the person's
   *              {@code mappings} and {@code secretRef} from review
   */
  static ObjectNode compile(String startUrl, List<JsonNode> steps) {
    return compile(startUrl, steps, false);
  }

  /**
   * @param inline compile only the steps, for placing in a workflow being built: no Start or End,
   *               and a field the person made an input keeps the value that was recorded, because
   *               there is no module around it to be given one
   */
  static ObjectNode compile(String startUrl, List<JsonNode> steps, boolean inline) {
    return compile(startUrl, null, steps, inline, null, null);
  }

  /**
   * A browser recording that may repeat steps for each item of a list. Each loop's steps are
   * saved through {@code children} as a workflow named after {@code name}, and the recording
   * runs it once per item, in the same browser.
   */
  static ObjectNode compile(String startUrl, List<JsonNode> steps, String name, Children children) {
    return compile(startUrl, null, steps, false, name, children);
  }

  /**
   * A recording made in Windows apps: the same graph, but its steps are plain device steps aimed
   * at the PC it was recorded on, with no browser to open or close.
   */
  static ObjectNode compileDesktop(UUID deviceId, List<JsonNode> steps, boolean inline) {
    return compile(null, deviceId, steps, inline, null, null);
  }

  private static ObjectNode compile(String startUrl, UUID desktop, List<JsonNode> steps,
                                    boolean inline, String name, Children children) {
    boolean web = desktop == null;
    steps = withoutEmptyConditions(steps);
    Map<String, Variable> variables = scan(steps);
    Build build = new Build(desktop, inline, steps, variables, null, null);
    build.name = name;
    build.children = children;
    build.reserve(0, steps.size());

    if (!inline) build.startNode(Json.obj());

    if (web && (steps.isEmpty() || !OPEN.equals(steps.get(0).path("action").asText()))) {
      ObjectNode config = webConfig(OPEN, 2, Json.obj().put("url", startUrl));
      String id = fresh("open", build.ids, build.placed);
      build.nodes.add(node(id, "DEVICE_ACTION", "Open " + startUrl, config, build.row++));
      build.tails.to(id);
    }

    build.emit(0, steps.size());
    build.closeConditions();

    JsonNode last = lastAction(steps);
    // Closing one tab of several leaves the browser open, so the run still closes it.
    boolean closes = last != null && CLOSE.equals(last.path("action").asText())
        && !"tab".equals(last.path("input").path("what").asText());
    if (web && !inline && !closes) {
      String id = fresh("close", build.ids, build.placed);
      build.nodes.add(node(id, "DEVICE_ACTION", "Close browser",
          webConfig(CLOSE, 1, Json.obj().put("what", "session")), build.row++));
      build.tails.to(id);
    }

    if (!inline) build.endNode();
    return build.graph();
  }

  /** Where a named value is read: its place in the steps, and the loop it is in (-1: none). */
  private record Variable(int at, int loop) {}

  /** The loop a child graph is compiled for. */
  private record Loop(int number, String inputName, String itemCss) {}

  /** The name a "Read text" step gives the value it reads, or null. */
  static String variableOf(JsonNode step) {
    if (!READS_TEXT.contains(step.path("action").asText())) return null;
    String name = step.path("meta").path("variable").asText("").strip();
    return name.isEmpty() ? null : name;
  }

  /**
   * The named values of the steps, each checked once: a good name, used by one step only. A loop
   * inside another is refused here too, before anything is compiled.
   */
  private static Map<String, Variable> scan(List<JsonNode> steps) {
    Map<String, Variable> out = new LinkedHashMap<>();
    int loop = -1;
    int loops = 0;
    for (int i = 0; i < steps.size(); i++) {
      JsonNode step = steps.get(i);
      String action = step.path("action").asText();
      if (EACH.equals(action)) {
        if (loop >= 0) throw new ValidationException("A loop can't be inside another loop");
        loop = loops++;
      } else if (END_EACH.equals(action)) {
        loop = -1;
      }
      String name = variableOf(step);
      if (name == null) continue;
      if (!FIELD.matcher(name).matches()) {
        throw new ValidationException("'" + name + "' can't name a value. Use letters, numbers "
            + "and underscores, starting with a letter");
      }
      if (RESERVED_IDS.contains(name)) {
        throw new ValidationException("'" + name + "' is the name of one of the workflow's own "
            + "steps. Name the value something else");
      }
      if (out.put(name, new Variable(i, loop)) != null) {
        throw new ValidationException("Two steps read into '" + name + "'. Give each value its "
            + "own name");
      }
    }
    return out;
  }

  /**
   * One graph being compiled: the recording's own, or the steps one loop repeats. The steps are
   * the recording's whole list; each graph compiles its own stretch of it.
   */
  private static final class Build {
    final UUID desktop;
    final boolean web;
    final boolean inline;
    final List<JsonNode> steps;
    final Map<String, Variable> variables;
    final Build parent;
    final Loop loop;
    String name;
    Children children;
    final ArrayNode nodes = Json.mapper().createArrayNode();
    final ArrayNode edges = Json.mapper().createArrayNode();
    final ArrayNode inputs = Json.mapper().createArrayNode();
    final ArrayNode outputs = Json.mapper().createArrayNode();
    final Set<String> inputNames = new HashSet<>();
    final Set<String> outputNames = new HashSet<>();
    /** Inputs of the recording that the loop's steps use, given to each item's run. */
    final Set<String> forwarded = new java.util.LinkedHashSet<>();
    /** Named values read before the loop that its steps use, given to each item's run whole. */
    final Set<String> forwardedValues = new java.util.LinkedHashSet<>();
    // Node ids a step brought from the workflow it was opened from (Edit recording) stay the same,
    // so a later step's {{ nodes.step_3.text }} still finds what it reads.
    final Set<String> ids = new HashSet<>(RESERVED_IDS);
    final Set<String> placed = new HashSet<>(RESERVED_IDS);
    final Tails tails = new Tails(edges);
    // Each open condition: its branch, and once its "Otherwise" starts, where the steps run when
    // it holds ended.
    final java.util.Deque<Condition> openConditions = new java.util.ArrayDeque<>();
    int row = 1;
    int loops;
    /** The node each recorded step became, by its seq: where its paths start. */
    final Map<Integer, String> bySeq = new HashMap<>();
    /** The last step placed on each path so far, by its step and way out. */
    final Map<String, String> pathLast = new HashMap<>();
    /** Choice paths ended: their ends join the steps that follow the choice step. */
    final Map<String, List<String[]>> choiceEnds = new LinkedHashMap<>();

    Build(UUID desktop, boolean inline, List<JsonNode> steps, Map<String, Variable> variables,
          Build parent, Loop loop) {
      this.desktop = desktop;
      this.web = desktop == null;
      this.inline = inline;
      this.steps = steps;
      this.variables = variables;
      this.parent = parent;
      this.loop = loop;
    }

    int loopNumber() {
      return loop == null ? -1 : loop.number();
    }

    /**
     * Keeps the node ids the steps of this graph already have, and the names of the values they
     * read: such a step's node is named after its value, so no other step may have that id.
     */
    void reserve(int from, int to) {
      Set<String> kept = new HashSet<>();
      for (int i = from; i < to; i++) {
        JsonNode step = steps.get(i);
        if (loop == null && EACH.equals(step.path("action").asText())) {
          keep(step, kept);
          keepAt(step.path("meta").path("eachId").asText(""), kept);
          while (i + 1 < to && !END_EACH.equals(steps.get(i + 1).path("action").asText())) i++;
          continue;
        }
        if (variableOf(step) == null) keep(step, kept);
        keepAt(step.path("meta").path("branchId").asText(""), kept);
      }
      for (Map.Entry<String, Variable> variable : variables.entrySet()) {
        if (variable.getValue().loop() != loopNumber()) continue;
        if (kept.contains(variable.getKey())) {
          throw new ValidationException("'" + variable.getKey() + "' is already the name of "
              + "another step. Name the value something else");
        }
        ids.add(variable.getKey());
        outputNames.add(variable.getKey());
      }
      ids.addAll(kept);
    }

    private static void keep(JsonNode step, Set<String> kept) {
      String id = keptId(step);
      if (id != null) kept.add(id);
    }

    private static void keepAt(String id, Set<String> kept) {
      if (FIELD_ID.matcher(id).matches()) kept.add(id);
    }

    void startNode(ObjectNode config) {
      config.set("inputs", inputs);
      nodes.add(node("start", "TRIGGER", "Start", config, 0));
      tails.from("start");
    }

    void endNode() {
      nodes.add(node("end", "END", "End", Json.obj().set("outputs", outputs), row));
      tails.to("end");
    }

    ObjectNode graph() {
      ObjectNode graph = Json.obj();
      graph.set("nodes", nodes);
      graph.set("edges", edges);
      return graph;
    }

    /** A condition left open ends with the steps. */
    void closeConditions() {
      while (!openConditions.isEmpty()) {
        Condition open = openConditions.pop();
        if (open.whenHolds == null) {
          tails.add(new String[] {open.branchId, "false"});
        } else {
          open.whenHolds.forEach(tails::add);
        }
      }
    }

    void emit(int from, int to) {
      for (int i = from; i < to; i++) {
        JsonNode step = steps.get(i);
        int index = i + 1;
        String action = step.path("action").asText();
        String label = step.path("label").asText(action);

        if (EACH.equals(action)) {
          int end = i + 1;
          while (end < to && !END_EACH.equals(steps.get(end).path("action").asText())) end++;
          each(step, index, i + 1, end);
          i = end;
          continue;
        }
        if (END_EACH.equals(action)) continue;
        if (IF.equals(action)) {
          condition(step, i, label);
          continue;
        }
        if (ELSE.equals(action)) {
          // Otherwise: the steps until the end run when the condition does not hold.
          Condition open = openConditions.peek();
          if (open == null || open.whenHolds != null) continue;
          open.whenHolds = tails.open();
          open.config.put("else", true);
          tails.only(open.branchId, "false");
          continue;
        }
        if (END_IF.equals(action)) {
          Condition open = openConditions.poll();
          if (open == null) continue;
          if (open.whenHolds == null) {
            tails.add(new String[] {open.branchId, "false"});
          } else {
            open.whenHolds.forEach(tails::add);
          }
          continue;
        }
        if (KEEP.equals(action)) {
          // A step made in the builder that a recording cannot show (a Notify): kept as it was.
          JsonNode kept = step.path("input").path("node");
          if (!kept.isObject() || !kept.path("type").isTextual()) continue;
          ObjectNode copy = ((ObjectNode) kept).deepCopy();
          String id = placedId(step, "kept_" + index, ids, placed);
          copy.put("id", id).put("x", 300).put("y", 60 + row++ * 140);
          nodes.add(copy);
          tails.to(id);
          continue;
        }
        if (step.path("meta").path("tooLarge").asBoolean(false)) {
          // Too large to send while recording: kept turned off, so the person sees where it was.
          String id = placedId(step, "step_" + index, ids, placed);
          int version = step.path("version").asInt(1);
          ObjectNode config = web ? webConfig(action, version, Json.obj())
              : deviceConfig(desktop, action, version, Json.obj());
          config.put("disabled", true).put("tooLarge", true);
          note(step, config);
          nodes.add(node(id, "DEVICE_ACTION", label, config, row++));
          tails.to(id);
          continue;
        }
        JsonNode path = step.path("meta").path("path");
        if (web && path.isObject() && path.path("parent").canConvertToInt()) {
          String parent = bySeq.get(path.get("parent").asInt());
          if (parent != null && placeOnPath(step, i, label, action, parent, path)) continue;
        }
        step(step, i, label, action);
      }
      joinChoicePaths();
    }

    /**
     * The end of each choice path goes on to where its choice step's usual way out goes, so the
     * workflow carries on the same after any choice; with none yet, to whatever comes next.
     */
    void joinChoicePaths() {
      for (Map.Entry<String, List<String[]>> ends : choiceEnds.entrySet()) {
        String parent = ends.getKey().substring(0, ends.getKey().indexOf('|'));
        String onward = null;
        for (JsonNode edge : edges) {
          if (parent.equals(edge.path("from").asText()) && !edge.hasNonNull("branch")) {
            onward = edge.path("to").asText();
          }
        }
        for (String[] end : ends.getValue()) {
          if (onward == null) {
            tails.add(end);
            continue;
          }
          ObjectNode edge = edge(end[0], onward);
          if (end[1] != null) edge.put("branch", end[1]);
          edges.add(edge);
        }
      }
      choiceEnds.clear();
    }

    /**
     * A step recorded on a path ({@code meta.path}): on a side path of its parent step (a popup a
     * field set off) or on the path of one of its choices. Its parent gets the path in its config,
     * and the step goes after the path's previous step, or first on the path.
     *
     * @return false when the parent can't have this path: the step then goes on the main line
     */
    private boolean placeOnPath(JsonNode step, int i, String label, String action, String parent,
                                JsonNode path) {
      ObjectNode config = configOf(parent);
      if (config == null || !action.startsWith("browser.")) return false;
      String parentAction = config.path("action").asText("");
      String choice = textOf(path.get("choice"));
      String branch;
      if (choice != null) {
        if (!CHOICE_ACTIONS.contains(parentAction)) return false;
        ArrayNode choices = config.has("choicePaths") && config.get("choicePaths").isArray()
            ? (ArrayNode) config.get("choicePaths") : config.putArray("choicePaths");
        boolean known = false;
        for (JsonNode c : choices) known |= c.asText("").strip().equalsIgnoreCase(choice);
        if (!known) choices.add(choice);
        branch = "choice:" + choice;
      } else {
        branch = "path:" + sidePathId(config, path);
      }
      String key = parent + "|" + branch.toLowerCase(java.util.Locale.ROOT);
      List<String[]> main = tails.open();
      String last = pathLast.get(key);
      if (last == null) tails.only(parent, branch);
      else tails.only(last, null);
      // A step on a path ends the condition it would close on the main line no differently.
      pathLast.put(key, step(step, i, label, action));
      if (choice != null) choiceEnds.put(key, tails.open());
      tails.set(main);
      return true;
    }

    private ObjectNode configOf(String id) {
      for (JsonNode node : nodes) {
        if (id.equals(node.path("id").asText()) && node.path("config").isObject()) {
          return (ObjectNode) node.get("config");
        }
      }
      return null;
    }

    private String step(JsonNode step, int i, String label, String action) {
      int index = i + 1;
      String variable = variableOf(step);
      String id;
      if (variable != null) {
        id = variable;
        placed.add(variable);
      } else {
        id = placedId(step, "step_" + index, ids, placed);
      }
      ObjectNode stepInputs = step.path("input").isObject()
          ? ((ObjectNode) step.get("input")).deepCopy() : Json.obj();
      boolean sensitive = step.path("meta").path("sensitive").asBoolean(false);
      String secretRef = step.path("secretRef").asText("");

      if (sensitive && secretPrompt(step)) {
        // A pop-up that asked for something secret: no saved login, its answer is a run input.
        VALUE_FIELDS.forEach(stepInputs::remove);
        if (!step.path("mappings").has("promptText")) {
          throw new ValidationException("The answer to '" + label + "' looked secret, so it was "
              + "not kept. Make it an input");
        }
      } else if (sensitive) {
        VALUE_FIELDS.forEach(stepInputs::remove);
        if (secretRef.isBlank()) {
          throw new ValidationException(web ? "Choose a saved login for the password step"
              : "Name the secret saved on the PC (Jizza Agent › Secrets) for the password step");
        }
      }
      if (!secretRef.isBlank()) {
        VALUE_FIELDS.forEach(stepInputs::remove);
        stepInputs.set("secretRef", secretInput(secretRef, sensitive, web));
      }

      // A run-time list choice keeps no default, so the item recorded is kept beside it for Edit
      // recording to run the step with.
      ObjectNode recorded = Json.obj();
      // Inside a loop, choosing from the loop's own list chooses this run's item.
      boolean loopItem = loop != null && loop.itemCss() != null
          && "browser.clickItem".equals(action)
          && loop.itemCss().equals(stepInputs.path("itemCss").asText(null));
      if (loopItem) {
        JsonNode was = stepInputs.get("item");
        if (was != null && was.isValueNode() && !was.asText("").isBlank()) recorded.set("item", was.deepCopy());
        stepInputs.put("item", "{{ input." + loop.inputName() + " }}");
        stepInputs.put("by", "text");
      }
      List<String> mandatory = new ArrayList<>();
      applyMappings(step, stepInputs, i, recorded, mandatory, loopItem ? Set.of("item") : Set.of());

      // A step that types a value is bound to the site it was recorded on: the browser refuses
      // to type while the tab shows another one (a look-alike page, a redirect elsewhere).
      if (web && TYPES_VALUES.contains(action) && !stepInputs.hasNonNull("expectOrigin")) {
        String origin = originOf(step.path("meta").path("url").asText(""));
        if (origin != null) stepInputs.put("expectOrigin", origin);
      }

      int version = step.path("version").asInt(1);
      // A mandatory value: a form's field says so itself; any other is listed for the card,
      // which waits for each to be filled in before the step can be submitted.
      ArrayNode requiredInputs = Json.mapper().createArrayNode();
      for (String key : mandatory) {
        Matcher formField = FORM_FIELD.matcher(key);
        JsonNode formFields = stepInputs.path("fields");
        if (formField.matches() && formFields.path(Integer.parseInt(formField.group(1))).isObject()) {
          ((ObjectNode) formFields.get(Integer.parseInt(formField.group(1)))).put("required", true);
        } else {
          requiredInputs.add(key);
        }
      }
      ObjectNode config = web ? webConfig(action, version, stepInputs)
          : deviceConfig(desktop, action, version, stepInputs);
      if (!requiredInputs.isEmpty()) config.set("requiredInputs", requiredInputs);
      // What the builder had set on a step opened for editing (retries, guardrails, timeouts).
      JsonNode extra = step.path("meta").path("config");
      for (Iterator<Map.Entry<String, JsonNode>> it = extra.fields(); it.hasNext(); ) {
        Map.Entry<String, JsonNode> field = it.next();
        if (!RESERVED_CONFIG.contains(field.getKey())) config.set(field.getKey(), field.getValue().deepCopy());
      }
      ObjectNode list = listFacts(step.path("meta"));
      if (list != null) config.set("list", list);
      if (!recorded.isEmpty()) config.set("recorded", recorded);
      if (WAIT_FOR.equals(action)) waitForRules(stepInputs, config);
      // Paying, booking, placing an order: never sent twice, see FailedStepChoice.
      if (step.path("meta").path("irreversible").asBoolean(false)) config.put("irreversible", true);
      // "₹2,345.00" read as a number, a date or by a pattern: the step's value output.
      JsonNode readAs = step.path("meta").path("readAs");
      if (readAs.isObject() && READS_TEXT.contains(action)) config.set("readAs", readAs.deepCopy());
      // "Keep looking every minute for 30 minutes": a slot, a price.
      JsonNode poll = step.path("meta").path("poll");
      if (poll.isObject() && WAIT_FOR.equals(action)) config.set("poll", poll.deepCopy());
      if (variable != null) config.put("variable", variable);
      note(step, config);
      boolean disabled = step.path("disabled").asBoolean(false);
      if (disabled) config.put("disabled", true);
      if (step.path("optional").asBoolean(false)) config.put("optional", true);
      nodes.add(node(id, "DEVICE_ACTION", label, config, row++));
      if (step.path("seq").canConvertToInt()) bySeq.put(step.get("seq").asInt(), id);
      tails.to(id);
      if (LAYER.equals(action)) {
        // A device layer goes on along the path of the button clicked while recording (else
        // its first button); its other buttons start with no path of their own.
        String button = layerButtonId(stepInputs);
        if (button != null) tails.only(id, button);
      }

      String outputKey = readsData(action);
      if (!inline && outputKey != null && !disabled) {
        // A named value is returned under its own name.
        String name = variable != null ? variable : unique(nameFrom(label, outputKey), outputNames);
        outputs.add(Json.obj().put("name", name)
            .put("type", switch (outputKey) {
              case "rows" -> "list";
              case "file" -> "file";
              default -> "text";
            })
            .put("value", "{{ nodes." + id + "." + outputKey + " }}"));
      }
      return id;
    }

    /**
     * Turns each field the person made an input into {@code {{ input.name }}}, and each field
     * they took from a value read earlier into {@code {{ nodes.<value>.text }}}.
     */
    private void applyMappings(JsonNode step, ObjectNode stepInputs, int at, ObjectNode recorded,
                               List<String> mandatory, Set<String> skip) {
      JsonNode mappings = step.path("mappings");
      for (Iterator<Map.Entry<String, JsonNode>> it = mappings.fields(); it.hasNext(); ) {
        Map.Entry<String, JsonNode> mapping = it.next();
        if (skip.contains(mapping.getKey())) continue;
        JsonNode from = mapping.getValue().get("from");
        if (from != null && from.isObject()) {
          String key = from.path("key").asText("text");
          if (!VARIABLE_KEYS.contains(key)) {
            throw new ValidationException("A value read earlier is used as its text or its value");
          }
          // "nodes.fare", or inside a loop, a value read before it: "input.fare", given to each item.
          String source = fromVariable(from, at);
          JsonNode value = valueAt(stepInputs, mapping.getKey());
          if (value != null && value.isValueNode() && !value.asText("").isBlank()) {
            recorded.set(mapping.getKey(), value.deepCopy());
          }
          setAt(stepInputs, mapping.getKey(), Json.mapper().getNodeFactory()
              .textNode("{{ " + source + "." + key + " }}"));
          continue;
        }
        String name = mapping.getValue().path("name").asText("");
        if (!FIELD.matcher(name).matches()) {
          throw new ValidationException("'" + name + "' cannot be an input name. Use letters, "
              + "numbers and underscores, starting with a letter");
        }
        if (inline) {
          JsonNode kept = mapping.getValue().get("default");
          if (kept != null && !kept.isNull()) setAt(stepInputs, mapping.getKey(), kept);
          continue;
        }
        if (loop != null && (name.equals(loop.inputName()) || "index".equals(name))) {
          throw new ValidationException("'" + name + "' is the name of each item in the loop. "
              + "Choose another input name");
        }
        JsonNode def = mapping.getValue().get("default");
        if (def == null || def.isNull() || def.asText("").isBlank()) {
          JsonNode value = valueAt(stepInputs, mapping.getKey());
          if (value != null && value.isArray() && value.size() == 1) value = value.get(0);
          if (value != null && value.isValueNode() && !value.asText("").isBlank()) {
            recorded.set(mapping.getKey(), value.deepCopy());
          }
        }
        setAt(stepInputs, mapping.getKey(),
            Json.mapper().getNodeFactory().textNode("{{ input." + name + " }}"));
        if (!inputNames.contains(name)) {
          ObjectNode field = inputField(name, mapping.getValue());
          describeInput(field, mapping.getKey(), mapping.getValue(), step, stepInputs);
          // The entries of a repeated section: the run form shows them as a table of its columns.
          if ("rows".equals(mapping.getKey()) && stepInputs.path("columns").isArray()) {
            ArrayNode columns = field.putArray("columns");
            for (JsonNode column : stepInputs.get("columns")) {
              ObjectNode out = columns.addObject().put("key", column.path("key").asText())
                  .put("label", column.path("label").asText(column.path("key").asText()));
              // What the column's own field knows: mandatory, its choices, its bounds.
              for (String rule : List.of("required", "options", "min", "max", "pattern")) {
                if (column.hasNonNull(rule)) out.set(rule, column.get(rule).deepCopy());
              }
            }
          }
          addInput(name, field);
        } else if (parent != null) {
          forward(name, null);
        }
        // Mandatory, or asked at its step: the step's card waits for it to be filled in.
        if (mandatory != null && (mapping.getValue().path("required").asBoolean(false)
            || "atStep".equals(mapping.getValue().path("ask").asText("")))) {
          mandatory.add(mapping.getKey());
        }
      }
    }

    /** An input of this graph; inside a loop also one of the recording, given to each item. */
    private void addInput(String name, ObjectNode field) {
      if (forwardedValues.contains(name)) throw sameName(name);
      if (inputNames.add(name)) inputs.add(field);
      if (parent != null) forward(name, field);
    }

    private void forward(String name, ObjectNode field) {
      if (forwardedValues.contains(name)) throw sameName(name);
      forwarded.add(name);
      if (field != null && parent.inputNames.add(name)) parent.inputs.add(field.deepCopy());
    }

    /**
     * The named value a field takes, checked to be read earlier and in the same place, as the
     * expression it is read from: {@code nodes.fare}. A value read before a loop and used inside
     * it is given to each item's run whole, as an input of the same name: {@code input.fare}.
     */
    private String fromVariable(JsonNode from, int at) {
      String name = from.path("variable").asText("").strip();
      Variable read = variables.get(name);
      if (read == null) throw new ValidationException("No step reads a value named '" + name + "'");
      if (read.at() >= at) {
        throw new ValidationException("'" + name + "' is read after the step that uses it. "
            + "Use a value read before it");
      }
      if (read.loop() != loopNumber()) {
        if (read.loop() < 0 && loop != null) {
          forwardValue(name);
          return "input." + name;
        }
        throw new ValidationException("A value read inside the loop can't be used after it");
      }
      return "nodes." + name;
    }

    /** A value read before this loop: each item's run gets it as an input (the read's output). */
    private void forwardValue(String name) {
      if (forwardedValues.contains(name)) return;
      if (inputNames.contains(name) || forwarded.contains(name)) throw sameName(name);
      forwardedValues.add(name);
      inputNames.add(name);
      inputs.add(Json.obj().put("name", name).put("type", "map").put("required", false)
          .put("label", "The value read as '" + name + "'"));
    }

    private static ValidationException sameName(String name) {
      return new ValidationException("'" + name + "' names both a value read before the loop and "
          + "an input or the loop's item. Give one of them another name");
    }

    /**
     * "Only if …": a check step and a branch whose true path runs the steps inside. The check is
     * whether an element is shown or missing ({@code browser.exists}), or what the page says
     * ({@code browser.assert}, soft, so a failed check takes the other path).
     */
    private void condition(JsonNode step, int i, String label) {
      int index = i + 1;
      String checkId = placedId(step, "if_" + index, ids, placed);
      String branchId = step.path("meta").path("branchId").asText("");
      branchId = FIELD_ID.matcher(branchId).matches() && !placed.contains(branchId)
          ? branchId : fresh(checkId + "_when", ids, placed);
      placed.add(branchId);
      String when = step.path("input").path("when").asText("shown");
      int timeout = Math.max(0, Math.min(60_000,
          step.path("input").path("timeoutMs").asInt(DEFAULT_IF_WAIT_MS)));
      ObjectNode checkConfig;
      String checkLabel;
      String condition;
      if (WHEN_CHECK.equals(when)) {
        if (!web) throw new ValidationException("Only a browser recording can check what the page says");
        ObjectNode stepInputs = step.path("input").isObject()
            ? ((ObjectNode) step.get("input")).deepCopy() : Json.obj();
        ObjectNode recorded = Json.obj();
        applyMappings(step, stepInputs, i, recorded, null, Set.of());
        JsonNode check = stepInputs.path("check");
        checkCondition(check, label);
        ObjectNode checkInputs = Json.obj();
        for (String key : CHECK_KEYS) {
          if (check.hasNonNull(key)) checkInputs.set(key, check.get(key).deepCopy());
        }
        checkInputs.put("soft", true);
        checkInputs.put("timeoutMs", timeout);
        checkConfig = webConfig(ASSERT, 1, checkInputs);
        if (!recorded.isEmpty()) checkConfig.set("recorded", recorded);
        checkLabel = check.path("element").isObject()
            ? "Check " + elementName(check.path("element")) : "Check the page";
        condition = "nodes." + checkId + ".passed == true";
      } else {
        ObjectNode checkInputs = Json.obj();
        JsonNode element = step.path("input").get("element");
        if (element == null || !element.isObject()) {
          throw new ValidationException("The condition '" + label + "' needs an element to look for");
        }
        checkInputs.set("element", element.deepCopy());
        checkInputs.put("timeoutMs", timeout);
        checkInputs.put("visibleOnly", true);
        checkConfig = web ? webConfig("browser.exists", 1, checkInputs)
            : deviceConfig(desktop, "browser.exists", 1, checkInputs);
        checkLabel = "Look for " + elementName(element);
        when = "missing".equals(when) ? "missing" : "shown";
        condition = "nodes." + checkId + ".exists " + ("shown".equals(when) ? "==" : "!=") + " true";
      }
      checkConfig.put("ifCheck", true);
      note(step, checkConfig);
      nodes.add(node(checkId, "DEVICE_ACTION", checkLabel, checkConfig, row++));
      tails.to(checkId);
      ObjectNode branchConfig = Json.obj().put("condition", condition)
          .put("recordedIf", true).put("when", when);
      nodes.add(node(branchId, "BRANCH", label, branchConfig, row++));
      tails.to(branchId);
      tails.only(branchId, "true");
      openConditions.push(new Condition(branchId, branchConfig));
    }

    /**
     * "Repeat for each item": the steps between {@code from} and {@code to} become a workflow of
     * their own, run once per item of the list in this run's browser. Here: a step that reads
     * the list, then a For each step that runs that workflow.
     */
    private void each(JsonNode step, int index, int from, int to) {
      String label = step.path("label").asText("Repeat for each item");
      if (!web) throw new ValidationException("Only a browser recording can repeat steps for each item");
      if (inline || children == null) {
        throw new ValidationException("Steps that repeat for each item can't be put into a "
            + "workflow as they are. Save the recording, then run it as a step");
      }
      JsonNode in = step.path("input");
      JsonNode list = in.path("list");
      if (!list.path("element").isObject()) {
        throw new ValidationException("The loop '" + label + "' needs the list it goes through");
      }
      String inputName = in.path("inputName").asText("").strip();
      if (inputName.isEmpty()) inputName = "item";
      if (!FIELD.matcher(inputName).matches() || "index".equals(inputName)) {
        throw new ValidationException("'" + inputName + "' can't name each item. Use letters, "
            + "numbers and underscores, starting with a letter");
      }
      int max = in.hasNonNull("max") ? in.get("max").asInt(0) : DEFAULT_EACH_MAX;
      if (max < 1 || max > MAX_EACH) {
        throw new ValidationException("A loop goes through 1 to " + MAX_EACH + " items");
      }
      int depth = 0;
      for (int k = from; k < to; k++) {
        String action = steps.get(k).path("action").asText();
        if (IF.equals(action)) depth++;
        if ((END_IF.equals(action) || ELSE.equals(action)) && depth == 0) {
          throw new ValidationException("A condition that starts before the loop must end "
              + "before the loop starts");
        }
        if (END_IF.equals(action)) depth--;
      }
      if (depth > 0 && to < steps.size()) {
        throw new ValidationException("A condition inside the loop must end inside it");
      }
      String title = step.path("meta").path("list").path("title").asText("").strip();
      if (title.isEmpty()) title = list.path("title").asText("").strip();
      if (title.isEmpty()) title = "item";

      int number = loops++;
      String itemCss = list.path("itemCss").asText("").strip();
      Build child = new Build(null, false, steps, variables, this,
          new Loop(number, inputName, itemCss.isEmpty() ? null : itemCss));
      child.reserve(from, to);
      child.inputs.add(Json.obj().put("name", inputName).put("type", "text").put("required", true)
          .put("label", title.length() > 120 ? title.substring(0, 120) : title));
      child.inputs.add(Json.obj().put("name", "index").put("type", "number").put("required", false)
          .put("default", 0));
      child.inputNames.add(inputName);
      child.inputNames.add("index");
      child.startNode(Json.obj().put(RECORDED_EACH, true));
      child.emit(from, to);
      child.closeConditions();
      child.endNode();
      String base = name == null || name.isBlank() ? "Recording" : name.strip();
      String childName = base + " - for each " + title;
      if (childName.length() > 120) childName = childName.substring(0, 120).strip();
      Child saved = children.save(childName, child.graph(), step);

      String listId = placedId(step, "list_" + index, ids, placed);
      String eachId = step.path("meta").path("eachId").asText("");
      eachId = FIELD_ID.matcher(eachId).matches() && !placed.contains(eachId)
          ? eachId : fresh(listId + "_each", ids, placed);
      placed.add(eachId);

      ObjectNode listInputs = Json.obj();
      listInputs.set("element", list.get("element").deepCopy());
      for (String key : List.of("itemCss", "titleCss")) {
        if (list.path(key).isTextual() && !list.get(key).asText().isBlank()) {
          listInputs.put(key, list.get(key).asText());
        }
      }
      if (list.path("within").isObject()) listInputs.set("within", list.get("within").deepCopy());
      listInputs.put("max", max);
      if (in.path("loadMore").isObject()) listInputs.set("loadMore", in.get("loadMore").deepCopy());
      ObjectNode listConfig = webConfig("browser.listItems", 1, listInputs);
      listConfig.put("eachList", true);
      ObjectNode facts = listFacts(step.path("meta"));
      if (facts != null) listConfig.set("list", facts);
      nodes.add(node(listId, "DEVICE_ACTION", "Read the list \"" + title + "\"", listConfig, row++));
      tails.to(listId);

      StringBuilder expr = new StringBuilder("{'").append(inputName).append("': item.label, 'index': index");
      for (String forwarded : child.forwarded) {
        expr.append(", '").append(forwarded).append("': input.").append(forwarded);
      }
      for (String value : child.forwardedValues) {
        expr.append(", '").append(value).append("': nodes.").append(value);
      }
      expr.append('}');
      ObjectNode each = Json.obj().put("workflowId", saved.id().toString())
          .put("workflowName", saved.name())
          .put("items", "nodes." + listId + ".items")
          .put("inputExpr", expr.toString())
          .put("concurrency", 1)
          .put("maxItems", max)
          .put("continueOnError", false)
          .put(RECORDED_EACH, true)
          .put("inputName", inputName);
      if (saved.fingerprint() != null) each.put(com.jizza.engine.api.workflow.graph.RecordedLoops.FINGERPRINT, saved.fingerprint());
      note(step, each);
      nodes.add(node(eachId, "FOR_EACH", label, each, row++));
      tails.to(eachId);
      if (!child.outputs.isEmpty()) {
        outputs.add(Json.obj().put("name", unique(nameFrom(title + " results", "results"), outputNames))
            .put("type", "list").put("value", "{{ nodes." + eachId + ".results }}"));
      }
    }
  }

  /** A step's note, kept on its node. */
  private static void note(JsonNode step, ObjectNode config) {
    String note = step.path("meta").path("note").asText("").strip();
    if (note.isEmpty()) return;
    config.put("note", note.length() > MAX_NOTE ? note.substring(0, MAX_NOTE) : note);
  }

  /**
   * What a condition on the page checks, as {@code browser.assert} takes it: the kind of check,
   * the element for an element check, the text it expects, and for a number how to compare it.
   */
  static void checkCondition(JsonNode check, String label) {
    String name = label == null || label.isBlank() ? "This condition" : "The condition '" + label + "'";
    if (check == null || !check.isObject()) throw new ValidationException(name + " needs something to check");
    String kind = check.path("check").asText("");
    if (!ASSERT_CHECKS.contains(kind)) {
      throw new ValidationException(name + " checks shown, gone, text, value, checked, unchecked, "
          + "url, title or number");
    }
    if (!PAGE_CHECKS.contains(kind) && !check.path("element").isObject()) {
      throw new ValidationException(name + " needs an element to look at");
    }
    if (CHECKS_WITH_TEXT.contains(kind) && check.path("text").asText("").isBlank()) {
      throw new ValidationException(name + " needs the text it expects");
    }
    if ("number".equals(kind)) {
      if (!COMPARES.contains(check.path("compare").asText(""))) {
        throw new ValidationException(name + " needs how to compare: lt, lte, eq, gte or gt");
      }
      JsonNode number = check.get("number");
      boolean given = number != null && (number.isNumber()
          || number.isTextual() && !number.asText().isBlank());
      if (!given) throw new ValidationException(name + " needs the number to compare with");
    }
  }

  static final String WAIT_FOR = "browser.waitFor";
  /** Steps whose output is a read text that can be read as a number, date or pattern. */
  static final Set<String> READS_TEXT = Set.of("browser.getText");
  static final Set<String> READ_AS = Set.of("text", "number", "money", "date", "pattern");

  /** Checks a "read as" rule as the person set it, and returns it as it is kept. */
  static ObjectNode readAsRule(JsonNode rule) {
    String as = rule.path("as").asText("");
    if (!READ_AS.contains(as)) {
      throw new ValidationException("Read it as text, number, money, date or pattern");
    }
    ObjectNode out = Json.obj().put("as", as);
    if ("pattern".equals(as)) {
      String pattern = rule.path("pattern").asText("");
      if (pattern.isBlank() || pattern.length() > 300) {
        throw new ValidationException("Say what pattern to look for (up to 300 characters)");
      }
      try {
        java.util.regex.Pattern.compile(pattern);
      } catch (java.util.regex.PatternSyntaxException e) {
        throw new ValidationException("That pattern is not valid: " + e.getDescription());
      }
      out.put("pattern", pattern);
    }
    if ("date".equals(as) && rule.path("format").isTextual() && !rule.get("format").asText().isBlank()) {
      String format = rule.get("format").asText();
      try {
        java.time.format.DateTimeFormatter.ofPattern(format);
      } catch (IllegalArgumentException e) {
        throw new ValidationException("'" + format + "' is not a date format");
      }
      out.put("format", format);
    }
    return out;
  }

  /**
   * "Wait until the page answers": the browser only looks for the outcomes; what the run does with each
   * (carry on, or stop with the site's message) is the step's own rule, kept beside it.
   */
  static void waitForRules(ObjectNode stepInputs, ObjectNode config) {
    JsonNode outcomes = stepInputs.path("outcomes");
    if (!outcomes.isArray() || outcomes.isEmpty()) {
      throw new ValidationException("'Wait until the page answers' needs at least one thing to wait for");
    }
    ObjectNode rules = Json.obj();
    Set<String> names = new HashSet<>();
    for (JsonNode outcome : outcomes) {
      String name = outcome.path("name").asText("").strip();
      if (name.isEmpty() || !names.add(name)) {
        throw new ValidationException("Each thing to wait for needs its own name");
      }
      if (outcome instanceof ObjectNode o) {
        String then = o.path("then").asText("continue");
        String message = o.path("message").asText("").strip();
        o.remove(List.of("then", "message"));
        ObjectNode rule = rules.putObject(name).put("then", "stop".equals(then) ? "stop" : "continue");
        if (!message.isEmpty()) rule.put("message", message);
      }
    }
    config.set("onOutcome", rules);
  }

  static final String IF = "flow.if";
  static final String END_IF = "flow.endIf";
  static final String ELSE = "flow.else";
  static final String KEEP = "flow.keep";
  static final String EACH = "flow.each";
  static final String END_EACH = "flow.endEach";
  /** A condition on what the page says, checked by a soft {@code browser.assert}. */
  static final String WHEN_CHECK = "check";
  static final int DEFAULT_IF_WAIT_MS = 3_000;
  static final int DEFAULT_EACH_MAX = 50;
  static final int MAX_EACH = 200;
  static final int MAX_NOTE = 500;
  static final String RECORDED_EACH = com.jizza.engine.api.workflow.graph.RecordedLoops.MARK;
  static final Set<String> ASSERT_CHECKS = Set.of("shown", "gone", "text", "value", "checked",
      "unchecked", "url", "title", "number");
  static final Set<String> PAGE_CHECKS = Set.of("url", "title");
  static final Set<String> CHECKS_WITH_TEXT = Set.of("text", "value", "url", "title");
  static final Set<String> COMPARES = Set.of("lt", "lte", "eq", "gte", "gt");
  /** What a value read earlier gives: the text it read, or that text read as a number or date. */
  static final Set<String> VARIABLE_KEYS = Set.of("text", "value");
  private static final List<String> CHECK_KEYS = List.of("check", "element", "text", "match",
      "ignoreCase", "compare", "number");
  private static final Set<String> RESERVED_IDS = Set.of("start", "end");
  private static final Pattern FORM_FIELD = Pattern.compile("fields\\.(\\d+)\\.value");
  private static final Pattern FIELD_ID = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{0,63}");
  private static final Set<String> RESERVED_CONFIG = Set.of("action", "version", "inputs", "list",
      "preset", "target", "disabled", "optional", "ifCheck", "recorded", "requiredInputs", "onOutcome", "readAs", "poll",
      "variable", "note", "tooLarge", "eachList", "paths", "choicePaths");

  /** A condition being compiled: its branch node, and the open paths where its steps run when
   *  it holds ended, once its "Otherwise" starts. */
  private static final class Condition {
    final String branchId;
    final ObjectNode config;
    List<String[]> whenHolds;

    Condition(String branchId, ObjectNode config) {
      this.branchId = branchId;
      this.config = config;
    }
  }

  /** The paths still open at the point the next node goes: each edge it gets, and its outlet. */
  private static final class Tails {
    private final ArrayNode edges;
    private List<String[]> open = new java.util.ArrayList<>();

    Tails(ArrayNode edges) {
      this.edges = edges;
    }

    void from(String id) {
      open = new java.util.ArrayList<>();
      open.add(new String[] {id, null});
    }

    void only(String id, String branch) {
      open = new java.util.ArrayList<>();
      open.add(new String[] {id, branch});
    }

    void add(String[] tail) {
      open.add(tail);
    }

    List<String[]> open() {
      return new java.util.ArrayList<>(open);
    }

    void set(List<String[]> tails) {
      open = new java.util.ArrayList<>(tails);
    }

    void to(String id) {
      for (String[] tail : open) {
        ObjectNode edge = edge(tail[0], id);
        if (tail[1] != null) edge.put("branch", tail[1]);
        edges.add(edge);
      }
      from(id);
    }
  }

  /** Steps whose choices may each have a path of their own. */
  static final Set<String> CHOICE_ACTIONS = Set.of("browser.clickOneOf", "browser.selectOption",
      "browser.selectRadio", "browser.chooseOption");

  /**
   * The side path of {@code config}'s step that a recorded step belongs to: the one with its id, or
   * with the same field, value and trigger; else a new one, added to the step's paths.
   */
  static String sidePathId(ObjectNode config, JsonNode path) {
    ArrayNode paths = config.has("paths") && config.get("paths").isArray()
        ? (ArrayNode) config.get("paths") : config.putArray("paths");
    String id = textOf(path.get("id"));
    String field = textOf(path.get("field"));
    String value = textOf(path.get("value"));
    String on = "always".equals(path.path("on").asText("")) && value != null ? "always" : "popup";
    Set<String> taken = new HashSet<>();
    for (JsonNode p : paths) {
      String pid = p.path("id").asText("");
      taken.add(pid);
      if (id != null && id.equals(pid)) return pid;
      if (id == null && java.util.Objects.equals(field, textOf(p.get("field")))
          && java.util.Objects.equals(value == null ? null : value.toLowerCase(java.util.Locale.ROOT),
              textOf(p.get("value")) == null ? null
                  : textOf(p.get("value")).toLowerCase(java.util.Locale.ROOT))
          && on.equals(p.path("on").asText("popup"))) {
        return pid;
      }
    }
    if (id == null || !com.jizza.engine.api.workflow.graph.PathSteps.validId(id) || taken.contains(id)) {
      int n = paths.size() + 1;
      while (taken.contains("p" + n)) n++;
      id = "p" + n;
    }
    ObjectNode added = paths.addObject().put("id", id).put("on", on);
    if (field != null) added.put("field", field);
    if (value != null) added.put("value", value);
    String label = textOf(path.get("label"));
    if (label != null) added.put("label", label);
    if (path.path("waitMs").canConvertToInt()) added.put("waitMs", path.get("waitMs").asInt());
    if (path.path("wait").isBoolean() && !path.get("wait").asBoolean()) added.put("wait", false);
    if ("before".equals(path.path("when").asText(""))) added.put("when", "before");
    return id;
  }

  private static String textOf(JsonNode node) {
    if (node == null || node.isNull() || node.isMissingNode() || node.isContainerNode()) return null;
    String s = node.asText("").strip();
    return s.isEmpty() ? null : s;
  }

  private static String keptId(JsonNode step) {
    String id = step.path("nodeId").asText("");
    return FIELD_ID.matcher(id).matches() ? id : null;
  }

  /** The step's own node id when it has one not yet used, else a new one. */
  private static String placedId(JsonNode step, String fallback, Set<String> ids, Set<String> placed) {
    String kept = keptId(step);
    if (kept != null && placed.add(kept)) return kept;
    return fresh(fallback, ids, placed);
  }

  private static String fresh(String base, Set<String> ids, Set<String> placed) {
    String id = base;
    for (int i = 2; ids.contains(id) || placed.contains(id); i++) id = base + "_" + i;
    ids.add(id);
    placed.add(id);
    return id;
  }

  /** A condition or loop with no steps inside does nothing, so it is left out; so is an empty
   *  "Otherwise", and one that is not in a condition. */
  private static List<JsonNode> withoutEmptyConditions(List<JsonNode> steps) {
    List<JsonNode> out = new java.util.ArrayList<>(steps);
    boolean removed = true;
    while (removed) {
      removed = false;
      int depth = 0;
      for (int i = 0; i < out.size() && !removed; i++) {
        String action = out.get(i).path("action").asText();
        String next = i + 1 < out.size() ? out.get(i + 1).path("action").asText() : "";
        if (IF.equals(action)) depth++;
        if (END_IF.equals(action)) depth = Math.max(0, depth - 1);
        if (ELSE.equals(action) && (depth == 0 || END_IF.equals(next) || ELSE.equals(next))) {
          out.remove(i);
          removed = true;
        } else if (IF.equals(action) && END_IF.equals(next)
            || EACH.equals(action) && END_EACH.equals(next)) {
          out.remove(i + 1);
          out.remove(i);
          removed = true;
        }
      }
    }
    return out;
  }

  /** A pop-up answered with typed text that looked secret while recording. */
  static boolean secretPrompt(JsonNode step) {
    return DIALOG.equals(step.path("action").asText())
        && step.path("meta").path("sensitive").asBoolean(false)
        && !"dismiss".equals(step.path("input").path("answer").asText())
        && !"off".equals(step.path("input").path("answer").asText());
  }

  private static JsonNode lastAction(List<JsonNode> steps) {
    for (int i = steps.size() - 1; i >= 0; i--) {
      String action = steps.get(i).path("action").asText();
      if (END_EACH.equals(action)) return null;
      if (!END_IF.equals(action) && !ELSE.equals(action)) {
        return IF.equals(action) || EACH.equals(action) ? null : steps.get(i);
      }
    }
    return null;
  }

  private static String elementName(JsonNode element) {
    String name = element.path("label").asText("").strip();
    if (name.isEmpty()) name = "the element";
    return name.length() > 80 ? name.substring(0, 80) : name;
  }

  /**
   * A field of a step's inputs, where {@code within.item} is field {@code item} of object
   * {@code within} (the card a "Choose from a list" step chooses inside). Null when absent.
   */
  static JsonNode valueAt(JsonNode inputs, String field) {
    JsonNode node = inputs;
    for (String part : field.split("\\.", -1)) {
      if (node == null) return null;
      if (node.isObject()) {
        node = node.get(part);
      } else if (node.isArray() && part.matches("\\d{1,3}")) {
        // A form step's field: fields.2.value.
        node = node.get(Integer.parseInt(part));
      } else {
        return null;
      }
    }
    return node;
  }

  /** Sets a field of a step's inputs by the same dotted path, when its parent object exists. */
  static void setAt(ObjectNode inputs, String field, JsonNode value) {
    int dot = field.lastIndexOf('.');
    JsonNode parent = dot < 0 ? inputs : valueAt(inputs, field.substring(0, dot));
    if (parent instanceof ObjectNode object) object.set(field.substring(dot + 1), value);
  }

  /**
   * What a recorded "Choose from a list" step knew about its list: the names the person gave the
   * items and the cards, and the names the list showed. The builder and the approval card show
   * them as field names and drop-down choices. Null when the step has none of it.
   */
  private static ObjectNode listFacts(JsonNode meta) {
    JsonNode list = meta.path("list");
    if (!list.isObject()) return null;
    ObjectNode out = Json.obj();
    for (String key : List.of("title", "withinTitle", "kind")) {
      if (list.path(key).isTextual() && !list.get(key).asText().isBlank()) {
        out.put(key, list.get(key).asText());
      }
    }
    if (list.path("named").asBoolean(false)) out.put("named", true);
    if (list.path("options").isArray()) out.set("options", list.get("options"));
    if (list.path("groups").isArray()) out.set("groups", list.get("groups"));
    // Mapped before recording (browser agent 0.9.0+): the list this one follows.
    JsonNode follows = list.path("dependsOn");
    if (follows.isObject() && follows.path("title").isTextual()) {
      ObjectNode dependsOn = out.putObject("dependsOn");
      dependsOn.put("title", follows.get("title").asText());
      if (follows.path("inputName").isTextual()) {
        dependsOn.put("inputName", follows.get("inputName").asText());
      }
      String relation = follows.path("relation").asText("after");
      dependsOn.put("relation", "inside".equals(relation) ? "inside" : "after");
    }
    return out.isEmpty() ? null : out;
  }

  /** The mapped inputs of the steps, in the shape a workflow keeps as its input schema. */
  static ArrayNode inputsOf(ObjectNode graph) {
    for (JsonNode n : graph.path("nodes")) {
      if ("TRIGGER".equals(n.path("type").asText())) return (ArrayNode) n.path("config").path("inputs");
    }
    return Json.mapper().createArrayNode();
  }

  private static String readsData(String action) {
    return switch (action) {
      case "browser.getText" -> "text";
      case "browser.extractTable" -> "rows";
      case "browser.download" -> "file";
      case "ui.readWindow" -> "text";
      default -> null;
    };
  }

  private static String nameFrom(String label, String fallback) {
    String cleaned = label.replaceAll("[^A-Za-z0-9]+", " ").strip();
    StringBuilder out = new StringBuilder();
    for (String word : cleaned.split(" ")) {
      if (word.isEmpty()) continue;
      out.append(out.length() == 0 ? word.substring(0, 1).toLowerCase() : word.substring(0, 1).toUpperCase())
          .append(word.substring(1));
    }
    String name = out.toString();
    if (name.isEmpty() || !Character.isLetter(name.charAt(0))) name = fallback;
    return name.length() > 64 ? name.substring(0, 64) : name;
  }

  private static String unique(String base, Set<String> used) {
    String name = base;
    for (int i = 2; !used.add(name); i++) name = base + i;
    return name;
  }

  private static ObjectNode inputField(String name, JsonNode mapping) {
    ObjectNode field = Json.obj().put("name", name)
        .put("type", mapping.path("type").asText("text"));
    JsonNode def = mapping.get("default");
    boolean hasDefault = def != null && !def.isNull();
    field.put("required", !hasDefault);
    if (hasDefault) field.set("default", def);
    // A date the site writes its own way: the module's input keeps that format.
    String format = mapping.path("format").asText("");
    if (!format.isBlank()) field.put("format", format);
    return field;
  }

  /** The catalogue keys a mapping may carry, passed to the module input as they are. */
  private static final List<String> CATALOGUE = List.of("label", "group", "ask", "options",
      "synonyms", "min", "max", "pattern", "patternHint");
  private static final int GROUP_LENGTH = 40;

  /**
   * What the run form and every run path learn about an input beyond its type: the person's own
   * details from the mapping, else what the recording itself shows. Its group is the page it was
   * typed on; a mandatory value is asked at its step; a dropdown kept as Static accepts only the
   * items it listed. Nothing here depends on any one site.
   */
  static void describeInput(ObjectNode field, String key, JsonNode mapping, JsonNode step,
                            JsonNode stepInputs) {
    for (String rule : CATALOGUE) {
      if (mapping.hasNonNull(rule)) field.set(rule, mapping.get(rule).deepCopy());
    }
    if (!field.has("group")) {
      String group = pageName(step.path("meta"));
      if (!group.isEmpty()) field.put("group", group);
    }
    if (!field.has("ask") && mapping.path("required").asBoolean(false)) field.put("ask", "atStep");
    if (!field.has("options") && "browser.selectOption".equals(step.path("action").asText())
        && "static".equals(stepInputs.path("mode").asText()) && stepInputs.path("options").isArray()) {
      ArrayNode options = Json.mapper().createArrayNode();
      for (JsonNode option : stepInputs.get("options")) {
        String text = option.isObject() ? option.path("name").asText("") : option.asText("");
        if (!text.isBlank()) options.add(text.strip());
      }
      if (options.size() > 1) field.set("options", options);
    }
  }

  static final String LAYER = "browser.fillLayer";

  /** The id of the button a recorded device layer clicked (by id or name), else its first. */
  static String layerButtonId(JsonNode inputs) {
    String wanted = inputs.path("button").asText("").strip();
    String first = null;
    for (JsonNode b : inputs.path("buttons")) {
      String id = b.path("id").asText("").strip();
      if (id.isEmpty()) continue;
      if (first == null) first = id;
      if (wanted.equals(id) || wanted.equalsIgnoreCase(b.path("name").asText("").strip())) return id;
    }
    return first;
  }

  /** Web steps that type values into the page. */
  static final Set<String> TYPES_VALUES = Set.of("browser.setText", "browser.typeInto",
      "browser.fillForm", "browser.fillLayer", "browser.fillRows", "browser.chooseOption", "browser.setDate",
      "browser.ask");

  /** {@code https://host[:port]} of a recorded page, or null for anything but http(s). */
  static String originOf(String url) {
    try {
      java.net.URI uri = java.net.URI.create(url);
      String scheme = uri.getScheme();
      if (uri.getHost() == null || scheme == null
          || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) {
        return null;
      }
      return scheme.toLowerCase(java.util.Locale.ROOT) + "://" + uri.getHost().toLowerCase(java.util.Locale.ROOT)
          + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /** The page a step was recorded on, by its title, else its site's host; empty when neither. */
  static String pageName(JsonNode meta) {
    String title = meta.path("title").asText("").strip();
    if (!title.isEmpty()) {
      return title.length() <= GROUP_LENGTH ? title : title.substring(0, GROUP_LENGTH - 1).strip() + "…";
    }
    try {
      String host = java.net.URI.create(meta.path("url").asText("")).getHost();
      return host == null ? "" : host.replaceFirst("^www\\.", "");
    } catch (IllegalArgumentException e) {
      return "";
    }
  }

  private static ObjectNode webConfig(String action, int version, ObjectNode inputs) {
    ObjectNode config = Json.obj().put("preset", "web").put("action", action)
        .put("target", "sameBrowser");
    config.put("version", version);
    config.set("inputs", inputs);
    return config;
  }

  private static ObjectNode deviceConfig(UUID deviceId, String action, int version,
                                         ObjectNode inputs) {
    ObjectNode config = Json.obj().put("action", action).put("target", deviceId.toString());
    config.put("version", version);
    config.set("inputs", inputs);
    return config;
  }

  private static ObjectNode node(String id, String type, String label, ObjectNode config, int row) {
    ObjectNode node = Json.obj().put("id", id).put("type", type).put("label", label);
    node.set("config", config);
    return node.put("x", 300).put("y", 60 + row * 140);
  }

  private static ObjectNode edge(String from, String to) {
    return Json.obj().put("from", from).put("to", to);
  }

  /**
   * How a "Wait until the page answers" keeps looking when nothing shows yet: every {@code everySec}
   * seconds (15 or more, so sites are not hammered), for {@code forMinutes} minutes or until
   * {@code until}, at most {@code maxTries} looks.
   */
  static ObjectNode pollRule(JsonNode value) {
    if (value == null || !value.isObject()) throw new ValidationException("Say how often to look again");
    ObjectNode rule = Json.obj();
    int every = value.path("everySec").asInt(0);
    if (!value.path("everySec").isIntegralNumber() || every < 15 || every > 86_400) {
      throw new ValidationException("Look again every 15 seconds to 24 hours");
    }
    rule.put("everySec", every);
    if (value.hasNonNull("forMinutes")) {
      int minutes = value.path("forMinutes").asInt(0);
      if (!value.get("forMinutes").isIntegralNumber() || minutes < 1 || minutes > 7 * 24 * 60) {
        throw new ValidationException("Keep looking for 1 minute to 7 days");
      }
      rule.put("forMinutes", minutes);
    }
    if (value.hasNonNull("until")) {
      String until = value.get("until").asText("").strip();
      if (until.isEmpty() || until.length() > 64) throw new ValidationException("Say until when to look");
      rule.put("until", until);
      if (value.hasNonNull("timeZone")) rule.put("timeZone", value.get("timeZone").asText());
    }
    if (value.hasNonNull("maxTries")) {
      int tries = value.path("maxTries").asInt(0);
      if (!value.get("maxTries").isIntegralNumber() || tries < 2 || tries > 500) {
        throw new ValidationException("Look 2 to 500 times");
      }
      rule.put("maxTries", tries);
    }
    if (!rule.has("forMinutes") && !rule.has("until") && !rule.has("maxTries")) {
      throw new ValidationException("Say how long to keep looking");
    }
    return rule;
  }
}
