package com.jizza.engine.webauto;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workflow.graph.PathSteps;
import com.jizza.engine.api.workflow.graph.WorkflowEdge;
import com.jizza.engine.api.workflow.graph.WorkflowGraph;
import com.jizza.engine.api.workflow.graph.WorkflowNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Steps recorded on a path ({@code meta.path}): the IRCTC "Non-veg option…" popup recorded while
 * filling passenger rows becomes a side path of the Food preference column, and steps recorded
 * under one button of a group become that button's path. Reading the workflow back gives the
 * same steps.
 */
class RecordedPathsTest {

  private static JsonNode step(String json) {
    return Json.read(json);
  }

  private static final JsonNode OPEN = step("""
      {"seq":0,"action":"browser.open","version":2,"label":"Open IRCTC",
       "input":{"url":"https://www.irctc.co.in"},"meta":{}}""");
  private static final JsonNode ROWS = step("""
      {"seq":1,"action":"browser.fillRows","version":1,"label":"Fill a row for each passenger",
       "input":{"row":{"strategies":[{"by":"css","value":"app-passenger"}]},"rowCss":"app-passenger",
                "columns":[{"key":"name","label":"Name","css":"input","kind":"text"},
                           {"key":"food","label":"Food preference","css":"select","kind":"select"}],
                "rows":[{"name":"Asha","food":"Non Veg"}]},"meta":{}}""");
  private static final JsonNode OK = step("""
      {"seq":2,"action":"browser.click","version":2,"label":"Click \\"OK\\"",
       "input":{"element":{"strategies":[{"by":"text","value":"OK"}]}},
       "meta":{"path":{"parent":1,"field":"food","value":"Non Veg","on":"popup"}}}""");
  private static final JsonNode ADD_ON = step("""
      {"seq":3,"action":"browser.clickOneOf","version":1,"label":"Choose add-on",
       "input":{"options":[{"name":"Insurance","element":{"strategies":[{"by":"css","value":"#i"}]}},
                           {"name":"No insurance","element":{"strategies":[{"by":"css","value":"#n"}]}}],
                "item":"No insurance"},"meta":{}}""");
  private static final JsonNode NOMINEE = step("""
      {"seq":5,"action":"browser.setText","version":1,"label":"Nominee",
       "input":{"element":{"strategies":[{"by":"css","value":"#nominee"}]},"text":"Ravi"},
       "meta":{"path":{"parent":3,"choice":"Insurance"}}}""");
  private static final JsonNode PAY = step("""
      {"seq":4,"action":"browser.click","version":2,"label":"Continue",
       "input":{"element":{"strategies":[{"by":"text","value":"Continue"}]}},"meta":{}}""");

  private static WorkflowGraph compiled() {
    ObjectNode graph = StepCompiler.compile("https://www.irctc.co.in",
        List.of(OPEN, ROWS, OK, ADD_ON, PAY, NOMINEE));
    WorkflowGraph g = WorkflowGraph.from(graph);
    g.validate();
    return g;
  }

  private static WorkflowNode byLabel(WorkflowGraph g, String label) {
    return g.nodes().stream().filter(n -> label.equals(n.label())).findFirst().orElseThrow();
  }

  @Test
  void aPopupRecordedInsideTheRowsIsASidePathOfItsColumn() {
    WorkflowGraph g = compiled();
    WorkflowNode rows = byLabel(g, "Fill a row for each passenger");
    var paths = PathSteps.sidePaths(rows);
    assertThat(paths).hasSize(1);
    assertThat(paths.get(0).id()).isEqualTo("p1");
    assertThat(paths.get(0).field()).isEqualTo("food");
    assertThat(paths.get(0).value()).isEqualTo("Non Veg");
    assertThat(paths.get(0).on()).isEqualTo("popup");
    List<WorkflowNode> chain = PathSteps.chain(g, rows.id(), "p1");
    assertThat(chain).extracting(WorkflowNode::label).containsExactly("Click \"OK\"");
    // The rows stay one step: the main line goes on to the add-on, the popup step goes back.
    assertThat(g.outgoing(rows.id())).extracting(WorkflowEdge::branch)
        .containsExactlyInAnyOrder("path:p1", null);
    assertThat(g.outgoing(chain.get(0).id())).isEmpty();
    assertThat(g.next(rows.id(), null)).contains(byLabel(g, "Choose add-on").id());
  }

