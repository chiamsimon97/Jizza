package com.jizza.engine.webauto;

import static com.jizza.engine.webauto.StepCompilerPhase2Test.CLICK_DONE;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.EACH;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.END_EACH;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.OPEN;
import static com.jizza.engine.webauto.StepCompilerPhase2Test.READ_FARE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.autonomy.AutonomyGate;
import com.jizza.engine.api.crypto.EncryptionService;
import com.jizza.engine.api.device.DeviceActionCatalog;
import com.jizza.engine.api.device.DeviceActionSpec;
import com.jizza.engine.api.device.DeviceCommands;
import com.jizza.engine.api.device.DeviceDto;
import com.jizza.engine.api.device.DevicePlatform;
import com.jizza.engine.api.device.DeviceStatus;
import com.jizza.engine.api.device.Devices;
import com.jizza.engine.api.dto.WorkflowDto;
import com.jizza.engine.api.enums.ActionType;
import com.jizza.engine.api.enums.WorkflowOrigin;
import com.jizza.engine.api.enums.WorkflowStatus;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.realtime.RealtimeGateway;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.webauto.Recordings;
import com.jizza.engine.api.workflow.WorkflowRegistry;
import com.jizza.engine.api.workflow.library.WorkflowLibrary;
import com.jizza.engine.persistence.entity.WebRecordingEntity;
import com.jizza.engine.persistence.entity.WebRecordingStepEntity;
import com.jizza.engine.persistence.repository.WebRecordingRepository;
import com.jizza.engine.persistence.repository.WebRecordingStepRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** Recorder Phase 3 (G12): exporting a saved recording, and importing a file as a draft. */
class RecordingFilesTest {

  /** The locator bundle as the catalog gives it, references resolved. */
  static final JsonNode STRATEGY = Json.read("""
      {"type":"object","properties":{"by":{"enum":["testid","role","label","placeholder","name","near",
       "css","text","xpath"]},"value":{"type":"string"},"role":{"type":"string"},"name":{"type":"string"},
       "exact":{"type":"boolean"}},"required":["by"]}""");
  static final JsonNode LOCATOR = Json.read("""
      {"type":"object","properties":{
        "frames":{"type":"array","items":{"type":"object","properties":{"strategies":{"type":"array",
          "minItems":1,"items":%1$s}},"required":["strategies"]}},
        "shadow":{"type":"array","items":%1$s},
        "strategies":{"type":"array","minItems":1,"items":%1$s},
        "fingerprint":{"type":"object","properties":{"tag":{"type":"string"},"text":{"type":"string"}}},
        "label":{"type":"string"}},"required":["strategies"]}""".formatted(STRATEGY));

  private final Map<UUID, WebRecordingEntity> recordingRows = new HashMap<>();
  private final List<WebRecordingStepEntity> stepRows = new ArrayList<>();
  private final List<WorkflowDto> savedWorkflows = new ArrayList<>();
  private final Map<UUID, WorkflowDto> stored = new LinkedHashMap<>();
  private Access access;
  private WorkflowRegistry workflows;
  private RecordingService service;

