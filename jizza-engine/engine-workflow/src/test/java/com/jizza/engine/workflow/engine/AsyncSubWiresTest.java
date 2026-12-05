package com.jizza.engine.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jizza.engine.api.enums.AutonomyRule;
import com.jizza.engine.api.enums.NodeType;
import com.jizza.engine.api.enums.NotificationKind;
import com.jizza.engine.api.enums.RunStatus;
import com.jizza.engine.api.enums.RunStepStatus;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workflow.graph.WorkflowEdge;
import com.jizza.engine.api.workflow.graph.WorkflowGraph;
import com.jizza.engine.api.workflow.graph.WorkflowNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Async sub wires: a step starts a sub thread that nothing on the main line waits for. With a
 * choice, it starts only when the step made that choice. A sub thread that fails doesn't hold the
 * run.
 */
class AsyncSubWiresTest {

  private static final String ADD_ON = """
      {"preset":"web","action":"browser.clickOneOf","version":1,"target":"sameBrowser",
       "choicePaths":["Insurance"],
       "asyncPaths":[{"id":"a1","choice":"Insurance","label":"Note the insurance"},
                     {"id":"a2","label":"Log every add-on"}],
       "inputs":{"options":[
         {"name":"Insurance","element":{"strategies":[{"by":"css","value":"#ins"}]}},
         {"name":"No insurance","element":{"strategies":[{"by":"css","value":"#noins"}]}}],
         "item":"{{ input.addOn }}"}}
      """;

  private static WorkflowNode node(String id, NodeType type, String config) {
    return new WorkflowNode(id, type, id, config == null ? null : Json.read(config),
        new WorkflowNode.RetryPolicy(1, 1, 1, 10));
  }

  private static WorkflowNode transform(String id) {
    return node(id, NodeType.TRANSFORM, "{\"expression\":\"'" + id + " done'\"}");
  }

  private static WorkflowNode web(String id, String action) {
    return node(id, NodeType.DEVICE_ACTION, """
        {"preset":"web","action":"%s","version":1,"target":"sameBrowser",
         "inputs":{"element":{"strategies":[{"by":"text","value":"%s"}]}}}
        """.formatted(action, id));
  }

  /**
   * start → addOn → pay → finish; addOn ─(async:a1, Insurance)→ noteIns; addOn ─(async:a2)→ log1 →
   * log2. Insurance also has its own choice path to nominee → pay.
   */
  private static WorkflowGraph graph(WorkflowNode log2) {
    List<WorkflowNode> nodes = List.of(node("start", NodeType.TRIGGER, null),
        node("addOn", NodeType.DEVICE_ACTION, ADD_ON), transform("noteIns"), transform("log1"),
        log2, web("nominee", "browser.getText"), web("pay", "browser.getText"),
        node("finish", NodeType.END, null));
    List<WorkflowEdge> edges = List.of(new WorkflowEdge("start", "addOn", null),
        new WorkflowEdge("addOn", "pay", null),
        new WorkflowEdge("addOn", "nominee", "choice:Insurance"),
        new WorkflowEdge("nominee", "pay", null),
        new WorkflowEdge("addOn", "noteIns", "async:a1"),
        new WorkflowEdge("addOn", "log1", "async:a2"), new WorkflowEdge("log1", "log2", null),
        new WorkflowEdge("pay", "finish", null));
    return new WorkflowGraph(nodes, edges);
  }

  private static EngineHarness harness(WorkflowGraph graph, String clicked) {
    EngineHarness h = new EngineHarness(graph);
    h.toolRule = AutonomyRule.ALLOW;
    h.deviceInputSchemas.put("browser.clickOneOf", Json.read("{\"type\":\"object\","
        + "\"properties\":{\"options\":{\"type\":\"array\"},\"item\":{\"type\":\"string\"}},"
        + "\"required\":[\"options\"]}"));
    h.deviceOutputs.put("browser.getText", Json.obj().put("text", "ok"));
    h.deviceOutputs.put("browser.clickOneOf", Json.obj().put("clicked", clicked));
    return h;
  }

  private static RunStepStatus status(EngineHarness h, java.util.UUID run, String id) {
    return h.step(run, id).orElseThrow().getStatus();
  }

  @Test
  void theChosenOptionsSubThreadAndTheAlwaysOneRunAndTheMainLineGoesOn() {
    EngineHarness h = harness(graph(transform("log2")), "Insurance");
    var run = h.engine.start(h.workflow.getId(), 1, Json.obj().put("addOn", "Insurance"), "manual");
    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    assertThat(status(h, run.id(), "noteIns")).isEqualTo(RunStepStatus.DONE);
    assertThat(status(h, run.id(), "log1")).isEqualTo(RunStepStatus.DONE);
    assertThat(status(h, run.id(), "log2")).isEqualTo(RunStepStatus.DONE);
    assertThat(status(h, run.id(), "pay")).isEqualTo(RunStepStatus.DONE);
  }