  @Test
  void stepsRecordedUnderAButtonAreItsPathAndJoinTheMainLineAfter() {
    WorkflowGraph g = compiled();
    WorkflowNode addOn = byLabel(g, "Choose add-on");
    assertThat(PathSteps.choicePaths(addOn)).containsExactly("Insurance");
    WorkflowNode nominee = byLabel(g, "Nominee");
    WorkflowNode pay = byLabel(g, "Continue");
    assertThat(g.outgoing(addOn.id())).extracting(e -> e.branch() + ">" + e.to())
        .containsExactlyInAnyOrder("choice:Insurance>" + nominee.id(), "null>" + pay.id());
    assertThat(g.outgoing(nominee.id())).extracting(WorkflowEdge::to).containsExactly(pay.id());
  }

  @Test
  void readingTheWorkflowBackGivesThePathsAgain() {
    ObjectNode graph = StepCompiler.compile("https://www.irctc.co.in",
        List.of(OPEN, ROWS, OK, ADD_ON, PAY, NOMINEE));
    RecordingGraph.Opened opened = RecordingGraph.open(graph);
    List<ObjectNode> steps = opened.steps();
    List<String> labels = new ArrayList<>();
    steps.forEach(s -> labels.add(s.path("label").asText()));
    int rows = labels.indexOf("Fill a row for each passenger");
    int addOn = labels.indexOf("Choose add-on");
    JsonNode ok = steps.get(labels.indexOf("Click \"OK\"")).path("meta").path("path");
    assertThat(ok.path("parent").asInt()).isEqualTo(rows);
    assertThat(ok.path("field").asText()).isEqualTo("food");
    assertThat(ok.path("value").asText()).isEqualTo("Non Veg");
    JsonNode nominee = steps.get(labels.indexOf("Nominee")).path("meta").path("path");
    assertThat(nominee.path("parent").asInt()).isEqualTo(addOn);
    assertThat(nominee.path("choice").asText()).isEqualTo("Insurance");
    assertThat(steps.get(labels.indexOf("Continue")).path("meta").has("path")).isFalse();

    // Compiled again with the places as seqs, it is the same workflow.
    List<JsonNode> again = new ArrayList<>();
    for (int i = 0; i < steps.size(); i++) again.add(steps.get(i).deepCopy().put("seq", i));
    WorkflowGraph g = WorkflowGraph.from(StepCompiler.compile(opened.startUrl(), again));
    g.validate();
    WorkflowNode rowsNode = byLabel(g, "Fill a row for each passenger");
    assertThat(PathSteps.sidePaths(rowsNode)).hasSize(1);
    assertThat(PathSteps.chain(g, rowsNode.id(), PathSteps.sidePaths(rowsNode).get(0).id()))
        .hasSize(1);
    assertThat(PathSteps.choicePaths(byLabel(g, "Choose add-on"))).containsExactly("Insurance");
  }

  @Test
  void aPathWhoseParentIsMissingStaysOnTheMainLine() {
    ObjectNode lost = ((ObjectNode) OK.deepCopy());
    ((ObjectNode) lost.get("meta").get("path")).put("parent", 99);
    WorkflowGraph g = WorkflowGraph.from(StepCompiler.compile("https://www.irctc.co.in",
        List.of(OPEN, ROWS, lost)));
    g.validate();
    assertThat(g.edges()).allMatch(e -> e.branch() == null);
  }
}
