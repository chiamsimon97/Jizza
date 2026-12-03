package com.jizza.engine.webauto;

import static com.jizza.engine.webauto.StepCompilerPhase2Test.CLICK_DONE;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.EACH;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.END_EACH;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.END_IF;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.IF_CHEAP;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.OPEN;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.PICK;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.READ_FARE;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.READ_TOTAL;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.SEARCH_IN_LOOP;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.TYPE_FARE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Recorder Phase 2 steps read back from their graph (Edit recording), and compiled again. */
class RecordingGraphPhase2Test {

  private static List<String> actions(List<ObjectNode> steps) {
    List<String> out = new ArrayList<>();
    steps.forEach(s -> out.add(s.path("action").asText()));
    return out;
  }

  private static ObjectNode find(List<ObjectNode> steps, String action) {
    return steps.stream().filter(s -> action.equals(s.path("action").asText())).findFirst()
        .orElseThrow();
  }

  @Test
  void aValueConditionAndItsNoteReadBackAsTheSameCondition() {
    var graph = StepCompiler.compile("https://portal.example.com",
        List.of(OPEN, IF_CHEAP, CLICK_DONE, END_IF));
    var steps = RecordingGraph.open(graph).steps();

    assertThat(actions(steps)).containsExactly("browser.open", "flow.if", "browser.click",
        "flow.endIf", "browser.close");
    ObjectNode condition = find(steps, "flow.if");
    assertThat(condition.path("input").path("when").asText()).isEqualTo("check");
    JsonNode check = condition.path("input").path("check");
    assertThat(check.path("check").asText()).isEqualTo("number");
    assertThat(check.path("compare").asText()).isEqualTo("lte");
    assertThat(check.path("number").asInt()).isEqualTo(3000);
    assertThat(check.path("element").isObject()).isTrue();
    assertThat(check.has("soft")).isFalse();
    assertThat(condition.path("input").path("timeoutMs").asInt()).isEqualTo(2000);
    assertThat(condition.path("meta").path("note").asText()).isEqualTo("Only book cheap fares");

    var again = StepCompiler.compile("https://portal.example.com", new ArrayList<>(steps));
    assertThat(again.path("nodes").toString()).isEqualTo(graph.path("nodes").toString());
  }

  @Test
  void aNamedValueAndAValueTakenFromItReadBack() {
    var graph = StepCompiler.compile("https://portal.example.com", List.of(OPEN, READ_FARE, TYPE_FARE));
    var steps = RecordingGraph.open(graph).steps();

    ObjectNode read = find(steps, "browser.getText");
    assertThat(read.path("nodeId").asText()).isEqualTo("fare");
    assertThat(read.path("meta").path("variable").asText()).isEqualTo("fare");
    assertThat(read.path("meta").has("config")).isFalse();
    ObjectNode set = find(steps, "browser.setText");
    assertThat(set.path("input").path("text").asText()).isEqualTo("2,345");
    assertThat(set.path("mappings").path("text").path("from").path("variable").asText()).isEqualTo("fare");
    assertThat(set.path("mappings").path("text").path("from").path("key").asText()).isEqualTo("text");

    var again = StepCompiler.compile("https://portal.example.com", new ArrayList<>(steps));
    assertThat(again.path("nodes").toString()).isEqualTo(graph.path("nodes").toString());

    // For the browser's test run: the value recorded stands in for the one read.
    JsonNode forBrowser = EditSteps.forBrowser(set, Json.obj());
    assertThat(forBrowser.path("input").path("text").asText()).isEqualTo("2,345");
    set.with("input").put("text", "");
    assertThat(EditSteps.forBrowser(set, Json.obj()).path("input").path("text").asText())
        .isEqualTo("{{ nodes.fare.text }}");
  }

  @Test
  void aLoopReadsBackWithTheStepsOfTheWorkflowItRuns() {
    StepCompilerPhase2Test.Saved saved = new StepCompilerPhase2Test.Saved();
    var graph = StepCompiler.compile("https://portal.example.com",
        List.of(OPEN, EACH, PICK, SEARCH_IN_LOOP, READ_TOTAL, END_EACH, CLICK_DONE), "Invoices", saved);

    var opened = RecordingGraph.open(graph, id -> saved.ids.get(0).toString().equals(id)
        ? saved.graphs.get(0) : null);
    var steps = opened.steps();
    assertThat(actions(steps)).containsExactly("browser.open", "flow.each", "browser.clickItem",
        "browser.setText", "browser.getText", "flow.endEach", "browser.click", "browser.close");
    ObjectNode each = find(steps, "flow.each");
    assertThat(each.path("label").asText()).isEqualTo("Repeat for each \"Invoice\"");
    assertThat(each.path("input").path("list").path("itemCss").asText()).isEqualTo("li.invoice");
    assertThat(each.path("input").path("max").asInt()).isEqualTo(25);
    assertThat(each.path("input").path("inputName").asText()).isEqualTo("invoice");
    assertThat(each.path("meta").path("childId").asText()).isEqualTo(saved.ids.get(0).toString());
    assertThat(each.path("meta").path("list").path("title").asText()).isEqualTo("Invoice");
    // The item chosen while recording, and the recording's own input.
    ObjectNode pick = find(steps, "browser.clickItem");
    assertThat(pick.path("input").path("item").asText()).isEqualTo("INV-1");
    assertThat(pick.has("mappings")).isFalse();
    ObjectNode search = find(steps, "browser.setText");
    assertThat(search.path("mappings").path("text").path("name").asText()).isEqualTo("customer");
    assertThat(search.path("input").path("text").asText()).isEqualTo("Acme");

    // Saved again, the loop keeps its node ids and compiles the same.
    StepCompilerPhase2Test.Saved again = new StepCompilerPhase2Test.Saved();
    var recompiled = StepCompiler.compile("https://portal.example.com", new ArrayList<>(steps),
        "Invoices", again);
    assertThat(again.graphs.get(0).toString()).isEqualTo(saved.graphs.get(0).toString());
    assertThat(recompiled.path("nodes").toString().replace(again.ids.get(0).toString(), "ID"))
        .isEqualTo(graph.path("nodes").toString().replace(saved.ids.get(0).toString(), "ID"));

    // Without the workflow it runs, it can only be changed in the builder.
    assertThatThrownBy(() -> RecordingGraph.open(graph, id -> null))
        .isInstanceOf(ValidationException.class).hasMessageContaining("builder");
  }

  @Test
  void aNoteAndATooLargeStepReadBack() {
    JsonNode noted = Json.read(CLICK_DONE.toString().replace("\"meta\":{}",
        "\"meta\":{\"note\":\"The site asks twice\"}"));
    JsonNode tooLarge = Json.read("""
        {"seq":4,"action":"browser.fillForm","version":1,"label":"Fill Booking form",
         "input":{},"disabled":true,"meta":{"tooLarge":true}}""");
    var steps = RecordingGraph.open(StepCompiler.compile("https://x.test",
        List.of(OPEN, tooLarge, noted))).steps();
    ObjectNode click = find(steps, "browser.click");
    assertThat(click.path("meta").path("note").asText()).isEqualTo("The site asks twice");
    ObjectNode big = find(steps, "browser.fillForm");
    assertThat(big.path("meta").path("tooLarge").asBoolean()).isTrue();
    assertThat(big.path("disabled").asBoolean()).isTrue();
  }
}