  @SuppressWarnings("unchecked")
  @BeforeEach
  void setUp() {
    WebRecordingRepository recordings = mock(WebRecordingRepository.class);
    when(recordings.saveAndFlush(any())).thenAnswer(i -> store(i.getArgument(0)));
    when(recordings.save(any())).thenAnswer(i -> store(i.getArgument(0)));
    when(recordings.findById(any())).thenAnswer(i -> Optional.ofNullable(recordingRows.get(i.<UUID>getArgument(0))));
    when(recordings.lockById(any())).thenAnswer(i -> Optional.ofNullable(recordingRows.get(i.<UUID>getArgument(0))));
    when(recordings.findByOwnerIdOrderByUpdatedAtDesc(any())).thenAnswer(i -> new ArrayList<>(recordingRows.values()));
    WebRecordingStepRepository steps = mock(WebRecordingStepRepository.class);
    when(steps.ordered(any())).thenAnswer(i -> stepRows.stream()
        .filter(s -> s.getRecordingId().equals(i.getArgument(0)))
        .sorted(Comparator.comparingInt(WebRecordingStepEntity::getPosition)
            .thenComparingInt(WebRecordingStepEntity::getSeq))
        .toList());
    when(steps.save(any())).thenAnswer(i -> {
      WebRecordingStepEntity s = i.getArgument(0);
      if (!stepRows.contains(s)) stepRows.add(s);
      return s;
    });

    access = new Access(UUID.randomUUID(), UUID.randomUUID());
    DeviceDto browser = new DeviceDto(UUID.randomUUID(), access.workspaceId(), access.userId(), "Chrome",
        DevicePlatform.BROWSER, null, null, 1, DeviceStatus.ACTIVE, List.of(), "browser", true,
        "idle", Json.obj(), List.of("browser.record@1"), false, List.of(), Instant.now(),
        Instant.now(), List.of(), Json.read("{\"logins\":[{\"id\":\"login-7f3a\",\"name\":\"Portal login\"}]}"),
        null, true, null, null, Instant.now());
    Devices devices = mock(Devices.class);
    when(devices.list(access.workspaceId(), access.userId())).thenReturn(List.of(browser));

    DeviceActionCatalog catalog = mock(DeviceActionCatalog.class);
    when(catalog.find(anyString(), anyInt())).thenAnswer(i -> {
      String action = i.getArgument(0);
      if (!action.startsWith("browser.") || action.equals("browser.teleport")) return Optional.empty();
      ObjectNode input = Json.obj();
      input.putObject("properties").set("element", LOCATOR);
      return Optional.of(new DeviceActionSpec(action, Math.max(1, i.<Integer>getArgument(1)), "browser",
          ActionType.UPDATE, action, null, input, Json.obj(), List.of("site"), List.of("browser"), 60));
    });

    EncryptionService encryption = new EncryptionService() {
      public byte[] encrypt(byte[] plain) { return java.util.Base64.getEncoder().encode(plain); }
      public byte[] decrypt(byte[] ct) { return java.util.Base64.getDecoder().decode(ct); }
    };
    workflows = mock(WorkflowRegistry.class);
    when(workflows.save(any())).thenAnswer(i -> {
      WorkflowDto w = i.getArgument(0);
      savedWorkflows.add(w);
      WorkflowDto made = new WorkflowDto(w.id() != null ? w.id() : UUID.randomUUID(), w.userId(),
          w.name(), w.description(), w.graph(), w.inputSchema(), w.triggerConfig(), w.origin(),
          w.status(), null, 1, null, Instant.now());
      stored.put(made.id(), made);
      return made;
    });
    when(workflows.find(any())).thenAnswer(i -> Optional.ofNullable(stored.get(i.<UUID>getArgument(0))));
    ObjectProvider<WorkflowLibrary> library = mock(ObjectProvider.class);
    ObjectProvider<RealtimeGateway> realtime = mock(ObjectProvider.class);
    AgentDirectory agents = mock(AgentDirectory.class);
    service = new RecordingService(recordings, steps, devices, mock(DeviceCommands.class), catalog,
        encryption, workflows, library, realtime, agents, mock(AutonomyGate.class));
  }

  private WebRecordingEntity store(WebRecordingEntity r) {
    recordingRows.put(r.getId(), r);
    return r;
  }

  /** A saved recording as the registry holds it, with the steps its loop repeats. */
  private WorkflowDto savedRecording() {
    List<JsonNode> steps = List.of(OPEN, RecordingExportTest.USERNAME, RecordingExportTest.PASSWORD,
        RecordingExportTest.CUSTOMER, RecordingExportTest.TYPED, READ_FARE, EACH,
        RecordingExportTest.PICK, StepCompilerPhase3Test.TYPE_FARE_IN_LOOP, END_EACH,
        Json.read(CLICK_DONE.toString().replace("\"meta\":{}", "\"meta\":{\"note\":\"Twice on Fridays\"}")));
    ObjectNode graph = StepCompiler.compile("https://portal.example.com", steps, "Invoices: pay/approve",
        (name, child, each) -> {
          WorkflowDto saved = workflows.save(new WorkflowDto(null, access.userId(), name, null, child,
              null, null, WorkflowOrigin.RECORDED, WorkflowStatus.DRAFT, null, 1, null, null));
          return new StepCompiler.Child(saved.id(), saved.name(),
              com.jizza.engine.api.workflow.graph.WorkflowGraph.from(child).fingerprint());
        });
    return workflows.save(new WorkflowDto(null, access.userId(), "Invoices: pay/approve", "Pays them",
        graph, null, null, WorkflowOrigin.RECORDED, WorkflowStatus.DRAFT, null, 1, null, null));
  }

