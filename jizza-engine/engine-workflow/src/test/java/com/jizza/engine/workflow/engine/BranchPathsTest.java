package com.jizza.engine.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.enums.AutonomyRule;
import com.jizza.engine.api.enums.NodeType;
import com.jizza.engine.api.enums.RunStatus;
import com.jizza.engine.api.enums.RunStepStatus;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workflow.graph.PathSteps;
import com.jizza.engine.api.workflow.graph.WorkflowEdge;
import com.jizza.engine.api.workflow.graph.WorkflowGraph;
import com.jizza.engine.api.workflow.graph.WorkflowNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Branch paths: a side path on a field of a step runs in the browser inside that step (the IRCTC
 * "Non-veg option…" popup while filling passenger rows) and comes back; a choice path is the way out
 * of a choice step for one of its choices.
 */
class BranchPathsTest {

  private static final String ROWS = """
      {"preset":"web","action":"browser.fillRows","version":1,"target":"sameBrowser",
       "paths":[{"id":"p1","field":"food","on":"popup","label":"Food preference popup"}%s],
       "inputs":{"row":{"strategies":[{"by":"css","value":"app-passenger"}]},
                 "rowCss":"app-passenger",
                 "columns":[{"key":"name","label":"Name","css":"input","kind":"text"},
                            {"key":"food","label":"Food preference","css":"select.food","kind":"select",
                             "options":["Veg","Non Veg"]}],
                 "rows":"{{ input.passengers }}"}}
      """;

  private static final String ADD_ON = """
      {"preset":"web","action":"browser.clickOneOf","version":1,"target":"sameBrowser",
       "choicePaths":["Insurance"],
       "inputs":{"options":[
         {"name":"Insurance","element":{"strategies":[{"by":"css","value":"#ins"}]}},
         {"name":"No insurance","element":{"strategies":[{"by":"css","value":"#noins"}]}}],
         "item":"{{ input.addOn }}"}}
      """;

  private static WorkflowNode node(String id, NodeType type, String config) {
    return new WorkflowNode(id, type, id, config == null ? null : Json.read(config),
        new WorkflowNode.RetryPolicy(1, 1, 1, 10));
  }

  private static WorkflowNode web(String id, String action, String text) {
    return node(id, NodeType.DEVICE_ACTION, """
        {"preset":"web","action":"%s","version":%d,"target":"sameBrowser",
         "inputs":{"element":{"strategies":[{"by":"text","value":"%s"}]}}}
        """.formatted(action, "browser.click".equals(action) ? 2 : 1, text));
  }

  /**
   * start → rows ─(path:p1)→ ok (Click "OK" in the popup), rows → addOn ─(choice:Insurance)→
   * nominee → finish, addOn → finish.
   */
  private static WorkflowGraph graph() {
    List<WorkflowNode> nodes = List.of(node("start", NodeType.TRIGGER, null),
        node("rows", NodeType.DEVICE_ACTION, ROWS.formatted("")),
        web("ok", "browser.click", "{{ input.answer }}"),
        node("addOn", NodeType.DEVICE_ACTION, ADD_ON),
        web("nominee", "browser.getText", "Nominee"),
        node("finish", NodeType.END, null));
    List<WorkflowEdge> edges = List.of(new WorkflowEdge("start", "rows", null),
        new WorkflowEdge("rows", "ok", "path:p1"), new WorkflowEdge("rows", "addOn", null),
        new WorkflowEdge("addOn", "nominee", "choice:Insurance"),
        new WorkflowEdge("addOn", "finish", null), new WorkflowEdge("nominee", "finish", null));
    return new WorkflowGraph(nodes, edges);
  }

  private static EngineHarness harness(WorkflowGraph graph) {
    EngineHarness h = new EngineHarness(graph);
    h.toolRule = AutonomyRule.ALLOW;
    h.deviceInputSchemas.put("browser.clickOneOf", Json.read("{\"type\":\"object\","
        + "\"properties\":{\"options\":{\"type\":\"array\"},\"item\":{\"type\":\"string\"}},"
        + "\"required\":[\"options\"]}"));
    h.deviceOutputs.put("browser.getText", Json.obj().put("text", "ok"));
    return h;
  }

  private static JsonNode passengers() {
    var list = Json.mapper().createArrayNode();
    list.addObject().put("name", "Asha").put("food", "Non Veg");
    list.addObject().put("name", "Ravi").put("food", "Veg");
    return list;
  }

  private static List<String> actions(EngineHarness h) {
    return h.deviceRequests.stream().map(r -> r.action()).toList();
  }

