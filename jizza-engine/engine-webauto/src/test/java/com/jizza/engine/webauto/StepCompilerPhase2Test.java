package com.jizza.engine.webauto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workflow.graph.RecordedLoops;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Recorder Phase 2: value conditions, named values, loops, notes and oversized steps. */
class StepCompilerPhase2Test {

  private static JsonNode step(String json) {
    return Json.read(json);
  }

  static final JsonNode OPEN = step("""
      {"seq":0,"action":"browser.open","version":2,"label":"Open portal",
       "input":{"url":"https://portal.example.com"},"meta":{}}""");
  static final JsonNode READ_FARE = step("""
      {"seq":1,"action":"browser.getText","version":1,"label":"Read Fare",
       "input":{"element":{"label":"Fare","strategies":[{"by":"css","value":"#fare"}]}},
       "meta":{"variable":"fare","readAs":{"as":"money"}}}""");
  static final JsonNode TYPE_FARE = step("""
      {"seq":2,"action":"browser.setText","version":1,"label":"Set Amount",
       "input":{"element":{"strategies":[{"by":"css","value":"#amount"}]},"text":"2,345"},
       "meta":{"url":"https://portal.example.com/pay"},
       "mappings":{"text":{"from":{"variable":"fare","key":"text"}}}}""");
  static final JsonNode IF_CHEAP = step("""
      {"seq":3,"action":"flow.if","version":1,"label":"Only if \\"Fare\\" is at most 3000",
       "input":{"when":"check","timeoutMs":2000,
                "check":{"check":"number","compare":"lte","number":3000,
                         "element":{"label":"Fare","strategies":[{"by":"css","value":"#fare"}]}}},
       "meta":{"note":"Only book cheap fares"}}""");
  static final JsonNode IF_STATUS = step("""
      {"seq":3,"action":"flow.if","version":1,"label":"Only if \\"Status\\" says \\"AVAILABLE\\"",
       "input":{"when":"check",
                "check":{"check":"text","text":"AVAILABLE","match":"contains",
                         "element":{"label":"Status","strategies":[{"by":"css","value":"#status"}]}}},
       "meta":{}}""");
  static final JsonNode END_IF = step("""
      {"seq":5,"action":"flow.endIf","version":1,"label":"End","input":{},"meta":{}}""");
  static final JsonNode EACH = step("""
      {"seq":10,"action":"flow.each","version":1,"label":"Repeat for each \\"Invoice\\"",
       "input":{"list":{"itemCss":"li.invoice","titleCss":".no",
                        "element":{"strategies":[{"by":"css","value":"li.invoice:nth-child(1)"}]}},
                "max":25,"inputName":"invoice"},
       "meta":{"list":{"title":"Invoice","count":3,"options":["INV-1","INV-2","INV-3"]}}}""");
  static final JsonNode PICK = step("""
      {"seq":11,"action":"browser.clickItem","version":1,"label":"Choose Invoice \\"INV-1\\"",
       "input":{"element":{"strategies":[{"by":"css","value":"li.invoice"}]},
                "itemCss":"li.invoice","item":"INV-1"},
       "meta":{"list":{"title":"Invoice"}}}""");
  static final JsonNode SEARCH_IN_LOOP = step("""
      {"seq":12,"action":"browser.setText","version":1,"label":"Set Search",
       "input":{"element":{"strategies":[{"by":"css","value":"#q"}]},"text":"Acme"},
       "meta":{},
       "mappings":{"text":{"name":"customer","type":"text","default":"Acme"}}}""");
  static final JsonNode READ_TOTAL = step("""
      {"seq":13,"action":"browser.getText","version":1,"label":"Read Total",
       "input":{"element":{"strategies":[{"by":"css","value":"#total"}]}},"meta":{}}""");
  static final JsonNode END_EACH = step("""
      {"seq":14,"action":"flow.endEach","version":1,"label":"End of loop","input":{},"meta":{}}""");
  static final JsonNode CLICK_DONE = step("""
      {"seq":15,"action":"browser.click","version":2,"label":"Click Done",
       "input":{"element":{"strategies":[{"by":"css","value":"#done"}]}},"meta":{}}""");