  private ObjectNode stepOf(UUID recordingId, String label) {
    return service.get(access, recordingId).steps().stream().map(s -> (ObjectNode) s.step())
        .filter(s -> label.equals(s.path("label").asText())).findFirst().orElseThrow();
  }

  private int seqOf(UUID recordingId, String label) {
    return service.get(access, recordingId).steps().stream()
        .filter(s -> label.equals(s.step().path("label").asText())).findFirst().orElseThrow().seq();
  }

  // ---- export ---------------------------------------------------------------------------------

  @Test
  void aSavedRecordingExportsAsAFileNamedAfterItWithLoginsByName() {
    WorkflowDto recording = savedRecording();

    Recordings.Exported exported = service.export(access, recording.id());

    assertThat(exported.fileName()).isEqualTo("Invoices pay approve.jizza.json");
    JsonNode file = exported.file();
    assertThat(file.path("format").asText()).isEqualTo("jizza-recording");
    assertThat(file.path("description").asText()).isEqualTo("Pays them");
    assertThat(RecordingExportTest.stepLabelled(file, "Set Password").path("secretRef").path("loginName").asText())
        .isEqualTo("Portal login");
    // The loop's steps are in it, read from the workflow it runs.
    assertThat(RecordingExportTest.stepLabelled(file, "Set Amount").path("action").asText()).isEqualTo("browser.setText");
    assertThat(file.toString()).doesNotContain("login-7f3a").doesNotContain(recording.id().toString())
        .doesNotContain("Acme Holdings");
  }

  @Test
  void onlyTheOwnersSavedRecordingsExport() {
    WorkflowDto recording = savedRecording();
    assertThatThrownBy(() -> service.export(new Access(UUID.randomUUID(), access.workspaceId()), recording.id()))
        .isInstanceOf(NotFoundException.class);
    WorkflowDto built = workflows.save(new WorkflowDto(null, access.userId(), "Built", null,
        recording.graph(), null, null, WorkflowOrigin.USER_BUILT, WorkflowStatus.DRAFT, null, 1, null, null));
    assertThatThrownBy(() -> service.export(access, built.id()))
        .isInstanceOf(ValidationException.class).hasMessageContaining("Only a saved recording");
    // The steps a loop repeats are part of the recording, not one of their own.
    UUID child = com.jizza.engine.api.workflow.graph.RecordedLoops.children(recording.graph()).get(0);
    assertThatThrownBy(() -> service.export(access, child))
        .isInstanceOf(ValidationException.class).hasMessageContaining("Only a saved recording");
  }

  // ---- import: a Jizza file ---------------------------------------------------------------------