  @Test
  void aPopupPathRunsInsideTheStepAndTheChosenButtonsPathIsTaken() {
    EngineHarness h = harness(graph());
    h.deviceOutputs.put("browser.fillRows", Json.read("""
        {"rows":2,"added":1,"paths":[{"id":"p1","row":0,"field":"food",
          "steps":{"ok":{"clicked":true}}}]}"""));
    h.deviceOutputs.put("browser.clickOneOf", Json.obj().put("clicked", "Insurance"));

    var run = h.engine.start(h.workflow.getId(), 1, Json.obj().put("addOn", "Insurance")
        .put("answer", "OK").set("passengers", passengers()), "manual");

    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    // The popup's click is not a command of its own: it goes inside the rows step.
    assertThat(actions(h)).containsExactly("browser.fillRows", "browser.clickOneOf",
        "browser.getText");
    JsonNode path = h.deviceRequests.get(0).input().path("paths").get(0);
    assertThat(path.path("id").asText()).isEqualTo("p1");
    assertThat(path.path("field").asText()).isEqualTo("food");
    assertThat(path.path("on").asText()).isEqualTo("popup");
    assertThat(path.path("waitMs").asInt()).isEqualTo(PathSteps.DEFAULT_WAIT_MS);
    JsonNode step = path.path("steps").get(0);
    assertThat(step.path("key").asText()).isEqualTo("ok");
    assertThat(step.path("action").asText()).isEqualTo("browser.click");
    assertThat(step.path("version").asInt()).isEqualTo(2);
    // Its inputs are filled in for this run, like any step's.
    assertThat(step.path("input").path("element").path("strategies").get(0).path("value")
        .asText()).isEqualTo("OK");
    assertThat(h.step(run.id(), "ok").orElseThrow().getStatus()).isEqualTo(RunStepStatus.DONE);
    assertThat(h.step(run.id(), "ok").orElseThrow().getOutput().path("pathRuns").asInt())
        .isEqualTo(1);
    assertThat(h.step(run.id(), "nominee").orElseThrow().getStatus())
        .isEqualTo(RunStepStatus.DONE);
  }

  @Test
  void noPopupSkipsThePathAndAnotherChoiceTakesTheUsualWay() {
    EngineHarness h = harness(graph());
    h.deviceOutputs.put("browser.fillRows", Json.obj().put("rows", 2));
    h.deviceOutputs.put("browser.clickOneOf", Json.obj().put("clicked", "No insurance"));

    var run = h.engine.start(h.workflow.getId(), 1, Json.obj().put("addOn", "No insurance")
        .put("answer", "OK").set("passengers", passengers()), "manual");

    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    assertThat(actions(h)).containsExactly("browser.fillRows", "browser.clickOneOf");
    assertThat(h.step(run.id(), "ok").orElseThrow().getStatus())
        .isEqualTo(RunStepStatus.SKIPPED);
    assertThat(h.step(run.id(), "nominee").orElseThrow().getStatus())
        .isEqualTo(RunStepStatus.SKIPPED);
  }

  @Test
  void theChoiceIsMatchedWhateverItsCase() {
    EngineHarness h = harness(graph());
    h.deviceOutputs.put("browser.fillRows", Json.obj().put("rows", 2));
    h.deviceOutputs.put("browser.clickOneOf", Json.obj().put("clicked", " insurance "));
    var run = h.engine.start(h.workflow.getId(), 1, Json.obj().put("addOn", "Insurance")
        .put("answer", "OK").set("passengers", passengers()), "manual");
    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    assertThat(actions(h)).endsWith("browser.getText");
  }

  @Test
  void aStepWithoutPathsSendsNone() {
    WorkflowGraph g = graph();
    List<WorkflowEdge> edges = new ArrayList<>(g.edges());
    edges.removeIf(e -> "path:p1".equals(e.branch()));
    List<WorkflowNode> nodes = new ArrayList<>(g.nodes());
    nodes.removeIf(n -> n.id().equals("ok"));
    EngineHarness h = harness(new WorkflowGraph(nodes, edges));
    h.deviceOutputs.put("browser.fillRows", Json.obj().put("rows", 2));
    h.deviceOutputs.put("browser.clickOneOf", Json.obj().put("clicked", "No insurance"));
    h.engine.start(h.workflow.getId(), 1, Json.obj().put("addOn", "No insurance")
        .set("passengers", passengers()), "manual");
    // A path with no steps wired to it yet goes nowhere.
    assertThat(h.deviceRequests.get(0).input().has("paths")).isFalse();
  }

  @Test
  void anAsyncSidePathGoesInTheBackgroundAndItsFailureIsReportedNotFatal() {
    WorkflowGraph g = graph();
    List<WorkflowNode> nodes = new ArrayList<>(g.nodes());
    nodes.replaceAll(n -> n.id().equals("rows") ? node("rows", NodeType.DEVICE_ACTION,
        ROWS.formatted("").replace("\"label\":\"Food preference popup\"}",
            "\"label\":\"Food preference popup\",\"wait\":false}")) : n);
    EngineHarness h = harness(new WorkflowGraph(nodes, g.edges()));
    h.deviceOutputs.put("browser.fillRows", Json.read("""
        {"rows":2,"paths":[{"id":"p1","row":0,"field":"food","steps":{},"async":true,
          "error":"Path \\"Food preference popup\\": No OK button","failedStep":"ok"}]}"""));
    h.deviceOutputs.put("browser.clickOneOf", Json.obj().put("clicked", "No insurance"));

    var run = h.engine.start(h.workflow.getId(), 1, Json.obj().put("addOn", "No insurance")
        .put("answer", "OK").set("passengers", passengers()), "manual");

    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    assertThat(h.deviceRequests.get(0).input().path("paths").get(0).path("wait").asBoolean(true))
        .isFalse();
    assertThat(h.step(run.id(), "ok").orElseThrow().getStatus()).isEqualTo(RunStepStatus.FAILED);
    assertThat(h.raised).anyMatch(n -> n.kind() == com.jizza.engine.api.enums.NotificationKind.INFO
        && n.body().contains("Async side path 'Food preference popup'"));
  }