  /** Keeps each loop's graph as it would be saved, and names it. */
  static final class Saved implements StepCompiler.Children {
    final List<ObjectNode> graphs = new ArrayList<>();
    final List<String> names = new ArrayList<>();
    final List<UUID> ids = new ArrayList<>();

    @Override
    public StepCompiler.Child save(String name, ObjectNode graph, JsonNode each) {
      graphs.add(graph);
      names.add(name);
      UUID id = UUID.randomUUID();
      ids.add(id);
      return new StepCompiler.Child(id, name,
          com.jizza.engine.api.workflow.graph.WorkflowGraph.from(graph).fingerprint());
    }
  }

  static JsonNode node(JsonNode graph, String id) {
    for (JsonNode n : graph.path("nodes")) if (id.equals(n.path("id").asText())) return n;
    throw new AssertionError("no node " + id + " in " + graph);
  }

  static JsonNode nodeOfType(JsonNode graph, String type) {
    for (JsonNode n : graph.path("nodes")) if (type.equals(n.path("type").asText())) return n;
    throw new AssertionError("no " + type);
  }

  static JsonNode action(JsonNode graph, String action) {
    for (JsonNode n : graph.path("nodes")) {
      if (action.equals(n.path("config").path("action").asText())) return n;
    }
    throw new AssertionError("no " + action);
  }

  static List<String> actions(JsonNode graph) {
    List<String> out = new ArrayList<>();
    graph.path("nodes").forEach(n -> out.add(n.path("config").path("action").asText(n.path("type").asText())));
    return out;
  }

  // ---- G7b value conditions ---------------------------------------------------------------

  @Test
  void aValueConditionIsASoftCheckWhosePassedTakesTheBranch() {
    var graph = StepCompiler.compile("https://portal.example.com",
        List.of(OPEN, IF_STATUS, step(CLICK_DONE.toString()), END_IF));

    JsonNode check = action(graph, "browser.assert");
    JsonNode inputs = check.path("config").path("inputs");
    assertThat(inputs.path("check").asText()).isEqualTo("text");
    assertThat(inputs.path("text").asText()).isEqualTo("AVAILABLE");
    assertThat(inputs.path("element").isObject()).isTrue();
    assertThat(inputs.path("soft").asBoolean()).isTrue();
    assertThat(inputs.path("timeoutMs").asInt()).isEqualTo(3000);
    assertThat(check.path("config").path("ifCheck").asBoolean()).isTrue();
    JsonNode branch = nodeOfType(graph, "BRANCH");
    assertThat(branch.path("config").path("condition").asText())
        .isEqualTo("nodes." + check.path("id").asText() + ".passed == true");
    assertThat(branch.path("config").path("when").asText()).isEqualTo("check");
    assertThat(branch.path("config").path("recordedIf").asBoolean()).isTrue();
  }