  @Test
  void anExportImportsAsADraftWithNoBrowserThatSavesToTheSameSteps() {
    WorkflowDto original = savedRecording();
    JsonNode file = service.export(access, original.id()).file();
    int before = savedWorkflows.size();

    Recordings.Recording draft = service.importFile(access, file);

    assertThat(draft.status()).isEqualTo("review");
    assertThat(draft.deviceId()).isNull();
    assertThat(draft.deviceName()).isNull();
    assertThat(draft.kind()).isEqualTo("web");
    assertThat(draft.name()).isEqualTo("Invoices: pay/approve");
    assertThat(draft.startUrl()).isEqualTo("https://portal.example.com");
    assertThat(draft.imported().path("from").asText()).isEqualTo("jizza");
    assertThat(draft.imported().path("description").asText()).isEqualTo("Pays them");
    assertThat(draft.imported().path("skipped")).isEmpty();
    assertThat(draft.steps()).allSatisfy(s -> assertThat(s.step().path("meta").path("imported").asText()).isEqualTo("jizza"));
    UUID id = draft.id();
    // The password needs a saved login chosen; the username step waits, turned off, for its login.
    ObjectNode pass = stepOf(id, "Set Password");
    assertThat(pass.path("meta").path("sensitive").asBoolean()).isTrue();
    assertThat(pass.path("meta").path("loginName").asText()).isEqualTo("Portal login");
    assertThat(pass.path("secretRef").isNull()).isTrue();
    ObjectNode user = stepOf(id, "Set Username");
    assertThat(user.path("disabled").asBoolean()).isTrue();
    assertThat(user.path("meta").path("loginName").asText()).isEqualTo("Portal login");
    assertThat(user.path("meta").path("loginField").asText()).isEqualTo("username");
    // An input comes back as the input it was, with its label and no default.
    ObjectNode customer = stepOf(id, "Set Customer");
    assertThat(customer.path("mappings").path("text").path("name").asText()).isEqualTo("customer");
    assertThat(customer.path("mappings").path("text").path("label").asText()).isEqualTo("Customer");
    assertThat(customer.path("mappings").path("text").has("default")).isFalse();
    assertThatThrownBy(() -> service.save(access, id, new Recordings.SaveRequest(null, null, null)))
        .isInstanceOf(ValidationException.class).hasMessageContaining("saved login");

    int passSeq = seqOf(id, "Set Password");
    int userSeq = seqOf(id, "Set Username");
    service.edit(access, id, List.of(
        new Recordings.EditOp("secret", passSeq, null, null, null, null, "login-7f3a", null),
        new Recordings.EditOp("secret", userSeq, null, null, null, null, "login-7f3a", null),
        new Recordings.EditOp("update", userSeq, null, null, null, null, null, null,
            Json.read("{\"disabled\":false}"))));
    service.save(access, id, new Recordings.SaveRequest(null, "Pays them", null));

    List<WorkflowDto> made = savedWorkflows.subList(before, savedWorkflows.size());
    assertThat(made).hasSize(2);
    WorkflowDto child = made.get(0);
    WorkflowDto parent = made.get(1);
    UUID originalChild = com.jizza.engine.api.workflow.graph.RecordedLoops.children(original.graph()).get(0);
    assertThat(same(child.graph())).isEqualTo(same(stored.get(originalChild).graph()));
    assertThat(same(parent.graph())).isEqualTo(same(original.graph()));
    // Minus the values left out: the input asks for a value, with no default.
    JsonNode inputs = StepCompiler.inputsOf((ObjectNode) parent.graph());
    assertThat(inputs.get(0).path("name").asText()).isEqualTo("customer");
    assertThat(inputs.get(0).has("default")).isFalse();
    assertThat(inputs.get(0).path("required").asBoolean()).isTrue();
  }

  /**
   * A graph with what an export leaves out taken away: node ids (by their place), values
   * recorded beside inputs, input defaults, the names a list showed, and the saved child's id.
   */
  private static JsonNode same(JsonNode graph) {
    ObjectNode copy = graph.deepCopy();
    List<String> ids = new ArrayList<>();
    for (JsonNode node : copy.path("nodes")) {
      ids.add(node.path("id").asText());
      ObjectNode n = (ObjectNode) node;
      n.remove(List.of("x", "y"));
      ObjectNode config = (ObjectNode) n.path("config");
      config.remove(List.of("recorded", "workflowId", "childFingerprint"));
      // A list choice's name no longer ends with the item recorded.
      if ("browser.clickItem".equals(config.path("action").asText())) {
        n.put("label", n.path("label").asText().replaceFirst("\\s*\"[^\"]+\"$", ""));
      }
      if (config.path("list") instanceof ObjectNode list) list.remove(List.of("options", "groups"));
      for (JsonNode field : config.path("inputs")) {
        if (field instanceof ObjectNode f && f.has("name") && "TRIGGER".equals(node.path("type").asText())) {
          f.remove(List.of("default", "required"));
        }
      }
    }
    String text = copy.toString();
    List<String> longestFirst = new ArrayList<>(ids);
    // Longest first, so step_10 is not read as step_1.
    longestFirst.sort(Comparator.comparingInt(String::length).reversed());
    for (String id : longestFirst) {
      text = text.replaceAll("(?<![A-Za-z0-9_])(?<!browser\\.)" + Pattern.quote(id) + "(?![A-Za-z0-9_])",
          "N" + ids.indexOf(id));
    }
    return Json.read(text);
  }

