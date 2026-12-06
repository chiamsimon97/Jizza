package com.jizza.engine.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.enums.AutonomyRule;
import com.jizza.engine.api.enums.NodeType;
import com.jizza.engine.api.enums.RunStatus;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workflow.graph.WorkflowEdge;
import com.jizza.engine.api.workflow.graph.WorkflowGraph;
import com.jizza.engine.api.workflow.graph.WorkflowNode;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Before a run asks about a Fill a row for each step, it reads the page's first row: a dropdown
 * recorded without its choices offers the page's, a label the recorder ran together with them
 * gets the field's own name, and a field this page doesn't have (no catering on this train) is
 * not asked about and is left out when the rows are filled.
 */
class RowColumnsTest {

  private static EngineHarness harness() {
    EngineHarness h = new EngineHarness(new WorkflowGraph(List.of(
        new WorkflowNode("start", NodeType.TRIGGER, "start", null, null),
        new WorkflowNode("rows", NodeType.DEVICE_ACTION, "Fill a row for each Passenger", Json.read("""
            {"preset":"web","action":"browser.fillRows","version":1,"target":"sameBrowser",
             "inputs":{"row":{"strategies":[{"by":"css","value":"app-passenger"}]},
                       "rowCss":"app-passenger",
                       "columns":[
                         {"key":"name","label":"Full Name","css":"input","kind":"text"},
                         {"key":"gendermalefemaletransgender","label":"GenderMaleFemaleTransgender",
                          "css":"select[formcontrolname=passengerGender]","kind":"select"},
                         {"key":"catering","label":"Catering Service Option*VegNon Veg",
                          "css":"select[formcontrolname=passengerFoodChoice]","kind":"select"}],
                       "rows":"{{ input.passengers }}"}}
            """), new WorkflowNode.RetryPolicy(1, 1, 1, 10)),
        new WorkflowNode("finish", NodeType.END, "finish", null, null)),
        List.of(new WorkflowEdge("start", "rows", null), new WorkflowEdge("rows", "finish", null))));
    h.toolRule = AutonomyRule.ASK;
    h.deviceOutputs.put("browser.rowColumns", Json.read("""
        {"rows":1,"columns":[
          {"key":"name","present":true,"name":"Full Name as per Govt. ID"},
          {"key":"gendermalefemaletransgender","present":true,
           "options":["Male","Female","Transgender"],"name":"Gender"},
          {"key":"catering","present":false}]}"""));
    h.deviceOutputs.put("browser.fillRows", Json.obj().put("rows", 1));
    return h;
  }

  private static JsonNode rowsField(EngineHarness h) {
    JsonNode form = h.raised.get(h.raised.size() - 1).context().path("form");
    for (JsonNode f : form.path("fields")) if ("rows".equals(f.path("key").asText())) return f;
    return null;
  }

  @Test
  void theCardOffersThePagesChoicesAndLeavesOutAFieldThePageLacks() {
    EngineHarness h = harness();
    var passengers = Json.mapper().createArrayNode();
    passengers.addObject().put("name", "Chiam").put("gendermalefemaletransgender", "Female")
        .put("catering", "Non Veg");

    var run = h.engine.start(h.workflow.getId(), 1, Json.obj().set("passengers", passengers),
        "manual");

    assertThat(run.status()).isEqualTo(RunStatus.PAUSED_WAITING_INSTRUCTION);
    assertThat(h.deviceRequests).extracting(r -> r.action()).containsExactly("browser.rowColumns");
    JsonNode columns = rowsField(h).path("columns");
    assertThat(columns).hasSize(2);
    assertThat(columns.get(1).path("label").asText()).isEqualTo("Gender");
    assertThat(columns.get(1).path("options").toString())
        .isEqualTo("[\"Male\",\"Female\",\"Transgender\"]");

    h.engine.resume(run.id(), Json.obj().put("approved", true));
    var sent = h.deviceRequests.get(h.deviceRequests.size() - 1);
    assertThat(sent.action()).isEqualTo("browser.fillRows");
    JsonNode catering = sent.input().path("columns").get(2);
    assertThat(catering.path("ifPresent").asBoolean()).isTrue();
    // The page is read once for the run, not again after the approval.
    assertThat(h.deviceRequests).extracting(r -> r.action())
        .containsExactly("browser.rowColumns", "browser.fillRows");
  }
}
