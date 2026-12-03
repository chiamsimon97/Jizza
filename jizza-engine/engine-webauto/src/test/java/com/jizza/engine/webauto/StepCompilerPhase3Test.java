package com.jizza.engine.webauto;

import static com.jizza.engine.webauto.StepCompilerPhase2Test.CLICK_DONE;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.EACH;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.END_EACH;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.OPEN;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.PICK;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.READ_FARE;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.SEARCH_IN_LOOP;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.action;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.nodeOfType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Recorder Phase 3 (G8+): a named value read before a loop, used by the steps inside it. */
class StepCompilerPhase3Test {

  /** Inside the loop: types the fare read before it. */
  static final JsonNode TYPE_FARE_IN_LOOP = Json.read("""
      {"seq":12,"action":"browser.setText","version":1,"label":"Set Amount",
       "input":{"element":{"strategies":[{"by":"css","value":"#amount"}]},"text":"2,345"},
       "meta":{"url":"https://portal.example.com/pay"},
       "mappings":{"text":{"from":{"variable":"fare","key":"value"}}}}""");

  @Test
  void aValueReadBeforeALoopIsGivenToEachItemWhole() {
    StepCompilerPhase2Test.Saved saved = new StepCompilerPhase2Test.Saved();
    var graph = StepCompiler.compile("https://portal.example.com",
        List.of(OPEN, READ_FARE, EACH, PICK, TYPE_FARE_IN_LOOP, SEARCH_IN_LOOP, END_EACH, CLICK_DONE),
        "Invoices", saved);

    JsonNode each = nodeOfType(graph, "FOR_EACH").path("config");
    assertThat(each.path("inputExpr").asText()).isEqualTo(
        "{'invoice': item.label, 'index': index, 'customer': input.customer, 'fare': nodes.fare}");
    ObjectNode child = saved.graphs.get(0);
    JsonNode set = action(child, "browser.setText");
    assertThat(set.path("config").path("inputs").path("text").asText()).isEqualTo("{{ input.fare.value }}");
    assertThat(set.path("config").path("recorded").path("text").asText()).isEqualTo("2,345");
    JsonNode inputs = nodeOfType(child, "TRIGGER").path("config").path("inputs");
    List<String> names = new ArrayList<>();
    inputs.forEach(f -> names.add(f.path("name").asText() + ":" + f.path("type").asText()));
    assertThat(names).containsExactly("invoice:text", "index:number", "fare:map", "customer:text");
    // The recording itself asks for no input for it: it is read on the page.
    JsonNode parentInputs = nodeOfType(graph, "TRIGGER").path("config").path("inputs");
    assertThat(parentInputs).hasSize(1);
    assertThat(parentInputs.get(0).path("name").asText()).isEqualTo("customer");
  }

  @Test
  void itReadsBackAsTheValueReadBeforeTheLoopAndCompilesTheSame() {
    StepCompilerPhase2Test.Saved saved = new StepCompilerPhase2Test.Saved();
    var graph = StepCompiler.compile("https://portal.example.com",
        List.of(OPEN, READ_FARE, EACH, PICK, TYPE_FARE_IN_LOOP, END_EACH, CLICK_DONE), "Invoices", saved);

    var steps = RecordingGraph.open(graph, id -> saved.ids.get(0).toString().equals(id)
        ? saved.graphs.get(0) : null).steps();
    ObjectNode set = steps.stream().filter(s -> "browser.setText".equals(s.path("action").asText()))
        .findFirst().orElseThrow();
    assertThat(set.path("mappings").path("text").path("from").path("variable").asText()).isEqualTo("fare");
    assertThat(set.path("mappings").path("text").path("from").path("key").asText()).isEqualTo("value");
    assertThat(set.path("input").path("text").asText()).isEqualTo("2,345");

    StepCompilerPhase2Test.Saved again = new StepCompilerPhase2Test.Saved();
    var recompiled = StepCompiler.compile("https://portal.example.com", new ArrayList<>(steps),
        "Invoices", again);
    assertThat(again.graphs.get(0).toString()).isEqualTo(saved.graphs.get(0).toString());
    assertThat(recompiled.path("nodes").toString().replace(again.ids.get(0).toString(), "ID"))
        .isEqualTo(graph.path("nodes").toString().replace(saved.ids.get(0).toString(), "ID"));
  }

  @Test
  void aForwardedValueCannotShareANameWithAnInputOrTheItem() {
    StepCompilerPhase2Test.Saved saved = new StepCompilerPhase2Test.Saved();
    // The loop's item is called "fare" too.
    JsonNode sameItem = Json.read(EACH.toString().replace("\"inputName\":\"invoice\"", "\"inputName\":\"fare\""));
    assertThatThrownBy(() -> StepCompiler.compile("https://x.test",
        List.of(OPEN, READ_FARE, sameItem, TYPE_FARE_IN_LOOP, END_EACH), "R", saved))
        .isInstanceOf(ValidationException.class).hasMessageContaining("'fare' names both");
    // A run input named "fare" used in the same loop.
    JsonNode input = Json.read(SEARCH_IN_LOOP.toString().replace("\"name\":\"customer\"", "\"name\":\"fare\""));
    assertThatThrownBy(() -> StepCompiler.compile("https://x.test",
        List.of(OPEN, READ_FARE, EACH, TYPE_FARE_IN_LOOP, input, END_EACH), "R", saved))
        .isInstanceOf(ValidationException.class).hasMessageContaining("'fare' names both");
    assertThatThrownBy(() -> StepCompiler.compile("https://x.test",
        List.of(OPEN, READ_FARE, EACH, input, TYPE_FARE_IN_LOOP, END_EACH), "R", saved))
        .isInstanceOf(ValidationException.class).hasMessageContaining("'fare' names both");
  }
}