  @Test
  void eachImportedStepIsCheckedAsARecordedStepIs() {
    String big = "x".repeat(40_000);
    JsonNode file = Json.read("""
        {"format":"jizza-recording","version":1,"name":"Checks","startUrl":"https://portal.example.com",
         "steps":[
          {"seq":0,"action":"browser.click","version":2,"label":"Click Go","nodeId":"step_9",
           "input":{"element":{"strategies":[{"by":"magic","value":"x"},{"by":"css","value":"#go"}]},
                    "session":"s_old"},
           "meta":{"config":{"approval":"none"},"eachId":"x","childId":"y","preview":"p1"}},
          {"seq":1,"action":"browser.click","version":2,"label":"Click Lost",
           "input":{"element":{"strategies":[{"by":"magic"}]}},"meta":{}},
          {"seq":2,"action":"browser.setText","version":1,"label":"Set Password",
           "input":{"element":{"strategies":[{"by":"css","value":"#p"}]},"text":"hunter2"},
           "meta":{"sensitive":true}},
          {"seq":3,"action":"browser.getText","version":1,"label":"Read A",
           "input":{"element":{"strategies":[{"by":"css","value":"#a"}]}},"meta":{"variable":"total"}},
          {"seq":4,"action":"browser.getText","version":1,"label":"Read B",
           "input":{"element":{"strategies":[{"by":"css","value":"#b"}]}},"meta":{"variable":"total"}},
          {"seq":5,"action":"browser.teleport","version":1,"label":"Teleport","input":{},"meta":{}},
          {"seq":6,"action":"browser.setText","version":1,"label":"Set Big",
           "input":{"element":{"strategies":[{"by":"css","value":"#big"}]},"text":"%s"},"meta":{}},
          {"seq":7,"action":"flow.keep","version":1,"label":"Notify me","input":{"node":{"type":"NOTIFY"}},"meta":{}},
          {"seq":8,"action":"browser.record","version":1,"label":"Record","input":{},"meta":{}},
          {"seq":9,"action":"browser.setText","version":1,"label":"Set City",
           "input":{"element":{"strategies":[{"by":"css","value":"#city"}]},"text":"Pune"},"meta":{},
           "mappings":{"text":{"name":"city","type":"text","default":"Pune","options":["Pune","Goa"]},
                       "nope":{"name":"x","type":"text"},"text.deeper":{"name":"bad name","type":"text"}}}
         ],
         "notExported":["Run Payroll"]}""".formatted(big));

    Recordings.Recording draft = service.importFile(access, file);
    UUID id = draft.id();

    assertThat(draft.imported().path("skipped")).extracting(JsonNode::asText).containsExactly(
        "A step made in the builder (Notify me)", "A step made in the builder (Run Payroll)",
        "A step Jizza can't do (Teleport)", "A step too large to keep (Set Big)",
        "A step Jizza can't do (Record)");
    ObjectNode go = stepOf(id, "Click Go");
    assertThat(go.path("input").path("element").path("strategies").toString())
        .isEqualTo("[{\"by\":\"css\",\"value\":\"#go\"}]");
    assertThat(go.has("disabled")).isFalse();
    assertThat(go.has("nodeId")).isFalse();
    assertThat(go.path("input").has("session")).isFalse();
    assertThat(go.path("meta").has("config")).isFalse();
    assertThat(go.path("meta").has("eachId")).isFalse();
    ObjectNode lost = stepOf(id, "Click Lost");
    assertThat(lost.path("disabled").asBoolean()).isTrue();
    assertThat(lost.path("meta").path("note").asText()).isEqualTo(DevToolsImport.NO_ELEMENT_NOTE);
    assertThat(stepOf(id, "Set Password").path("input").has("text")).isFalse();
    assertThat(stepOf(id, "Read A").path("meta").path("variable").asText()).isEqualTo("total");
    assertThat(stepOf(id, "Read B").path("meta").has("variable")).isFalse();
    ObjectNode city = stepOf(id, "Set City");
    assertThat(city.path("mappings").fieldNames()).toIterable().containsExactly("text");
    assertThat(city.path("mappings").path("text").path("options")).extracting(JsonNode::asText)
        .containsExactly("Pune", "Goa");
    assertThat(city.path("mappings").path("text").has("default")).isFalse();
    assertThat(draft.stepCount()).isEqualTo(6);
  }

