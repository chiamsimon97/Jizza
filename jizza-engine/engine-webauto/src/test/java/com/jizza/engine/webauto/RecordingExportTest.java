package com.jizza.engine.webauto;

import static com.jizza.engine.webauto.StepCompilerPhase2Test.CLICK_DONE;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.EACH;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.END_EACH;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.OPEN;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.READ_FARE;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.util.Json;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Recorder Phase 3 (G12): a saved recording as a file, with nothing personal in it. */
class RecordingExportTest {

  static final String META = "\"meta\":{\"url\":\"https://portal.example.com/login?session=abc123#top\","
      + "\"title\":\"Sign in\",\"preview\":\"preview-file-1\",\"pagePreview\":\"page-file-2\"";

  static final JsonNode USERNAME = Json.read("""
      {"seq":1,"action":"browser.setText","version":1,"label":"Set Username",
       "input":{"element":{"strategies":[{"by":"css","value":"#user"}]},"text":"jane.doe"},
       "secretRef":"login-7f3a", %s,"sensitive":false}}""".formatted(META));
  static final JsonNode PASSWORD = Json.read("""
      {"seq":2,"action":"browser.setText","version":1,"label":"Set Password",
       "input":{"element":{"strategies":[{"by":"css","value":"#pass"}]}},
       "secretRef":"login-7f3a", %s,"sensitive":true}}""".formatted(META));
  static final JsonNode CUSTOMER = Json.read("""
      {"seq":3,"action":"browser.setText","version":1,"label":"Set Customer",
       "input":{"element":{"strategies":[{"by":"css","value":"#customer"}]},"text":"Acme Holdings"},
       "meta":{"url":"https://portal.example.com/search?q=acme"},
       "mappings":{"text":{"name":"customer","type":"text","default":"Acme Holdings","label":"Customer",
                   "group":"Search"}}}""");
  static final JsonNode TYPED = Json.read("""
      {"seq":4,"action":"browser.setText","version":1,"label":"Set Reference",
       "input":{"element":{"strategies":[{"by":"css","value":"#ref"}]},"text":"Monthly invoices"},
       "meta":{}}""");
  static final JsonNode UPLOAD = Json.read("""
      {"seq":5,"action":"browser.uploadFile","version":1,"label":"Upload CV",
       "input":{"element":{"strategies":[{"by":"css","value":"input[type=file]"}]},"file":"jane-cv-2026.pdf"},
       "meta":{"fileName":"jane-cv-2026.pdf"}}""");
  static final JsonNode PICK = Json.read("""
      {"seq":11,"action":"browser.clickItem","version":1,"label":"Choose Invoice \\"INV-0042\\"",
       "input":{"element":{"strategies":[{"by":"css","value":"li.invoice"}]},
                "itemCss":"li.invoice","item":"INV-0042"},
       "meta":{"list":{"title":"Invoice","options":["INV-0042","INV-0043"]}}}""");
  static final JsonNode FARE_IN_LOOP = StepCompilerPhase3Test.TYPE_FARE_IN_LOOP;
  static final JsonNode NOTIFY = Json.read("""
      {"seq":20,"action":"flow.keep","version":1,"label":"Tell me",
       "input":{"node":{"type":"NOTIFY","label":"Tell me","config":{"userId":"0b9c-private"}}},
       "meta":{"kind":"NOTIFY"}}""");

  /** The recording as saved, then read back and exported. */
  static JsonNode exported() {
    StepCompilerPhase2Test.Saved saved = new StepCompilerPhase2Test.Saved();
    var graph = StepCompiler.compile("https://portal.example.com", List.of(OPEN, USERNAME, PASSWORD,
        CUSTOMER, TYPED, UPLOAD, READ_FARE, EACH, PICK, FARE_IN_LOOP, END_EACH, NOTIFY,
        Json.read(CLICK_DONE.toString().replace("\"meta\":{}", "\"meta\":{\"note\":\"Twice on Fridays\"}"))),
        "Invoices", saved);
    var opened = RecordingGraph.open(graph, id -> saved.ids.get(0).toString().equals(id)
        ? saved.graphs.get(0) : null);
    return RecordingExport.toFile("Invoices", "Pays this month's invoices", opened,
        Map.of("login-7f3a", "Portal login")::get, Instant.parse("2026-12-03T10:00:00Z"));
  }