  @Test
  void anotherChoiceSkipsItsSubThreadButNotTheOneWithoutAChoice() {
    EngineHarness h = harness(graph(transform("log2")), "No insurance");
    var run = h.engine.start(h.workflow.getId(), 1, Json.obj().put("addOn", "No insurance"),
        "manual");
    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    assertThat(status(h, run.id(), "noteIns")).isEqualTo(RunStepStatus.SKIPPED);
    assertThat(status(h, run.id(), "nominee")).isEqualTo(RunStepStatus.SKIPPED);
    assertThat(status(h, run.id(), "log2")).isEqualTo(RunStepStatus.DONE);
  }

  @Test
  void aFailingSubThreadStepIsReportedAndTheRunCarriesOn() {
    // A device action no device has fails for good.
    WorkflowNode broken = node("log2", NodeType.DEVICE_ACTION,
        "{\"action\":\"phone.sendSms\",\"version\":1,\"inputs\":{}}");
    EngineHarness h = harness(graph(broken), "No insurance");
    var run = h.engine.start(h.workflow.getId(), 1, Json.obj().put("addOn", "No insurance"),
        "manual");
    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    assertThat(status(h, run.id(), "log2")).isEqualTo(RunStepStatus.FAILED);
    assertThat(status(h, run.id(), "pay")).isEqualTo(RunStepStatus.DONE);
    assertThat(h.raised).anyMatch(n -> n.kind() == NotificationKind.INFO
        && n.body().contains("Sub thread step 'log2' failed"));
    assertThat(h.raised).noneMatch(n -> n.kind() == NotificationKind.INSTRUCTION_REQUIRED);
  }

  // ---- what the validator refuses ------------------------------------------------------------

  private static void refused(WorkflowGraph graph, String message) {
    EngineHarness h = new EngineHarness(graph);
    assertThatThrownBy(() -> h.engine.start(h.workflow.getId(), 1, Json.obj(), "manual"))
        .isInstanceOf(ValidationException.class).hasMessageContaining(message);
  }

  private static WorkflowGraph plus(WorkflowNode log2, List<WorkflowEdge> extra) {
    WorkflowGraph g = graph(log2);
    List<WorkflowEdge> edges = new ArrayList<>(g.edges());
    edges.addAll(extra);
    return new WorkflowGraph(g.nodes(), edges);
  }

  @Test
  void aSubThreadHoldsNoBrowserSteps() {
    refused(graph(web("log2", "browser.click")), "is a browser step");
  }

  @Test
  void aSubThreadEndsOnItsOwn() {
    refused(plus(transform("log2"), List.of(new WorkflowEdge("log2", "finish", null))),
        "leads to the end");
    refused(plus(transform("log2"), List.of(new WorkflowEdge("log2", "pay", null))),
        "is also reached from elsewhere");
  }

  @Test
  void aWireMustBeOneTheStepHas() {
    refused(plus(transform("log2"), List.of(new WorkflowEdge("addOn", "pay", "async:zz"))),
        "not one of its async sub wires");
  }

  @Test
  void anyKindOfStepMayStartOne() {
    // A Paths step: its own cases, plus an async sub wire.
    List<WorkflowNode> nodes = List.of(node("start", NodeType.TRIGGER, null),
        node("which", NodeType.SWITCH, """
            {"cases":[{"id":"c1","label":"big","condition":"true"}],
             "asyncPaths":[{"id":"a1"}]}"""),
        transform("big"), transform("other"), transform("note"), node("finish", NodeType.END, null));
    List<WorkflowEdge> edges = List.of(new WorkflowEdge("start", "which", null),
        new WorkflowEdge("which", "big", "c1"), new WorkflowEdge("which", "other", "else"),
        new WorkflowEdge("which", "note", "async:a1"),
        new WorkflowEdge("big", "finish", null), new WorkflowEdge("other", "finish", null));
    EngineHarness h = new EngineHarness(new WorkflowGraph(nodes, edges));
    var run = h.engine.start(h.workflow.getId(), 1, Json.obj(), "manual");
    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    assertThat(status(h, run.id(), "note")).isEqualTo(RunStepStatus.DONE);
    assertThat(status(h, run.id(), "big")).isEqualTo(RunStepStatus.DONE);
    assertThat(status(h, run.id(), "other")).isEqualTo(RunStepStatus.SKIPPED);
  }
}