  @Test
  void aFileThatIsNotARecordingOrCantBeImportedIsRefused() {
    assertThatThrownBy(() -> service.importFile(access, Json.read("{\"format\":\"other\",\"steps\":[]}")))
        .isInstanceOf(ValidationException.class).hasMessageContaining("not a Jizza recording");
    assertThatThrownBy(() -> service.importFile(access, Json.read("{\"format\":\"jizza-recording\",\"version\":2}")))
        .isInstanceOf(ValidationException.class).hasMessageContaining("newer Jizza");
    assertThatThrownBy(() -> service.importFile(access, Json.read("{\"hello\":1}")))
        .isInstanceOf(ValidationException.class).hasMessageContaining("not a Jizza recording");
    assertThatThrownBy(() -> service.importFile(access, Json.read("""
        {"format":"jizza-recording","version":1,"name":"x","startUrl":"file:///etc/passwd","steps":[
         {"seq":0,"action":"browser.click","version":2,"input":{"element":{"strategies":[{"by":"css","value":"#a"}]}}}]}""")))
        .isInstanceOf(ValidationException.class).hasMessageContaining("http");
    StringBuilder many = new StringBuilder();
    for (int i = 0; i < 501; i++) {
      many.append(i == 0 ? "" : ",").append("{\"seq\":").append(i).append(",\"action\":\"browser.click\",\"version\":2,"
          + "\"input\":{\"element\":{\"strategies\":[{\"by\":\"css\",\"value\":\"#a\"}]}}}");
    }
    assertThatThrownBy(() -> service.importFile(access, Json.read("{\"format\":\"jizza-recording\",\"version\":1,"
        + "\"startUrl\":\"https://x.test\",\"steps\":[" + many + "]}")))
        .isInstanceOf(ValidationException.class).hasMessageContaining("at most 500 steps");
    assertThatThrownBy(() -> service.importFile(access, Json.read("""
        {"format":"jizza-recording","version":1,"startUrl":"https://x.test","steps":[
         {"seq":0,"action":"flow.keep","input":{}}]}""")))
        .isInstanceOf(ValidationException.class).hasMessageContaining("no steps Jizza can import");
    assertThat(recordingRows).isEmpty();
  }

  // ---- import: Chrome DevTools Recorder -------------------------------------------------------

  @Test
  void aDevToolsRecordingImportsAsADraftThatSaves() {
    JsonNode file = Json.read("""
        {"title":"Find a train","steps":[
          {"type":"setViewport","width":1280,"height":720},
          {"type":"navigate","url":"https://rail.example.com/?utm=1"},
          {"type":"change","value":"Pune","selectors":[["aria/From[role=\\"combobox\\"]"],["#from"]]},
          {"type":"keyDown","key":"Enter"},{"type":"keyUp","key":"Enter"},
          {"type":"waitForExpression","expression":"1"},
          {"type":"click","frame":[1],"selectors":[["#ad-close"]]},
          {"type":"click","selectors":[["text/Search"]]}]}""");

    Recordings.Recording draft = service.importFile(access, file);

    assertThat(draft.name()).isEqualTo("Find a train");
    assertThat(draft.deviceId()).isNull();
    assertThat(draft.startUrl()).isEqualTo("https://rail.example.com/?utm=1");
    assertThat(draft.imported().path("from").asText()).isEqualTo("devtools");
    assertThat(draft.imported().path("skipped")).extracting(JsonNode::asText)
        .containsExactly("Set the window size", "Run a page script");
    assertThat(draft.steps()).extracting(s -> s.step().path("action").asText())
        .containsExactly("browser.setText", "browser.sendKeys", "browser.click", "browser.click");
    assertThat(draft.steps().get(2).step().path("disabled").asBoolean()).isTrue();
    assertThat(draft.steps()).allSatisfy(s -> assertThat(s.step().path("meta").path("imported").asText()).isEqualTo("devtools"));
    // It shows in the drafts like any other, with no browser named.
    assertThat(service.list(access, List.of())).extracting(Recordings.Recording::id).contains(draft.id());

    service.save(access, draft.id(), new Recordings.SaveRequest(null, null, null));
    JsonNode graph = savedWorkflows.get(savedWorkflows.size() - 1).graph();
    assertThat(StepCompilerPhase2Test.actions(graph)).containsExactly("TRIGGER", "browser.open",
        "browser.setText", "browser.sendKeys", "browser.click", "browser.click", "browser.close", "END");
    assertThat(StepCompilerPhase2Test.action(graph, "browser.open").path("config").path("inputs").path("url").asText())
        .isEqualTo("https://rail.example.com/?utm=1");
  }
}