  @Test
  void aSidePathThatRunsBeforeItsFieldGoesToTheBrowserAsSuch() {
    WorkflowGraph g = graph();
    List<WorkflowNode> nodes = new ArrayList<>(g.nodes());
    nodes.replaceAll(n -> n.id().equals("rows") ? node("rows", NodeType.DEVICE_ACTION,
        ROWS.formatted("").replace("\"label\":\"Food preference popup\"}",
            "\"label\":\"Food preference popup\",\"when\":\"before\"}")) : n);
    EngineHarness h = harness(new WorkflowGraph(nodes, g.edges()));
    h.deviceOutputs.put("browser.fillRows", Json.obj().put("rows", 2));
    h.deviceOutputs.put("browser.clickOneOf", Json.obj().put("clicked", "No insurance"));
    var run = h.engine.start(h.workflow.getId(), 1, Json.obj().put("addOn", "No insurance")
        .put("answer", "OK").set("passengers", passengers()), "manual");
    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    JsonNode sent = h.deviceRequests.get(0).input().path("paths").get(0);
    assertThat(sent.path("when").asText()).isEqualTo("before");
    // Nothing to watch for before the field is set: it runs every time.
    assertThat(sent.path("on").asText()).isEqualTo("always");
  }

  // ---- what the validator refuses ------------------------------------------------------------

  private static void refused(WorkflowGraph graph, String message) {
    EngineHarness h = new EngineHarness(graph);
    assertThatThrownBy(() -> h.engine.start(h.workflow.getId(), 1, Json.obj(), "manual"))
        .isInstanceOf(ValidationException.class).hasMessageContaining(message);
  }

  private static WorkflowGraph with(List<WorkflowNode> extraNodes, List<WorkflowEdge> extraEdges,
                                    String rowsPaths) {
    List<WorkflowNode> nodes = new ArrayList<>(graph().nodes());
    if (rowsPaths != null) {
      nodes.replaceAll(n -> n.id().equals("rows")
          ? node("rows", NodeType.DEVICE_ACTION, ROWS.formatted(rowsPaths)) : n);
    }
    nodes.addAll(extraNodes);
    List<WorkflowEdge> edges = new ArrayList<>(graph().edges());
    edges.addAll(extraEdges);
    return new WorkflowGraph(nodes, edges);
  }

  @Test
  void aSidePathHoldsBrowserStepsOnly() {
    refused(with(List.of(node("tell", NodeType.NOTIFY, "{\"message\":\"hi\"}")),
        List.of(new WorkflowEdge("rows", "tell", "path:p2")),
        ",{\"id\":\"p2\",\"field\":\"name\"}"), "is not a browser step");
  }

  @Test
  void aSidePathGoesBackToItsStep() {
    refused(with(List.of(), List.of(new WorkflowEdge("ok", "finish", null)), null),
        "its last step has no way out");
  }

  @Test
  void nothingElseLeadsIntoASidePath() {
    refused(with(List.of(), List.of(new WorkflowEdge("nominee", "ok", null)), null),
        "also reached from elsewhere");
  }

  @Test
  void aPathMustBeOneTheStepHas() {
    refused(with(List.of(web("extra", "browser.click", "X")),
        List.of(new WorkflowEdge("rows", "extra", "path:p9")), null),
        "not one of its side paths");
    refused(with(List.of(web("extra", "browser.click", "X")),
        List.of(new WorkflowEdge("addOn", "extra", "choice:Meal")), null),
        "not one of its choice paths");
  }

  @Test
  void aPathThatRunsAlwaysNamesItsValue() {
    refused(with(List.of(), List.of(), ",{\"id\":\"p2\",\"field\":\"name\",\"on\":\"always\"}"),
        "needs the value it runs for");
  }

  @Test
  void aRadioGroupsChoiceIsReadFromItsSelectedValue() {
    WorkflowNode radio = node("r", NodeType.DEVICE_ACTION,
        "{\"action\":\"browser.selectRadio\",\"choicePaths\":[\"Yes\"]}");
    assertThat(PathSteps.chosen(radio, Json.read("{\"selected\":{\"value\":\"Yes\"}}")))
        .isEqualTo("Yes");
    assertThat(PathSteps.choiceTaken(radio, List.of(new WorkflowEdge("r", "x", "choice:yes")),
        Json.read("{\"selected\":{\"value\":\"Yes\"}}"))).isEqualTo("yes");
    assertThat(PathSteps.chosen(web("c", "browser.click", "x"), Json.obj())).isNull();
  }
}