  static JsonNode stepLabelled(JsonNode file, String label) {
    for (JsonNode step : file.path("steps")) if (label.equals(step.path("label").asText())) return step;
    throw new AssertionError("no step " + label + " in " + file);
  }

  @Test
  void theFileSaysWhatItIsAndKeepsWhatTheStepsDo() {
    JsonNode file = exported();

    assertThat(file.path("format").asText()).isEqualTo("jizza-recording");
    assertThat(file.path("version").asInt()).isEqualTo(1);
    assertThat(file.path("name").asText()).isEqualTo("Invoices");
    assertThat(file.path("description").asText()).isEqualTo("Pays this month's invoices");
    assertThat(file.path("startUrl").asText()).isEqualTo("https://portal.example.com");
    assertThat(file.path("exportedAt").asText()).isEqualTo("2026-12-03T10:00:00Z");
    List<String> actions = new ArrayList<>();
    file.path("steps").forEach(s -> actions.add(s.path("action").asText()));
    assertThat(actions).containsExactly("browser.open", "browser.setText", "browser.setText",
        "browser.setText", "browser.setText", "browser.uploadFile", "browser.getText", "flow.each",
        "browser.clickItem", "browser.setText", "flow.endEach", "browser.click", "browser.close");
    List<Integer> seqs = new ArrayList<>();
    file.path("steps").forEach(s -> seqs.add(s.path("seq").asInt()));
    assertThat(seqs).containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
    // Kept: locators, labels, notes, named values, list patterns, typed text of plain fields.
    assertThat(stepLabelled(file, "Set Reference").path("input").path("text").asText()).isEqualTo("Monthly invoices");
    assertThat(stepLabelled(file, "Click Done").path("meta").path("note").asText()).isEqualTo("Twice on Fridays");
    assertThat(stepLabelled(file, "Read Fare").path("meta").path("variable").asText()).isEqualTo("fare");
    JsonNode each = stepLabelled(file, "Repeat for each \"Invoice\"");
    assertThat(each.path("input").path("list").path("itemCss").asText()).isEqualTo("li.invoice");
    assertThat(each.path("input").path("inputName").asText()).isEqualTo("invoice");
    assertThat(stepLabelled(file, "Set Customer").path("input").path("element").path("strategies").get(0)
        .path("value").asText()).isEqualTo("#customer");
    // The value read before the loop, used inside it, stays a value read earlier.
    assertThat(stepLabelled(file, "Set Amount").path("mappings").path("text").path("from").path("variable").asText())
        .isEqualTo("fare");
  }

  @Test
  void nothingPersonalIsInIt() {
    JsonNode file = exported();
    String text = file.toString();

    // Input defaults and recorded values.
    assertThat(text).doesNotContain("Acme Holdings").doesNotContain("2,345").doesNotContain("INV-0042")
        .doesNotContain("INV-0043").doesNotContain("jane");
    JsonNode customer = stepLabelled(file, "Set Customer");
    assertThat(customer.path("input").path("text").asText()).isEmpty();
    assertThat(customer.path("mappings").path("text").has("default")).isFalse();
    assertThat(customer.path("mappings").path("text").path("name").asText()).isEqualTo("customer");
    JsonNode inputs = file.path("inputs");
    assertThat(inputs).hasSize(1);
    assertThat(inputs.get(0).path("name").asText()).isEqualTo("customer");
    assertThat(inputs.get(0).path("label").asText()).isEqualTo("Customer");
    assertThat(inputs.get(0).has("default")).isFalse();
    assertThat(stepLabelled(file, "Set Amount").path("input").path("text").asText()).isEmpty();
    // The loop's choice of each item, and the names the list showed.
    JsonNode pick = stepLabelled(file, "Choose Invoice");
    assertThat(pick.path("input").path("item").asText()).isEmpty();
    assertThat(pick.path("meta").path("list").path("title").asText()).isEqualTo("Invoice");
    assertThat(pick.path("meta").path("list").has("options")).isFalse();

    // Saved logins: their name and which field, never their id.
    assertThat(text).doesNotContain("login-7f3a");
    JsonNode user = stepLabelled(file, "Set Username");
    assertThat(user.path("secretRef").path("loginName").asText()).isEqualTo("Portal login");
    assertThat(user.path("secretRef").path("field").asText()).isEqualTo("username");
    assertThat(user.path("input").has("text")).isFalse();
    JsonNode pass = stepLabelled(file, "Set Password");
    assertThat(pass.path("secretRef").path("field").asText()).isEqualTo("password");
    assertThat(pass.path("meta").path("sensitive").asBoolean()).isTrue();

    // Previews, file names, the page address's query and fragment, node ids.
    assertThat(text).doesNotContain("preview-file-1").doesNotContain("page-file-2")
        .doesNotContain("jane-cv-2026.pdf").doesNotContain("session=abc123").doesNotContain("#top")
        .doesNotContain("q=acme");
    assertThat(text).doesNotContain("\"nodeId\"").doesNotContain("\"eachId\"")
        .doesNotContain("\"childId\"").doesNotContain("\"branchId\"").doesNotContain("step_");
    // A builder step names things in this account only: left out, and said so.
    assertThat(text).doesNotContain("0b9c-private").doesNotContain("flow.keep");
    assertThat(file.path("notExported").get(0).asText()).isEqualTo("Tell me");
  }