  @Test
  void aNumberConditionComparesTheNumberAndKeepsItsNote() {
    var graph = StepCompiler.compile("https://portal.example.com",
        List.of(OPEN, IF_CHEAP, CLICK_DONE, END_IF));

    JsonNode check = action(graph, "browser.assert");
    JsonNode inputs = check.path("config").path("inputs");
    assertThat(inputs.path("check").asText()).isEqualTo("number");
    assertThat(inputs.path("compare").asText()).isEqualTo("lte");
    assertThat(inputs.path("number").asInt()).isEqualTo(3000);
    assertThat(inputs.path("timeoutMs").asInt()).isEqualTo(2000);
    assertThat(check.path("config").path("note").asText()).isEqualTo("Only book cheap fares");

    JsonNode noCompare = step(IF_CHEAP.toString().replace("\"compare\":\"lte\",", ""));
    assertThatThrownBy(() -> StepCompiler.compile("https://x.test", List.of(OPEN, noCompare, CLICK_DONE, END_IF)))
        .isInstanceOf(ValidationException.class).hasMessageContaining("how to compare");
    JsonNode noElement = step("""
        {"seq":3,"action":"flow.if","version":1,"label":"Only if",
         "input":{"when":"check","check":{"check":"number","compare":"lt","number":1}},"meta":{}}""");
    assertThatThrownBy(() -> StepCompiler.compile("https://x.test", List.of(OPEN, noElement, CLICK_DONE, END_IF)))
        .isInstanceOf(ValidationException.class).hasMessageContaining("element");
    // A page address check needs no element.
    JsonNode url = step("""
        {"seq":3,"action":"flow.if","version":1,"label":"Only if the page address has \\"/results\\"",
         "input":{"when":"check","check":{"check":"url","text":"/results"}},"meta":{}}""");
    var urlGraph = StepCompiler.compile("https://x.test", List.of(OPEN, url, CLICK_DONE, END_IF));
    assertThat(action(urlGraph, "browser.assert").path("label").asText()).isEqualTo("Check the page");
  }

  // ---- G2 named values ----------------------------------------------------------------------

  @Test
  void aNamedValuePinsItsNodeIdAndOutputAndALaterStepUsesIt() {
    var graph = StepCompiler.compile("https://portal.example.com", List.of(OPEN, READ_FARE, TYPE_FARE));

    JsonNode read = node(graph, "fare");
    assertThat(read.path("config").path("action").asText()).isEqualTo("browser.getText");
    assertThat(read.path("config").path("variable").asText()).isEqualTo("fare");
    JsonNode set = action(graph, "browser.setText");
    assertThat(set.path("config").path("inputs").path("text").asText()).isEqualTo("{{ nodes.fare.text }}");
    assertThat(set.path("config").path("recorded").path("text").asText()).isEqualTo("2,345");
    // No run input is made for it.
    assertThat(nodeOfType(graph, "TRIGGER").path("config").path("inputs")).isEmpty();
    JsonNode outputs = nodeOfType(graph, "END").path("config").path("outputs");
    assertThat(outputs).hasSize(1);
    assertThat(outputs.get(0).path("name").asText()).isEqualTo("fare");
    assertThat(outputs.get(0).path("value").asText()).isEqualTo("{{ nodes.fare.text }}");

    // Its value read as money, in a number check.
    JsonNode cheaper = step(IF_CHEAP.toString().replace("\"number\":3000", "\"number\":\"x\"")
        .replace("\"meta\":{", "\"mappings\":{\"check.number\":{\"from\":{\"variable\":\"fare\",\"key\":\"value\"}}},\"meta\":{"));
    var checked = StepCompiler.compile("https://x.test", List.of(OPEN, READ_FARE, cheaper, CLICK_DONE, END_IF));
    assertThat(action(checked, "browser.assert").path("config").path("inputs").path("number").asText())
        .isEqualTo("{{ nodes.fare.value }}");
  }

  @Test
  void aNamedValueMustBeUniqueReadEarlierAndNotTakeAnotherStepsId() {
    JsonNode clash = step(CLICK_DONE.toString().replace("\"seq\":15,", "\"seq\":15,\"nodeId\":\"fare\","));
    assertThatThrownBy(() -> StepCompiler.compile("https://x.test", List.of(OPEN, clash, READ_FARE)))
        .isInstanceOf(ValidationException.class).hasMessageContaining("'fare'");
    JsonNode twice = step(READ_FARE.toString().replace("\"seq\":1,", "\"seq\":4,"));
    assertThatThrownBy(() -> StepCompiler.compile("https://x.test", List.of(OPEN, READ_FARE, twice)))
        .isInstanceOf(ValidationException.class).hasMessageContaining("Two steps read into 'fare'");
    assertThatThrownBy(() -> StepCompiler.compile("https://x.test", List.of(OPEN, TYPE_FARE, READ_FARE)))
        .isInstanceOf(ValidationException.class).hasMessageContaining("read after");
    JsonNode badName = step(READ_FARE.toString().replace("\"variable\":\"fare\"", "\"variable\":\"9 lives\""));
    assertThatThrownBy(() -> StepCompiler.compile("https://x.test", List.of(OPEN, badName)))
        .isInstanceOf(ValidationException.class).hasMessageContaining("can't name a value");
  }

  // ---- G8 loops -----------------------------------------------------------------------------

  @Test
  void aLoopReadsTheListAndRunsItsStepsAsAChildWorkflowPerItem() {
    Saved saved = new Saved();
    var graph = StepCompiler.compile("https://portal.example.com",
        List.of(OPEN, EACH, PICK, SEARCH_IN_LOOP, READ_TOTAL, END_EACH, CLICK_DONE), "Invoices", saved);

    assertThat(saved.graphs).hasSize(1);
    assertThat(saved.names).containsExactly("Invoices - for each Invoice");
    assertThat(actions(graph)).containsExactly("TRIGGER", "browser.open", "browser.listItems",
        "FOR_EACH", "browser.click", "browser.close", "END");
    JsonNode list = action(graph, "browser.listItems");
    JsonNode listInputs = list.path("config").path("inputs");
    assertThat(listInputs.path("itemCss").asText()).isEqualTo("li.invoice");
    assertThat(listInputs.path("titleCss").asText()).isEqualTo(".no");
    assertThat(listInputs.path("max").asInt()).isEqualTo(25);
    assertThat(listInputs.path("element").isObject()).isTrue();
    JsonNode each = nodeOfType(graph, "FOR_EACH").path("config");
    assertThat(each.path("workflowId").asText()).isEqualTo(saved.ids.get(0).toString());
    assertThat(each.path("workflowName").asText()).isEqualTo("Invoices - for each Invoice");
    assertThat(each.path("items").asText()).isEqualTo("nodes." + list.path("id").asText() + ".items");
    assertThat(each.path("inputExpr").asText())
        .isEqualTo("{'invoice': item.label, 'index': index, 'customer': input.customer}");
    assertThat(each.path("concurrency").asInt()).isEqualTo(1);
    assertThat(each.path("maxItems").asInt()).isEqualTo(25);
    assertThat(each.path("continueOnError").asBoolean()).isFalse();
    assertThat(each.path("recordedEach").asBoolean()).isTrue();
    assertThat(each.path("childFingerprint").asText()).isEqualTo(
        com.jizza.engine.api.workflow.graph.WorkflowGraph.from(saved.graphs.get(0)).fingerprint());
    assertThat(RecordedLoops.children(graph)).containsExactly(saved.ids.get(0));
    // The recording asks for the input its loop uses, and returns what each item read.
    var parentInputs = nodeOfType(graph, "TRIGGER").path("config").path("inputs");
    assertThat(parentInputs).hasSize(1);
    assertThat(parentInputs.get(0).path("name").asText()).isEqualTo("customer");
    var outputs = nodeOfType(graph, "END").path("config").path("outputs");
    assertThat(outputs.get(0).path("type").asText()).isEqualTo("list");
    assertThat(outputs.get(0).path("value").asText())
        .isEqualTo("{{ nodes." + nodeOfType(graph, "FOR_EACH").path("id").asText() + ".results }}");

    ObjectNode child = saved.graphs.get(0);
    assertThat(RecordedLoops.isLoopChild(child)).isTrue();
    assertThat(RecordedLoops.isLoopChild(graph)).isFalse();
    // No browser of its own: it runs in the recording's.
    assertThat(actions(child)).containsExactly("TRIGGER", "browser.clickItem", "browser.setText",
        "browser.getText", "END");
    JsonNode pick = action(child, "browser.clickItem").path("config");
    assertThat(pick.path("inputs").path("item").asText()).isEqualTo("{{ input.invoice }}");
    assertThat(pick.path("inputs").path("by").asText()).isEqualTo("text");
    assertThat(pick.path("recorded").path("item").asText()).isEqualTo("INV-1");
    assertThat(action(child, "browser.setText").path("config").path("inputs").path("text").asText())
        .isEqualTo("{{ input.customer }}");
    var childInputs = nodeOfType(child, "TRIGGER").path("config").path("inputs");
    List<String> names = new ArrayList<>();
    childInputs.forEach(f -> names.add(f.path("name").asText()));
    assertThat(names).containsExactly("invoice", "index", "customer");
    assertThat(childInputs.get(0).path("required").asBoolean()).isTrue();
    assertThat(nodeOfType(child, "END").path("config").path("outputs").get(0).path("name").asText())
        .isEqualTo("readTotal");
  }