  @Test
  void aStepsPageAddressLosesItsQueryAndItsPreviewsGo() {
    // Steps read back from a graph keep no page address; steps that still have one lose its query.
    com.fasterxml.jackson.databind.node.ObjectNode step = (com.fasterxml.jackson.databind.node.ObjectNode) Json.read("""
        {"seq":4,"action":"browser.click","version":2,"label":"Click Pay","nodeId":"step_4",
         "input":{"element":{"strategies":[{"by":"css","value":"#pay"}]},"session":"s_123"},
         %s,"sensitive":false,"typedText":"jane","branchId":"b1","config":{"retry":{"max":2}}}}""".formatted(META));
    var opened = new RecordingGraph.Opened("https://portal.example.com", List.of(
        (com.fasterxml.jackson.databind.node.ObjectNode) Json.read(OPEN.toString()), step),
        Json.mapper().createArrayNode(), Json.mapper().createArrayNode());
    JsonNode out = RecordingExport.toFile("R", null, opened, id -> null, Instant.now()).path("steps").get(1);
    assertThat(out.path("meta").path("url").asText()).isEqualTo("https://portal.example.com/login");
    assertThat(out.path("meta").path("title").asText()).isEqualTo("Sign in");
    assertThat(out.toString()).doesNotContain("preview-file-1").doesNotContain("page-file-2")
        .doesNotContain("jane").doesNotContain("s_123").doesNotContain("step_4").doesNotContain("b1")
        .doesNotContain("retry");
  }

  @Test
  void anUnknownLoginKeepsOnlyWhichFieldItTyped() {
    var graph = StepCompiler.compile("https://portal.example.com", List.of(OPEN, PASSWORD));
    var file = RecordingExport.toFile("R", null, RecordingGraph.open(graph), id -> null, Instant.now());
    JsonNode pass = file.path("steps").get(1);
    assertThat(pass.path("secretRef").has("loginName")).isFalse();
    assertThat(pass.path("secretRef").path("field").asText()).isEqualTo("password");
    assertThat(file.has("description")).isFalse();
  }

  @Test
  void theFileIsNamedAfterTheRecording() {
    assertThat(RecordingExport.fileName("Book a train ticket")).isEqualTo("Book a train ticket.jizza.json");
    assertThat(RecordingExport.fileName("Pay: \"rent\"/bills?")).isEqualTo("Pay rent bills.jizza.json");
    assertThat(RecordingExport.fileName("..hidden")).isEqualTo("hidden.jizza.json");
    assertThat(RecordingExport.fileName("  ")).isEqualTo("recording.jizza.json");
    assertThat(RecordingExport.withoutQuery("https://u:p@site.test:8443/a/b?x=1#y"))
        .isEqualTo("https://site.test:8443/a/b");
    assertThat(RecordingExport.withoutQuery("not a url")).isNull();
  }
}