  @Test
  void aLoopCannotBeNestedNorAValueReadInsideItBeUsedAfterIt() {
    Saved saved = new Saved();
    JsonNode inner = step(EACH.toString().replace("\"seq\":10,", "\"seq\":12,"));
    assertThatThrownBy(() -> StepCompiler.compile("https://x.test",
        List.of(OPEN, EACH, PICK, inner, READ_TOTAL, END_EACH, END_EACH), "R", saved))
        .isInstanceOf(ValidationException.class).hasMessageContaining("inside another loop");

    // A value read inside the loop is read once per item: it can't be used after the loop.
    JsonNode readInside = step(READ_FARE.toString().replace("\"seq\":1,", "\"seq\":12,"));
    JsonNode usesFareAfter = step(TYPE_FARE.toString().replace("\"seq\":2,", "\"seq\":16,"));
    assertThatThrownBy(() -> StepCompiler.compile("https://x.test",
        List.of(OPEN, EACH, PICK, readInside, END_EACH, usesFareAfter), "R", saved))
        .isInstanceOf(ValidationException.class)
        .hasMessage("A value read inside the loop can't be used after it");

    // A loop can't be put into a workflow being built as steps.
    assertThatThrownBy(() -> StepCompiler.compile("https://x.test",
        List.of(OPEN, EACH, PICK, END_EACH), true))
        .isInstanceOf(ValidationException.class).hasMessageContaining("Save the recording");
    // An empty loop repeats nothing and is left out.
    var empty = StepCompiler.compile("https://x.test", List.of(OPEN, EACH, END_EACH, CLICK_DONE), "R", saved);
    assertThat(actions(empty)).doesNotContain("FOR_EACH");
  }

  // ---- G10 notes and G13 oversized steps ----------------------------------------------------

  @Test
  void aNoteIsKeptOnTheStepsNode() {
    JsonNode noted = step(CLICK_DONE.toString().replace("\"meta\":{}",
        "\"meta\":{\"note\":\"The site asks twice\"}"));
    var graph = StepCompiler.compile("https://x.test", List.of(OPEN, noted));
    assertThat(action(graph, "browser.click").path("config").path("note").asText())
        .isEqualTo("The site asks twice");
  }

  @Test
  void aStepTooLargeToKeepIsATurnedOffStepWithNoInputs() {
    JsonNode tooLarge = step("""
        {"seq":4,"action":"browser.fillForm","version":1,"label":"Fill Booking form",
         "input":{},"disabled":true,"meta":{"tooLarge":true,"sensitive":true}}""");
    var graph = StepCompiler.compile("https://x.test", List.of(OPEN, tooLarge, CLICK_DONE));
    JsonNode node = action(graph, "browser.fillForm");
    assertThat(node.path("config").path("disabled").asBoolean()).isTrue();
    assertThat(node.path("config").path("tooLarge").asBoolean()).isTrue();
    assertThat(node.path("config").path("inputs")).isEmpty();
    assertThat(node.path("label").asText()).isEqualTo("Fill Booking form");
  }
}
