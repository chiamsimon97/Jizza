package com.jizza.engine.webauto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.autonomy.AutonomyGate;
import com.jizza.engine.api.autonomy.Decision;
import com.jizza.engine.api.crypto.EncryptionService;
import com.jizza.engine.api.device.DeviceActionCatalog;
import com.jizza.engine.api.device.DeviceActionSpec;
import com.jizza.engine.api.device.DeviceCommandDto;
import com.jizza.engine.api.device.DeviceCommandStatus;
import com.jizza.engine.api.device.DeviceCommands;
import com.jizza.engine.api.device.DeviceDto;
import com.jizza.engine.api.device.DevicePlatform;
import com.jizza.engine.api.device.DeviceStatus;
import com.jizza.engine.api.device.Devices;
import com.jizza.engine.api.dto.AgentDto;
import com.jizza.engine.api.dto.WorkflowDto;
import com.jizza.engine.api.enums.ActionType;
import com.jizza.engine.api.enums.WorkflowOrigin;
import com.jizza.engine.api.error.ConflictException;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class RecordingServiceTest {

  private final Map<UUID, WebRecordingEntity> recordingRows = new HashMap<>();
  private final List<WebRecordingStepEntity> stepRows = new ArrayList<>();
  private final List<Object> published = new ArrayList<>();
  private final List<WorkflowDto> savedWorkflows = new ArrayList<>();
  /** The id each saved workflow got, in order. */
  private final List<UUID> savedIds = new ArrayList<>();
  private ObjectProvider<WorkflowLibrary> library;

  private DeviceCommands commands;
  private WorkflowRegistry workflows;
  private Devices devices;
  private Access access;
  private DeviceDto browser;
  private RecordingService service;
  private final UUID commandId = UUID.randomUUID();

  @SuppressWarnings("unchecked")
  @BeforeEach
  void setUp() {
    WebRecordingRepository recordings = mock(WebRecordingRepository.class);
    when(recordings.saveAndFlush(any())).thenAnswer(i -> store(i.getArgument(0)));
    when(recordings.save(any())).thenAnswer(i -> store(i.getArgument(0)));
    when(recordings.findById(any())).thenAnswer(i -> Optional.ofNullable(recordingRows.get(i.<UUID>getArgument(0))));
    when(recordings.lockById(any())).thenAnswer(i -> Optional.ofNullable(recordingRows.get(i.<UUID>getArgument(0))));
    when(recordings.findByOwnerIdAndStatusInOrderByUpdatedAtDesc(any(), any())).thenAnswer(i ->
        recordingRows.values().stream()
            .filter(r -> r.getOwnerId().equals(i.getArgument(0)))
            .filter(r -> ((java.util.Collection<String>) i.getArgument(1)).contains(r.getStatus()))
            .toList());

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
    browser = new DeviceDto(UUID.randomUUID(), access.workspaceId(), access.userId(), "Chrome",
        DevicePlatform.BROWSER, null, null, 1, DeviceStatus.ACTIVE, List.of(), "browser", true,
        "idle", Json.obj(), List.of("browser.record@1"), false, List.of(), Instant.now(),
        Instant.now());
    devices = mock(Devices.class);
    when(devices.list(access.workspaceId(), access.userId())).thenReturn(List.of(browser));
    when(devices.find(browser.id())).thenReturn(Optional.of(browser));

    commands = mock(DeviceCommands.class);
    when(commands.submit(any())).thenAnswer(i -> command(DeviceCommandStatus.DISPATCHED));
    when(commands.find(commandId)).thenAnswer(i -> Optional.of(command(DeviceCommandStatus.DISPATCHED)));

    DeviceActionCatalog catalog = mock(DeviceActionCatalog.class);
    when(catalog.resolve("ui.record", 0)).thenReturn(Optional.of(new DeviceActionSpec(
        "ui.record", 1, "ui", ActionType.READ, "Record app actions", null, Json.obj(), Json.obj(),
        List.of("app"), List.of("windows"), 1800)));
    when(catalog.resolve("browser.record", 0)).thenReturn(Optional.of(new DeviceActionSpec(
        "browser.record", 1, "browser", ActionType.READ, "Record", null, Json.obj(), Json.obj(),
        List.of("site"), List.of("browser"), 1800)));
    AgentDirectory agents = mock(AgentDirectory.class);
    when(agents.orchestrator(any())).thenReturn(new AgentDto(UUID.randomUUID(), access.userId(),
        "jizza", "Jizza", null, "", true, true));
    AutonomyGate autonomy = mock(AutonomyGate.class);
    when(autonomy.decide(any())).thenReturn(Decision.allow("default"));

    EncryptionService encryption = new EncryptionService() {
      public byte[] encrypt(byte[] plain) { return java.util.Base64.getEncoder().encode(plain); }
      public byte[] decrypt(byte[] ct) { return java.util.Base64.getDecoder().decode(ct); }
    };
    workflows = mock(WorkflowRegistry.class);
    when(workflows.save(any())).thenAnswer(i -> {
      WorkflowDto w = i.getArgument(0);
      savedWorkflows.add(w);
      UUID newId = w.id() != null ? w.id() : UUID.randomUUID();
      savedIds.add(newId);
      return new WorkflowDto(newId, w.userId(), w.name(), w.description(), w.graph(),
          w.inputSchema(), w.triggerConfig(), w.origin(), w.status(), null, 1, null, Instant.now());
    });
    library = mock(ObjectProvider.class);
    RealtimeGateway gateway = mock(RealtimeGateway.class);
    org.mockito.Mockito.doAnswer(i -> published.add(i.getArgument(2)))
        .when(gateway).publish(any(), anyString(), any());
    ObjectProvider<RealtimeGateway> realtime = mock(ObjectProvider.class);
    when(realtime.getIfAvailable()).thenReturn(gateway);

    service = new RecordingService(recordings, steps, devices, commands, catalog, encryption,
        workflows, library, realtime, agents, autonomy);
  }

  private WebRecordingEntity store(WebRecordingEntity r) {
    recordingRows.put(r.getId(), r);
    return r;
  }

  private DeviceCommandDto command(DeviceCommandStatus status) {
    return new DeviceCommandDto(commandId, browser.id(), browser.name(), access.userId(), null,
        null, "browser.record", 1, Json.obj(), status, null, null, null, null, List.of(),
        Instant.now().plusSeconds(1800), Instant.now(), null, null,
        status.finished() ? Instant.now().minusSeconds(10) : null);
  }

  private static JsonNode step(int seq, String action, String label, String input, boolean sensitive) {
    return Json.read("{\"seq\":" + seq + ",\"action\":\"" + action + "\",\"version\":1,\"label\":\""
        + label + "\",\"input\":" + input + ",\"meta\":{\"url\":\"https://portal.example.com/a\","
        + "\"sensitive\":" + sensitive + "}}");
  }

  private JsonNode event(UUID recordingId, JsonNode step) {
    var data = Json.obj().put("recordingId", recordingId.toString());
    data.set("step", step);
    return data;
  }

  private Recordings.Recording started() {
    return service.start(access, browser.id(), "https://portal.example.com", "Invoices");
  }

  @Test
  void startsARecordingOnTheBrowserAndNamesTheCommand() {
    var recording = started();

    assertThat(recording.status()).isEqualTo("recording");
    assertThat(recordingRows.get(recording.id()).getCommandId()).isEqualTo(commandId);
    verify(commands).submit(org.mockito.ArgumentMatchers.argThat(r ->
        r.interactive() && "browser.record".equals(r.action())
            && r.input().path("recordingId").asText().equals(recording.id().toString())
            && r.input().path("maxMinutes").asInt() == 30));
  }

  @Test
  void refusesASecondRecordingOnTheSameBrowserAndABadUrl() {
    started();
    assertThatThrownBy(this::started).isInstanceOf(ConflictException.class);
    assertThatThrownBy(() -> service.start(access, browser.id(), "javascript:alert(1)", "x"))
        .isInstanceOf(ValidationException.class);
  }

  @Test
  void storesStepsInSeqOrderIgnoringDuplicatesAndOutOfOrderArrivals() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step",
        event(id, step(2, "browser.click", "Click B", "{}", false)));
    service.accept(browser.id(), access.userId(), "browser.recording.step",
        event(id, step(0, "browser.open", "Open", "{\"url\":\"https://portal.example.com\"}", false)));
    service.accept(browser.id(), access.userId(), "browser.recording.step",
        event(id, step(2, "browser.click", "Click B again", "{}", false)));
    service.accept(browser.id(), access.userId(), "browser.recording.step",
        event(id, step(1, "browser.click", "Click A", "{}", false)));

    var steps = service.get(access, id).steps();
    assertThat(steps).extracting(Recordings.RecordedStep::seq).containsExactly(0, 1, 2);
    assertThat(steps.get(2).step().path("label").asText()).isEqualTo("Click B");
    assertThat(recordingRows.get(id).getStepCount()).isEqualTo(3);
    assertThat(published).isNotEmpty();
  }

  @Test
  void dropsEventsFromAnotherDeviceOwnerOrAFinishedRecording() {
    var id = started().id();
    var ev = event(id, step(0, "browser.click", "Click", "{}", false));

    service.accept(UUID.randomUUID(), access.userId(), "browser.recording.step", ev);
    service.accept(browser.id(), UUID.randomUUID(), "browser.recording.step", ev);
    assertThat(stepRows).isEmpty();

    service.accept(browser.id(), access.userId(), "browser.recording.stopped",
        Json.obj().put("recordingId", id.toString()));
    assertThat(recordingRows.get(id).getStatus()).isEqualTo("review");
    recordingRows.get(id).setStoppedAt(java.time.Instant.now().minusSeconds(10));
    service.accept(browser.id(), access.userId(), "browser.recording.step", ev);
    assertThat(stepRows).isEmpty();
  }

  @Test
  void cancellingInTheSidePanelDiscardsTheRecording() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step",
        event(id, step(0, "browser.click", "Click", "{}", false)));
    service.accept(browser.id(), access.userId(), "browser.recording.stopped",
        Json.obj().put("recordingId", id.toString()).put("discarded", true));
    assertThat(recordingRows.get(id).getStatus()).isEqualTo("discarded");
  }

  @Test
  void aStepHandledJustAfterStoppedIsStillKept() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.stopped",
        Json.obj().put("recordingId", id.toString()));
    service.accept(browser.id(), access.userId(), "browser.recording.step",
        event(id, step(0, "browser.click", "Last click", "{}", false)));

    assertThat(stepRows).hasSize(1);
    assertThat(recordingRows.get(id).getStepCount()).isEqualTo(1);
    assertThat(recordingRows.get(id).getStatus()).isEqualTo("review");
  }

  @Test
  void aSensitiveStepNeverKeepsItsValue() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(0, "browser.setText", "Password", "{\"text\":\"hunter2\"}", true)));

    assertThat(new String(stepRows.get(0).getStep()))
        .isNotEqualTo("").doesNotContain("hunter2");
    assertThat(new String(java.util.Base64.getDecoder().decode(stepRows.get(0).getStep())))
        .doesNotContain("hunter2");
  }

  @Test
  void reviewEditsDeleteMoveMapAndPickALoginThenSaveARecordedWorkflow() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(0, "browser.open", "Open", "{\"url\":\"https://portal.example.com\"}", false)));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.setText", "Invoice", "{\"element\":{\"strategies\":[{\"by\":\"css\",\"value\":\"#i\"}]},\"text\":\"INV-1\"}", false)));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(2, "browser.setText", "Password", "{\"text\":\"x\"}", true)));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(3, "browser.click", "Oops", "{}", false)));
    service.stop(access, id);
    verify(commands).cancel(any(), anyString());

    var edited = service.edit(access, id, List.of(
        new Recordings.EditOp("delete", 3, null, null, null, null, null, null),
        new Recordings.EditOp("move", 2, 1, null, null, null, null, null),
        new Recordings.EditOp("relabel", 1, null, "Invoice number", null, null, null, null),
        new Recordings.EditOp("map", 1, null, null, "text",
            new Recordings.Input("invoiceNo", "text", null), null, null)));

    assertThat(edited.steps().stream().filter(s -> !s.deleted()).map(s -> s.seq()).toList())
        .containsExactly(0, 2, 1);
    assertThat(edited.stepCount()).isEqualTo(3);

    assertThatThrownBy(() -> service.save(access, id,
        new Recordings.SaveRequest("Invoices", null, null)))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("Choose a saved login for the password step");

    service.edit(access, id, List.of(
        new Recordings.EditOp("secret", 2, null, null, null, null, "login-1", null)));
    var saved = service.save(access, id, new Recordings.SaveRequest("Invoices", "Pays invoices", null));

    assertThat(saved.workflowId()).isNotNull();
    var workflow = savedWorkflows.get(0);
    assertThat(workflow.origin()).isEqualTo(WorkflowOrigin.RECORDED);
    assertThat(workflow.graph().toString()).contains("{{ input.invoiceNo }}")
        .doesNotContain("hunter2").doesNotContain("\"text\":\"x\"");
    assertThat(recordingRows.get(id).getStatus()).isEqualTo("saved");
    assertThat(recordingRows.get(id).getWorkflowId()).isEqualTo(saved.workflowId());
  }

  @Test
  void aUsernameBoxTypesASavedLoginsUsernameAndGetsItsTextBack() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.setText", "User Name", "{\"text\":\"chiam\"}", false)));
    service.stop(access, id);

    service.edit(access, id, List.of(
        new Recordings.EditOp("secret", 1, null, null, null, null, "login-1", null)));
    var user = service.get(access, id).steps().stream().filter(s -> s.seq() == 1)
        .findFirst().orElseThrow().step();
    assertThat(user.path("secretRef").asText()).isEqualTo("login-1");
    assertThat(user.path("input").has("text")).isFalse();

    service.edit(access, id, List.of(
        new Recordings.EditOp("secret", 1, null, null, null, null, null, null)));
    user = service.get(access, id).steps().stream().filter(s -> s.seq() == 1)
        .findFirst().orElseThrow().step();
    assertThat(user.path("secretRef").isNull()).isTrue();
    assertThat(user.path("input").path("text").asText()).isEqualTo("chiam");
  }

  @Test
  void theSidePanelRenamesAndMakesInputsButNeverFromAPassword() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.setText", "Invoice", "{\"text\":\"INV-1\"}", false)));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(2, "browser.setText", "Password", "{\"text\":\"x\"}", true)));
    var relabel = Json.obj().put("recordingId", id.toString()).put("op", "relabel").put("seq", 1)
        .put("label", "Invoice number");
    var map = Json.obj().put("recordingId", id.toString()).put("op", "map").put("seq", 1)
        .put("field", "text");
    map.putObject("input").put("name", "invoiceNo").put("type", "text");
    var mapPassword = Json.obj().put("recordingId", id.toString()).put("op", "map").put("seq", 2)
        .put("field", "text");
    mapPassword.putObject("input").put("name", "pw").put("type", "text");
    var secret = Json.obj().put("recordingId", id.toString()).put("op", "secret").put("seq", 2)
        .put("secretRef", "login-1");
    for (var edit : List.of(relabel, map, mapPassword, secret)) {
      service.accept(browser.id(), access.userId(), "browser.recording.edit", edit);
    }

    var steps = service.get(access, id).steps();
    var invoice = steps.stream().filter(s -> s.seq() == 1).findFirst().orElseThrow().step();
    assertThat(invoice.path("label").asText()).isEqualTo("Invoice number");
    assertThat(invoice.path("mappings").path("text").path("name").asText()).isEqualTo("invoiceNo");
    assertThat(invoice.path("mappings").path("text").path("default").asText()).isEqualTo("INV-1");
    var password = steps.stream().filter(s -> s.seq() == 2).findFirst().orElseThrow().step();
    assertThat(password.has("mappings")).isFalse();
    assertThat(password.path("secretRef").isNull()).isTrue();
  }

  @Test
  void aMandatoryInputKeepsNoRecordedValue() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.setText", "Passenger name", "{\"text\":\"Chiam\"}", false)));
    var map = Json.obj().put("recordingId", id.toString()).put("op", "map").put("seq", 1)
        .put("field", "text");
    map.putObject("input").put("name", "passenger").put("type", "text").put("required", true);
    service.accept(browser.id(), access.userId(), "browser.recording.edit", map);

    var mapping = service.get(access, id).steps().get(0).step().path("mappings").path("text");
    assertThat(mapping.path("name").asText()).isEqualTo("passenger");
    assertThat(mapping.path("required").asBoolean()).isTrue();
    assertThat(mapping.path("default").asText()).isEmpty();
  }

  @Test
  void anInputKeepsItsCatalogueDetailsAndRefusesBadOnes() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.setText", "Seats", "{\"text\":\"2\"}", false)));
    service.stop(access, id);
    service.edit(access, id, List.of(new Recordings.EditOp("map", 1, null, null, "text",
        new Recordings.Input("seats", "number", null, null, null, "Seats", "Journey", "upFront",
            null, null, 1.0, 6.0, null, null), null, null)));

    var mapping = service.get(access, id).steps().get(0).step().path("mappings").path("text");
    assertThat(mapping.path("label").asText()).isEqualTo("Seats");
    assertThat(mapping.path("group").asText()).isEqualTo("Journey");
    assertThat(mapping.path("ask").asText()).isEqualTo("upFront");
    assertThat(mapping.path("max").asInt()).isEqualTo(6);

    assertThatThrownBy(() -> service.edit(access, id, List.of(new Recordings.EditOp("map", 1,
        null, null, "text", new Recordings.Input("seats", "number", null, null, null, null, null,
            "sometimes", null, null, null, null, null, null), null, null))))
        .hasMessageContaining("upFront, atStep or ifMissing");
    assertThatThrownBy(() -> service.edit(access, id, List.of(new Recordings.EditOp("map", 1,
        null, null, "text", new Recordings.Input("seats", "number", null, null, null, null, null,
            null, null, null, null, null, "[broken", null), null, null))))
        .hasMessageContaining("pattern is not valid");
  }

  @Test
  void editFormChangesALayersFieldsAndItsInputsFollowTheirFields() {
    var id = started().id();
    String el = "{\"strategies\":[{\"by\":\"css\",\"value\":\"#x\"}]}";
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.fillLayer", "Fill in Task details",
            ("{\"groups\":[{\"id\":\"g1\",\"title\":\"Details\"}],"
                + "\"fields\":[{\"id\":\"f1\",\"label\":\"Title\",\"kind\":\"text\",\"value\":\"Plan\",\"element\":%1$s},"
                + "{\"id\":\"f2\",\"label\":\"Project\",\"kind\":\"select\",\"value\":\"Jizza\",\"element\":%1$s}],"
                + "\"buttons\":[{\"id\":\"b1\",\"name\":\"Submit\",\"element\":%1$s}],\"button\":\"b1\"}")
                .formatted(el), false)));
    var map = Json.obj().put("recordingId", id.toString()).put("op", "map").put("seq", 1)
        .put("field", "fields.1.value");
    map.putObject("input").put("name", "project").put("type", "text");
    service.accept(browser.id(), access.userId(), "browser.recording.edit", map);

    // Title taken away, a Billable checkbox added after Project, which is now mandatory.
    var layer = Json.obj();
    layer.putArray("groups").addObject().put("id", "g1").put("title", "Details");
    var fields = layer.putArray("fields");
    fields.addObject().put("id", "f2").put("label", "Project").put("kind", "select")
        .put("value", "Jizza").put("required", true).set("element", Json.read(el));
    fields.addObject().put("id", "f3").put("label", "Billable").put("kind", "checkbox")
        .put("value", true).set("element", Json.read(el));
    var buttons = layer.putArray("buttons");
    buttons.addObject().put("id", "b1").put("name", "Submit").set("element", Json.read(el));
    buttons.addObject().put("id", "b2").put("name", "Cancel").set("element", Json.read(el));
    var edit = Json.obj().put("recordingId", id.toString()).put("op", "update").put("seq", 1);
    edit.putObject("patch").set("layer", layer);
    service.accept(browser.id(), access.userId(), "browser.recording.edit", edit);

    JsonNode step = service.get(access, id).steps().get(0).step();
    assertThat(step.path("input").path("fields").size()).isEqualTo(2);
    assertThat(step.path("input").path("fields").get(0).path("required").asBoolean()).isTrue();
    assertThat(step.path("input").path("buttons").size()).isEqualTo(2);
    assertThat(step.path("input").has("button")).isFalse();
    assertThat(step.path("mappings").has("fields.0.value")).isTrue();
    assertThat(step.path("mappings").has("fields.1.value")).isFalse();

    // A form that breaks the rules is left as it was.
    var bad = Json.obj().put("recordingId", id.toString()).put("op", "update").put("seq", 1);
    bad.putObject("patch").putObject("layer").putArray("fields");
    ((com.fasterxml.jackson.databind.node.ObjectNode) bad.get("patch").get("layer")).putArray("buttons");
    service.accept(browser.id(), access.userId(), "browser.recording.edit", bad);
    assertThat(service.get(access, id).steps().get(0).step().path("input").path("buttons").size())
        .isEqualTo(2);
  }

  @Test
  void anUnmapFromTheBrowserIsApplied() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.setText", "Name", "{\"text\":\"Asha\"}", false)));
    var map = Json.obj().put("recordingId", id.toString()).put("op", "map").put("seq", 1)
        .put("field", "text");
    map.putObject("input").put("name", "who").put("type", "text");
    service.accept(browser.id(), access.userId(), "browser.recording.edit", map);
    var unmap = Json.obj().put("recordingId", id.toString()).put("op", "map").put("seq", 1)
        .put("field", "text").putNull("input");
    service.accept(browser.id(), access.userId(), "browser.recording.edit", unmap);

    assertThat(service.get(access, id).steps().get(0).step().path("mappings").has("text")).isFalse();
  }

  @Test
  void aClickThatStartedADownloadBecomesADownloadStepWhoseFileIsAResult() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.click", "Click Export CSV",
            "{\"element\":{\"strategies\":[{\"by\":\"css\",\"value\":\"#x\"}]},\"button\":\"left\"}",
            false)));
    service.accept(browser.id(), access.userId(), "browser.recording.edit", Json.obj()
        .put("recordingId", id.toString()).put("op", "update").put("seq", 1)
        .set("patch", Json.obj().put("download", true)));

    JsonNode step = service.get(access, id).steps().get(0).step();
    assertThat(step.path("action").asText()).isEqualTo("browser.download");
    assertThat(step.path("label").asText()).isEqualTo("Download from Export CSV");
    assertThat(step.path("input").has("button")).isFalse();
    assertThat(step.path("input").has("element")).isTrue();

    service.stop(access, id);
    service.save(access, id, new Recordings.SaveRequest("Export", null, null));
    String graph = savedWorkflows.get(0).graph().toString();
    assertThat(graph).contains("\"type\":\"file\"").contains(".file }}");
  }

  @Test
  void anUploadStepFitsAPictureToWhatTheSiteAsks() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.uploadFile", "Upload photo", "{\"file\":\"me.jpg\"}", false)));
    var edit = Json.obj().put("recordingId", id.toString()).put("op", "update").put("seq", 1);
    edit.putObject("patch").putObject("transform").put("maxKb", 50).put("width", 200)
        .put("format", "jpeg");
    service.accept(browser.id(), access.userId(), "browser.recording.edit", edit);
    assertThat(service.get(access, id).steps().get(0).step().path("input").path("transform").toString())
        .isEqualTo("{\"maxKb\":50,\"width\":200,\"format\":\"jpeg\"}");
    assertThatThrownBy(() -> RecordingService.pictureFit(Json.obj().put("format", "gif")))
        .hasMessageContaining("JPEG, PNG or WebP");
    assertThatThrownBy(() -> RecordingService.pictureFit(Json.obj().put("maxKb", 0)))
        .hasMessageContaining("whole number");
  }

  @Test
  void aWaitForWhatHappensKeepsLookingAsTheReviewSays() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.waitFor", "Wait for a slot",
            "{\"outcomes\":[{\"name\":\"Open\",\"text\":\"Slot open\"}]}", false)));
    var edit = Json.obj().put("recordingId", id.toString()).put("op", "update").put("seq", 1);
    edit.putObject("patch").putObject("poll").put("everySec", 60).put("forMinutes", 30);
    service.accept(browser.id(), access.userId(), "browser.recording.edit", edit);
    assertThat(service.get(access, id).steps().get(0).step().path("meta").path("poll").toString())
        .isEqualTo("{\"everySec\":60,\"forMinutes\":30}");

    service.stop(access, id);
    service.save(access, id, new Recordings.SaveRequest("Slots", null, null));
    assertThat(savedWorkflows.get(0).graph().toString()).contains("\"poll\":{\"everySec\":60");
    assertThatThrownBy(() -> StepCompiler.pollRule(Json.obj().put("everySec", 5).put("forMinutes", 1)))
        .hasMessageContaining("15 seconds");
    assertThatThrownBy(() -> StepCompiler.pollRule(Json.obj().put("everySec", 60)))
        .hasMessageContaining("how long");
  }

  @Test
  void aClickOnASeatMapBecomesTapsOnAPictureEachRun() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.click", "Click Seat map",
            "{\"element\":{\"strategies\":[{\"by\":\"css\",\"value\":\"#map\"}]},\"offset\":{\"x\":3,\"y\":4}}",
            false)));
    var edit = Json.obj().put("recordingId", id.toString()).put("op", "update").put("seq", 1);
    edit.putObject("patch").put("tapPicture", true);
    service.accept(browser.id(), access.userId(), "browser.recording.edit", edit);

    JsonNode step = service.get(access, id).steps().get(0).step();
    assertThat(step.path("action").asText()).isEqualTo("browser.tapPoints");
    assertThat(step.path("label").asText()).isEqualTo("Let me tap on Seat map");
    assertThat(step.path("input").has("offset")).isFalse();
    assertThat(step.path("input").has("element")).isTrue();
  }

  @Test
  void onlyAClickCanBecomeADownload() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.setText", "Name", "{\"text\":\"Asha\"}", false)));
    var edit = Json.obj().put("recordingId", id.toString()).put("op", "update").put("seq", 1);
    edit.putObject("patch").put("download", true);
    service.accept(browser.id(), access.userId(), "browser.recording.edit", edit);
    assertThat(service.get(access, id).steps().get(0).step().path("action").asText())
        .isEqualTo("browser.setText");
  }

  @Test
  void theRowsOfARepeatedSectionBecomeAListInput() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.fillRows", "Fill a row for each Passenger",
            "{\"rowCss\":\"app-passenger\",\"columns\":[{\"key\":\"name\",\"css\":\"input\","
                + "\"kind\":\"text\"}],\"rows\":[{\"name\":\"Asha\"},{\"name\":\"Ravi\"}]}", false)));
    var map = Json.obj().put("recordingId", id.toString()).put("op", "map").put("seq", 1)
        .put("field", "rows");
    map.putObject("input").put("name", "passengers").put("type", "list");
    service.accept(browser.id(), access.userId(), "browser.recording.edit", map);

    var mapping = service.get(access, id).steps().get(0).step().path("mappings").path("rows");
    assertThat(mapping.path("name").asText()).isEqualTo("passengers");
    assertThat(mapping.path("type").asText()).isEqualTo("list");
    assertThat(mapping.path("default").toString())
        .isEqualTo("[{\"name\":\"Asha\"},{\"name\":\"Ravi\"}]");
  }

  @Test
  void aKindOfRowThatMayBeNoneStartsEachRunWithNone() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.fillRows", "Fill a row for each Infant",
            "{\"rowCss\":\"app-infant\",\"columns\":[{\"key\":\"name\",\"css\":\"input\","
                + "\"kind\":\"text\"}],\"rows\":[{\"name\":\"Baby\"}],\"optional\":true}", false)));
    var map = Json.obj().put("recordingId", id.toString()).put("op", "map").put("seq", 1)
        .put("field", "rows");
    map.putObject("input").put("name", "infants").put("type", "list")
        .set("default", Json.mapper().createArrayNode());
    service.accept(browser.id(), access.userId(), "browser.recording.edit", map);

    var step = service.get(access, id).steps().get(0).step();
    assertThat(step.path("mappings").path("rows").path("default").toString()).isEqualTo("[]");
    assertThat(step.path("input").path("optional").asBoolean()).isTrue();
  }

  @Test
  void aManualFieldsDropdownChoiceDateAndCheckboxBecomeInputs() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.selectItem", "Class",
            "{\"element\":{\"strategies\":[{\"by\":\"css\",\"value\":\"#c\"}]},"
                + "\"by\":\"label\",\"items\":[\"Sleeper\"]}", false)));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(2, "browser.pickDate", "Journey",
            "{\"element\":{\"strategies\":[{\"by\":\"css\",\"value\":\"#d\"}]},"
                + "\"date\":\"20 Nov 2026\"}", false)));
    for (String[] edit : new String[][] {{"1", "items", "travelClass", "text"},
        {"2", "date", "journeyDate", "date"}}) {
      var map = Json.obj().put("recordingId", id.toString()).put("op", "map")
          .put("seq", Integer.parseInt(edit[0])).put("field", edit[1]);
      map.putObject("input").put("name", edit[2]).put("type", edit[3]);
      service.accept(browser.id(), access.userId(), "browser.recording.edit", map);
    }
    var steps = service.get(access, id).steps();
    var travelClass = steps.stream().filter(s -> s.seq() == 1).findFirst().orElseThrow().step();
    assertThat(travelClass.path("mappings").path("items").path("name").asText())
        .isEqualTo("travelClass");
    assertThat(travelClass.path("mappings").path("items").path("default").asText())
        .isEqualTo("Sleeper");
    var date = steps.stream().filter(s -> s.seq() == 2).findFirst().orElseThrow().step();
    assertThat(date.path("mappings").path("date").path("type").asText()).isEqualTo("date");

    service.stop(access, id);
    service.save(access, id, new Recordings.SaveRequest("Book", null, null));
    assertThat(savedWorkflows.get(0).graph().toString())
        .contains("\"items\":\"{{ input.travelClass }}\"")
        .contains("{{ input.journeyDate }}");
  }

  @Test
  void restoreUndoesADelete() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.click", "Search", "{}", false)));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(2, "browser.click", "Book", "{}", false)));
    service.stop(access, id);

    service.edit(access, id, List.of(
        new Recordings.EditOp("delete", 1, null, null, null, null, null, null)));
    var restored = service.edit(access, id, List.of(
        new Recordings.EditOp("restore", 1, null, null, null, null, null, null)));

    // The step shows again, in the place it had.
    assertThat(restored.steps().stream().filter(s -> !s.deleted()).map(Recordings.RecordedStep::seq))
        .containsExactly(1, 2);
  }

  @Test
  void removeFieldDropsAFormFieldAndShiftsLaterMappings() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.fillForm", "Traveller details",
            "{\"fields\":[{\"kind\":\"text\",\"label\":\"Name\",\"value\":\"Asha\"},"
                + "{\"kind\":\"text\",\"label\":\"Middle\",\"value\":\"K\"},"
                + "{\"kind\":\"text\",\"label\":\"Age\",\"value\":\"34\"}]}", false)));
    for (String[] m : new String[][] {{"fields.0.value", "name"}, {"fields.2.value", "age"}}) {
      var map = Json.obj().put("recordingId", id.toString()).put("op", "map")
          .put("seq", 1).put("field", m[0]);
      map.putObject("input").put("name", m[1]).put("type", "text");
      service.accept(browser.id(), access.userId(), "browser.recording.edit", map);
    }
    service.stop(access, id);

    var edited = service.edit(access, id, List.of(
        new Recordings.EditOp("removeField", 1, 1, null, null, null, null, null)));

    var step = edited.steps().get(0).step();
    assertThat(step.path("input").path("fields")).hasSize(2);
    assertThat(step.path("input").path("fields").get(1).path("label").asText()).isEqualTo("Age");
    // The mapping that pointed at fields.2.value follows its field to fields.1.value.
    assertThat(step.path("mappings").path("fields.0.value").path("name").asText())
        .isEqualTo("name");
    assertThat(step.path("mappings").path("fields.1.value").path("name").asText()).isEqualTo("age");
    assertThat(step.path("mappings").has("fields.2.value")).isFalse();
  }

  @Test
  void removeFieldDropsARowsColumnEverywhere() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.fillRows", "Fill a row for each traveller",
            "{\"row\":{\"strategies\":[{\"by\":\"css\",\"value\":\".row\"}]},\"rowCss\":\".row\","
                + "\"columns\":[{\"name\":\"name\",\"kind\":\"text\"},"
                + "{\"name\":\"food\",\"kind\":\"select\"}],"
                + "\"rows\":[{\"name\":\"Asha\",\"food\":\"Veg\"},"
                + "{\"name\":\"Ravi\",\"food\":\"None\"}]}", false)));
    service.stop(access, id);

    var edited = service.edit(access, id, List.of(
        new Recordings.EditOp("removeField", 1, 1, null, null, null, null, null)));

    var input = edited.steps().get(0).step().path("input");
    assertThat(input.path("columns")).hasSize(1);
    assertThat(input.path("rows").get(0).has("food")).isFalse();
    assertThat(input.path("rows").get(1).has("food")).isFalse();
    assertThat(input.path("rows").get(0).path("name").asText()).isEqualTo("Asha");
  }

  @Test
  void removeFieldRefusesStepsWithoutFields() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.click", "Search", "{}", false)));
    service.stop(access, id);
    assertThatThrownBy(() -> service.edit(access, id, List.of(
        new Recordings.EditOp("removeField", 1, 0, null, null, null, null, null))))
        .isInstanceOf(ValidationException.class);
  }

  @Test
  void eachFieldOfAFormStepCanBecomeAnInput() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.fillForm", "Passenger details",
            "{\"fields\":[{\"element\":{\"strategies\":[{\"by\":\"css\",\"value\":\"#n\"}]},"
                + "\"kind\":\"text\",\"label\":\"Name\",\"value\":\"Asha\"},"
                + "{\"element\":{\"strategies\":[{\"by\":\"css\",\"value\":\"#a\"}]},"
                + "\"kind\":\"text\",\"label\":\"Age\",\"value\":\"34\"}]}", false)));
    var map = Json.obj().put("recordingId", id.toString()).put("op", "map")
        .put("seq", 1).put("field", "fields.1.value");
    map.putObject("input").put("name", "age").put("type", "text");
    service.accept(browser.id(), access.userId(), "browser.recording.edit", map);

    var step = service.get(access, id).steps().get(0).step();
    assertThat(step.path("mappings").path("fields.1.value").path("default").asText())
        .isEqualTo("34");
    service.stop(access, id);
    service.save(access, id, new Recordings.SaveRequest("Book", null, null));
    var graph = savedWorkflows.get(0).graph().toString();
    assertThat(graph).contains("\"value\":\"{{ input.age }}\"").contains("\"value\":\"Asha\"");
  }

  @Test
  void aListChoiceInputDoesNotKeepTheItemRecorded() {
    var id = started().id();
    var step = (com.fasterxml.jackson.databind.node.ObjectNode) step(1, "browser.clickItem",
        "Choose Showtime", "{\"element\":{\"strategies\":[{\"by\":\"css\",\"value\":\".t\"}]},"
            + "\"item\":\"07:15 PM\",\"within\":{\"element\":{\"strategies\":[{\"by\":\"css\","
            + "\"value\":\".v\"}]},\"item\":\"PVR\"}}", false);
    ((com.fasterxml.jackson.databind.node.ObjectNode) step.get("meta")).set("list", Json.read(
        "{\"title\":\"Showtime\",\"withinTitle\":\"Theatre\",\"kind\":\"time\",\"count\":2}"));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id, step));
    service.stop(access, id);
    service.edit(access, id, List.of(
        new Recordings.EditOp("map", 1, null, null, "item",
            new Recordings.Input("time", "text", null), null, null),
        new Recordings.EditOp("map", 1, null, null, "within.item",
            new Recordings.Input("theatre", "text", null), null, null)));

    // Each run chooses from what the page lists then: no recorded theatre or showtime is kept.
    var saved = service.get(access, id).steps().get(0).step();
    assertThat(saved.path("mappings").path("item").path("default").asText()).isEmpty();
    assertThat(saved.path("mappings").path("within.item").path("default").asText()).isEmpty();
    service.save(access, id, new Recordings.SaveRequest("Book", null, null));
    var graph = savedWorkflows.get(0).graph().toString();
    assertThat(graph).doesNotContain("\"default\":\"PVR\"")
        .doesNotContain("\"default\":\"07:15 PM\"");
  }

  @Test
  void aNamedListKeepsItsNamesAndChoicesForTheBuilder() {
    var id = started().id();
    var step = (com.fasterxml.jackson.databind.node.ObjectNode) step(1, "browser.clickItem",
        "Choose Showtime", "{\"element\":{\"strategies\":[{\"by\":\"css\",\"value\":\".t\"}]},"
            + "\"item\":\"07:15 PM\",\"within\":{\"element\":{\"strategies\":[{\"by\":\"css\","
            + "\"value\":\".v\"}]},\"item\":\"PVR\",\"titleCss\":\"h3\"}}", false);
    ((com.fasterxml.jackson.databind.node.ObjectNode) step.get("meta")).set("list", Json.read(
        "{\"title\":\"Showtime\",\"withinTitle\":\"Theatre\",\"named\":true,\"kind\":\"time\","
            + "\"count\":2,\"options\":[\"07:15 PM\",\"10:45 PM\"],"
            + "\"groups\":[{\"label\":\"PVR\",\"items\":[\"07:15 PM\",\"10:45 PM\"]},"
            + "{\"label\":\"INOX\",\"items\":[\"01:00 PM\"]}],"
            + "\"dependsOn\":{\"title\":\"Theatre\",\"inputName\":\"theatre\","
            + "\"relation\":\"inside\"}}"));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id, step));
    service.stop(access, id);
    service.save(access, id, new Recordings.SaveRequest("Book", null, null));

    JsonNode node = null;
    for (JsonNode n : savedWorkflows.get(0).graph().path("nodes")) {
      if ("browser.clickItem".equals(n.path("config").path("action").asText())) node = n;
    }
    assertThat(node).isNotNull();
    JsonNode list = node.path("config").path("list");
    assertThat(list.path("title").asText()).isEqualTo("Showtime");
    assertThat(list.path("withinTitle").asText()).isEqualTo("Theatre");
    assertThat(list.path("named").asBoolean()).isTrue();
    assertThat(list.path("groups").get(1).path("label").asText()).isEqualTo("INOX");
    assertThat(list.path("dependsOn").path("title").asText()).isEqualTo("Theatre");
    assertThat(list.path("dependsOn").path("inputName").asText()).isEqualTo("theatre");
    assertThat(list.path("dependsOn").path("relation").asText()).isEqualTo("inside");
    assertThat(node.path("config").path("inputs").path("within").path("titleCss").asText())
        .isEqualTo("h3");
  }

  @Test
  void theItemAndCardOfAListChoiceBecomeInputs() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.clickItem", "Choose the time",
            "{\"element\":{\"strategies\":[{\"by\":\"css\",\"value\":\".t\"}]},\"item\":\"01:15 PM\","
                + "\"within\":{\"element\":{\"strategies\":[{\"by\":\"css\",\"value\":\".v\"}]},"
                + "\"item\":\"Vijay Park\"}}", false)));
    service.stop(access, id);
    service.edit(access, id, List.of(
        new Recordings.EditOp("map", 1, null, null, "item",
            new Recordings.Input("time", "text", null), null, null),
        new Recordings.EditOp("map", 1, null, null, "within.item",
            new Recordings.Input("cinema", "text", null), null, null)));

    var step = service.get(access, id).steps().get(0).step();
    assertThat(step.path("mappings").path("within.item").path("default").asText())
        .isEqualTo("Vijay Park");
    assertThat(step.path("mappings").path("item").path("default").asText()).isEqualTo("01:15 PM");
    assertThatThrownBy(() -> service.edit(access, id, List.of(
        new Recordings.EditOp("map", 1, null, null, "within",
            new Recordings.Input("x", "text", null), null, null))))
        .isInstanceOf(ValidationException.class);
  }

  @Test
  void insertsACheckBuiltFromAnEarlierElement() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(0, "browser.click", "Submit", "{\"element\":{\"strategies\":[{\"by\":\"css\",\"value\":\"#s\"}]}}", false)));
    service.stop(access, id);

    var edited = service.edit(access, id, List.of(new Recordings.EditOp("insertCheck", 0, null,
        null, null, null, null, new Recordings.Check("browser.exists", 0))));

    assertThat(edited.steps()).hasSize(2);
    assertThat(edited.steps().get(1).step().path("action").asText()).isEqualTo("browser.exists");
    assertThat(edited.steps().get(1).step().path("input").path("element").path("strategies")).hasSize(1);
  }

  @Test
  void insertsACheckThePageShowsStep() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(0, "browser.click", "Submit", "{\"element\":{\"label\":\"Submit\",\"strategies\":[{\"by\":\"css\",\"value\":\"#s\"}]}}", false)));
    service.stop(access, id);

    var edited = service.edit(access, id, List.of(new Recordings.EditOp("insertCheck", 0, null,
        null, null, null, null, new Recordings.Check("browser.assert", 0))));

    var check = edited.steps().get(1).step();
    assertThat(check.path("action").asText()).isEqualTo("browser.assert");
    assertThat(check.path("input").path("check").asText()).isEqualTo("shown");
    assertThat(check.path("label").asText()).isEqualTo("Check that Submit is shown");
  }

  @Test
  void aSecretPromptKeepsNoAnswerAndAsksForItOnEachRun() {
    var id = started().id();
    JsonNode dialog = step(0, "browser.handleDialog", "Answer PIN with OK",
        "{\"answer\":\"accept\",\"times\":\"once\",\"promptText\":\"4821\"}", true);
    ((com.fasterxml.jackson.databind.node.ObjectNode) dialog.get("meta")).putObject("dialog")
        .put("type", "prompt").put("message", "Enter your PIN");
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id, dialog));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.assert", "Check the page says Saved",
            "{\"check\":\"title\",\"text\":\"Saved\"}", false)));
    service.stop(access, id);

    var held = service.get(access, id).steps().get(0).step();
    assertThat(held.toString()).doesNotContain("4821");
    assertThat(held.path("mappings").path("promptText").path("name").asText()).isEqualTo("dialogAnswer");
    assertThat(held.path("mappings").path("promptText").path("label").asText()).isEqualTo("Enter your PIN");
    assertThatThrownBy(() -> service.edit(access, id, List.of(new Recordings.EditOp("map", 0, null,
        null, "promptText", null, null, null))))
        .isInstanceOf(ValidationException.class);
    service.edit(access, id, List.of(new Recordings.EditOp("map", 0, null, null, "promptText",
        new Recordings.Input("pin", "text", null), null, null)));

    service.save(access, id, new Recordings.SaveRequest("PIN", null, null));
    var graph = savedWorkflows.get(0).graph().toString();
    assertThat(graph).contains("{{ input.pin }}").doesNotContain("4821");
  }

  @Test
  void aStoppedCommandMovesARecordingToReviewAndOthersCannotSeeIt() {
    var id = started().id();
    when(commands.find(commandId)).thenReturn(Optional.of(command(DeviceCommandStatus.SUCCEEDED)));

    assertThat(service.get(access, id).status()).isEqualTo("review");

    Access other = new Access(access.workspaceId(), UUID.randomUUID());
    assertThatThrownBy(() -> service.get(other, id)).isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> service.discard(other, id)).isInstanceOf(NotFoundException.class);
  }

  @Test
  void editingARecordingStillBeingRecordedIsRefused() {
    var id = started().id();
    assertThatThrownBy(() -> service.edit(access, id, List.of()))
        .isInstanceOf(ConflictException.class);
  }

  // ---- desktop recordings (hotkey on a Windows PC) -------------------------------------------

  private DeviceDto windowsPc(Devices devices) {
    DeviceDto pc = new DeviceDto(UUID.randomUUID(), access.workspaceId(), access.userId(), "Office PC",
        DevicePlatform.WINDOWS, null, null, 1, DeviceStatus.ACTIVE, List.of(), "tpm", true,
        "idle", Json.obj(), List.of("ui.record@1", "ui.click@1"), false, List.of(), Instant.now(),
        Instant.now());
    when(devices.find(pc.id())).thenReturn(Optional.of(pc));
    return pc;
  }

  private JsonNode startedEvent(UUID id, String app) {
    return Json.obj().put("recordingId", id.toString()).put("app", app);
  }

  @Test
  void aHotkeyRecordingIsKeptAndFollowedByAnAttachingCommand() throws Exception {
    var pc = windowsPc(devicesMock());
    var id = UUID.randomUUID();

    service.accept(pc.id(), access.userId(), "desktop.recording.started", startedEvent(id, "Notepad"));
    service.accept(pc.id(), access.userId(), "desktop.recording.started", startedEvent(id, "Notepad"));
    service.accept(pc.id(), access.userId(), "desktop.recording.step", event(id, Json.read(
        "{\"seq\":0,\"action\":\"ui.openApp\",\"version\":1,\"label\":\"Open Notepad\","
            + "\"input\":{\"app\":\"notepad\"},\"meta\":{\"window\":\"Untitled - Notepad\"}}")));
    // A browser step, or a recording event of the other kind, is not part of it.
    service.accept(pc.id(), access.userId(), "desktop.recording.step",
        event(id, step(1, "browser.click", "Click", "{}", false)));
    service.accept(pc.id(), access.userId(), "browser.recording.step",
        event(id, step(2, "browser.click", "Click", "{}", false)));

    var recording = service.get(access, id);
    assertThat(recording.kind()).isEqualTo("desktop");
    assertThat(recording.app()).isEqualTo("Notepad");
    assertThat(recording.name()).isEqualTo("Notepad task");
    assertThat(recording.startUrl()).isNull();
    assertThat(recording.steps()).extracting(Recordings.RecordedStep::seq).containsExactly(0);
    verify(commands, org.mockito.Mockito.times(1)).submit(org.mockito.ArgumentMatchers.argThat(r ->
        "ui.record".equals(r.action()) && r.input().path("attach").asBoolean()
            && r.input().path("recordingId").asText().equals(id.toString())));

    service.accept(pc.id(), access.userId(), "desktop.recording.stopped",
        Json.obj().put("recordingId", id.toString()));
    service.save(access, id, new Recordings.SaveRequest("Notes", null, null));

    var graph = savedWorkflows.get(0).graph();
    assertThat(savedWorkflows.get(0).origin()).isEqualTo(WorkflowOrigin.RECORDED);
    assertThat(graph.path("nodes").findValuesAsText("label")).containsExactly("Start", "Open Notepad", "End");
    assertThat(graph.path("nodes").get(1).path("config").path("target").asText()).isEqualTo(pc.id().toString());
  }

  @Test
  void aHotkeyRecordingFromAnotherPersonsOrANonRecordingDeviceIsDropped() throws Exception {
    var devices = devicesMock();
    var pc = windowsPc(devices);
    var id = UUID.randomUUID();
    service.accept(browser.id(), access.userId(), "desktop.recording.started", startedEvent(id, "x"));
    assertThat(recordingRows).isEmpty();

    service.accept(pc.id(), access.userId(), "desktop.recording.started", startedEvent(id, "x"));
    service.accept(pc.id(), UUID.randomUUID(), "desktop.recording.step", event(id, Json.read(
        "{\"seq\":0,\"action\":\"ui.click\",\"version\":1,\"input\":{}}")));
    assertThat(service.get(access, id).stepCount()).isZero();
  }

  @Test
  void aNewHotkeyRecordingSendsAnOldOpenOneToReview() throws Exception {
    var pc = windowsPc(devicesMock());
    var first = UUID.randomUUID();
    var second = UUID.randomUUID();
    service.accept(pc.id(), access.userId(), "desktop.recording.started", startedEvent(first, "Excel"));
    service.accept(pc.id(), access.userId(), "desktop.recording.started", startedEvent(second, "Excel"));

    assertThat(recordingRows.get(first).getStatus()).isEqualTo("review");
    assertThat(recordingRows.get(second).getStatus()).isEqualTo("recording");
  }

  private Devices devicesMock() throws Exception {
    var field = RecordingService.class.getDeclaredField("devices");
    field.setAccessible(true);
    return (Devices) field.get(service);
  }

  // ---- Edit recording ----------------------------------------------------------------------

  private static final String ELEMENT = "{\"strategies\":[{\"by\":\"css\",\"value\":\"#x\"}],\"label\":\"Language popup\"}";

  /** A recording saved the usual way, and the workflow it became. */
  private WorkflowDto savedRecording() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(0, "browser.open", "Open", "{\"url\":\"https://portal.example.com\"}", false)));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(1, "browser.click", "Book tickets", "{\"element\":" + ELEMENT + "}", false)));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(2, "browser.click", "Tamil 2D", "{\"element\":" + ELEMENT + "}", false)));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(3, "browser.getText", "Total", "{\"element\":" + ELEMENT + "}", false)));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(4, "browser.setText", "Seats", "{\"element\":" + ELEMENT + ",\"text\":\"2\"}", false)));
    service.stop(access, id);
    service.edit(access, id, List.of(new Recordings.EditOp("map", 4, null, null, "text",
        new Recordings.Input("seats", "text", null), null, null)));
    var saved = service.save(access, id, new Recordings.SaveRequest("Book", null, null));
    WorkflowDto made = savedWorkflows.get(savedWorkflows.size() - 1);
    WorkflowDto workflow = new WorkflowDto(saved.workflowId(), access.userId(), made.name(),
        made.description(), made.graph(), null, null, WorkflowOrigin.RECORDED,
        com.jizza.engine.api.enums.WorkflowStatus.DRAFT, null, 1, null, Instant.now());
    when(workflows.find(workflow.id())).thenReturn(Optional.of(workflow));
    return workflow;
  }

  @Test
  void aSavedRecordingOpensForEditingWithItsStepsAndTestValues() {
    WorkflowDto workflow = savedRecording();
    var handed = new java.util.concurrent.atomic.AtomicReference<byte[]>();
    UUID fileId = UUID.randomUUID();
    when(devices.handFile(any(), anyString(), anyString(), any())).thenAnswer(i -> {
      handed.set(i.getArgument(3));
      return fileId;
    });

    var opened = service.openForEdit(access, workflow.id(), browser.id(),
        Json.obj().put("seats", "4"));

    assertThat(opened.sourceWorkflowId()).isEqualTo(workflow.id());
    assertThat(opened.status()).isEqualTo("recording");
    var sent = org.mockito.ArgumentCaptor.forClass(com.jizza.engine.api.device.DeviceCommandRequest.class);
    verify(commands, org.mockito.Mockito.atLeastOnce()).submit(sent.capture());
    JsonNode input = sent.getValue().input();
    assertThat(input.path("mapFirst").asBoolean(true)).isFalse();
    assertThat(input.path("url").asText()).isEqualTo("https://portal.example.com");
    assertThat(input.path("edit").path("stepsFile").asText()).isEqualTo(fileId.toString());

    JsonNode file = Json.read(new String(handed.get(), java.nio.charset.StandardCharsets.UTF_8));
    List<String> actions = new ArrayList<>();
    file.path("steps").forEach(s -> actions.add(s.path("action").asText()));
    assertThat(actions).containsExactly("browser.open", "browser.click", "browser.click",
        "browser.getText", "browser.setText", "browser.close");
    JsonNode seats = file.path("steps").get(4);
    assertThat(seats.path("input").path("text").asText()).isEqualTo("4");
    assertThat(seats.path("mapped").path("text").asText()).isEqualTo("seats");
    assertThat(stepRows.stream().filter(r -> r.getRecordingId().equals(opened.id()))).hasSize(6);
  }

  /** A saved recording whose one step chooses a showtime in a theatre, both run-time inputs. */
  private WorkflowDto savedListChoice() {
    var id = started().id();
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id,
        step(0, "browser.open", "Open", "{\"url\":\"https://portal.example.com\"}", false)));
    var step = (com.fasterxml.jackson.databind.node.ObjectNode) step(1, "browser.clickItem",
        "Choose Showtime \\\"07:15 PM\\\" in \\\"PVR\\\"", "{\"element\":" + ELEMENT
            + ",\"item\":\"07:15 PM\",\"within\":{\"element\":" + ELEMENT
            + ",\"item\":\"PVR\"}}", false);
    ((com.fasterxml.jackson.databind.node.ObjectNode) step.get("meta")).set("list", Json.read(
        "{\"title\":\"Showtime\",\"withinTitle\":\"Theatre\",\"kind\":\"time\",\"count\":2,"
            + "\"groups\":[{\"label\":\"PVR\",\"items\":[\"07:15 PM\",\"10:45 PM\"]}]}"));
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(id, step));
    service.stop(access, id);
    service.edit(access, id, List.of(
        new Recordings.EditOp("map", 1, null, null, "item",
            new Recordings.Input("time", "text", null), null, null),
        new Recordings.EditOp("map", 1, null, null, "within.item",
            new Recordings.Input("theatre", "text", null), null, null)));
    var saved = service.save(access, id, new Recordings.SaveRequest("Book", null, null));
    WorkflowDto made = savedWorkflows.get(savedWorkflows.size() - 1);
    return new WorkflowDto(saved.workflowId(), access.userId(), made.name(), made.description(),
        made.graph(), null, null, WorkflowOrigin.RECORDED,
        com.jizza.engine.api.enums.WorkflowStatus.DRAFT, null, 1, null, Instant.now());
  }

  private JsonNode stepsHandedForEdit(WorkflowDto workflow, JsonNode testValues) {
    when(workflows.find(workflow.id())).thenReturn(Optional.of(workflow));
    var handed = new java.util.concurrent.atomic.AtomicReference<byte[]>();
    when(devices.handFile(any(), anyString(), anyString(), any())).thenAnswer(i -> {
      handed.set(i.getArgument(3));
      return UUID.randomUUID();
    });
    service.openForEdit(access, workflow.id(), browser.id(), testValues);
    return Json.read(new String(handed.get(), java.nio.charset.StandardCharsets.UTF_8)).path("steps");
  }

  @Test
  void aListChoiceOpensForEditingWithTheItemRecorded() {
    WorkflowDto workflow = savedListChoice();
    JsonNode node = null;
    for (JsonNode n : workflow.graph().path("nodes")) {
      if ("browser.clickItem".equals(n.path("config").path("action").asText())) node = n;
    }
    // Runs still choose from the page: the inputs keep no default, the item is kept beside them.
    assertThat(node.path("config").path("inputs").path("item").asText()).isEqualTo("{{ input.time }}");
    assertThat(node.path("config").path("recorded").path("item").asText()).isEqualTo("07:15 PM");
    assertThat(node.path("config").path("recorded").path("within.item").asText()).isEqualTo("PVR");

    // An empty test value runs the step with what was recorded; a typed one with that.
    JsonNode choose = stepsHandedForEdit(workflow, Json.obj().put("time", "").put("theatre", "INOX")).get(1);
    assertThat(choose.path("input").path("item").asText()).isEqualTo("07:15 PM");
    assertThat(choose.path("input").path("within").path("item").asText()).isEqualTo("INOX");
    assertThat(choose.path("mapped").path("item").asText()).isEqualTo("time");
  }

  @Test
  void anOlderListChoiceGetsItsItemBackFromTheStepName() {
    WorkflowDto saved = savedListChoice();
    var graph = (com.fasterxml.jackson.databind.node.ObjectNode) saved.graph().deepCopy();
    graph.path("nodes").forEach(n -> ((com.fasterxml.jackson.databind.node.ObjectNode) n.path("config"))
        .remove("recorded"));
    WorkflowDto older = new WorkflowDto(saved.id(), saved.userId(), saved.name(),
        saved.description(), graph, null, null, WorkflowOrigin.RECORDED,
        com.jizza.engine.api.enums.WorkflowStatus.DRAFT, null, 1, null, Instant.now());

    JsonNode choose = stepsHandedForEdit(older, Json.obj()).get(1);
    assertThat(choose.path("input").path("item").asText()).isEqualTo("07:15 PM");
    assertThat(choose.path("input").path("within").path("item").asText()).isEqualTo("PVR");
  }

  @Test
  void editsAddAConditionAStepAndSettingsThenSaveANewVersionKeepingNodeIds() {
    WorkflowDto workflow = savedRecording();
    when(devices.handFile(any(), anyString(), anyString(), any())).thenReturn(UUID.randomUUID());
    when(workflows.saveNewVersion(any(), any())).thenAnswer(i -> new WorkflowDto(i.getArgument(0),
        access.userId(), workflow.name(), null, i.getArgument(1), null, null,
        WorkflowOrigin.RECORDED, com.jizza.engine.api.enums.WorkflowStatus.DRAFT, null, 2, null,
        Instant.now()));
    when(workflows.list(access.userId())).thenReturn(List.of());
    var opened = service.openForEdit(access, workflow.id(), browser.id(), Json.obj());
    List<Integer> seqs = new ArrayList<>();
    service.get(access, opened.id()).steps().forEach(s -> seqs.add(s.seq()));
    int bookSeq = seqs.get(1);
    int tamilSeq = seqs.get(2);
    int totalSeq = seqs.get(3);
    int next = seqs.stream().mapToInt(Integer::intValue).max().orElse(0) + 1;

    // The language pop-up step runs only when the pop-up is there.
    var ifData = event(opened.id(), Json.read("{\"seq\":" + next + ",\"action\":\"flow.if\","
        + "\"version\":1,\"label\":\"If the language pop-up is shown\",\"input\":{\"element\":"
        + ELEMENT + ",\"timeoutMs\":2000},\"meta\":{\"sensitive\":false}}"));
    ((com.fasterxml.jackson.databind.node.ObjectNode) ifData).put("after", bookSeq);
    service.accept(browser.id(), access.userId(), "browser.recording.step", ifData);
    var endData = event(opened.id(), Json.read("{\"seq\":" + (next + 1) + ",\"action\":\"flow.endIf\","
        + "\"version\":1,\"label\":\"End\",\"input\":{},\"meta\":{\"sensitive\":false}}"));
    ((com.fasterxml.jackson.databind.node.ObjectNode) endData).put("after", tamilSeq);
    service.accept(browser.id(), access.userId(), "browser.recording.step", endData);
    // A new action inserted where the person was, a step turned off, another made optional.
    var waitData = event(opened.id(), step(next + 2, "browser.click", "Accept cookies",
        "{\"element\":" + ELEMENT + "}", false));
    ((com.fasterxml.jackson.databind.node.ObjectNode) waitData).put("after", seqs.get(0));
    service.accept(browser.id(), access.userId(), "browser.recording.step", waitData);
    service.accept(browser.id(), access.userId(), "browser.recording.edit", Json.obj()
        .put("recordingId", opened.id().toString()).put("op", "update").put("seq", totalSeq)
        .set("patch", Json.obj().put("disabled", true)));
    service.accept(browser.id(), access.userId(), "browser.recording.edit", Json.obj()
        .put("recordingId", opened.id().toString()).put("op", "update").put("seq", tamilSeq)
        .set("patch", Json.obj().put("optional", true)));
    // Booking is the step that cannot be undone.
    service.accept(browser.id(), access.userId(), "browser.recording.edit", Json.obj()
        .put("recordingId", opened.id().toString()).put("op", "update").put("seq", bookSeq)
        .set("patch", Json.obj().put("irreversible", true)));
    service.accept(browser.id(), access.userId(), "browser.recording.stopped",
        Json.obj().put("recordingId", opened.id().toString()));

    var labels = service.get(access, opened.id()).steps().stream()
        .map(s -> s.step().path("label").asText()).toList();
    assertThat(labels).containsExactly("Open", "Accept cookies", "Book tickets",
        "If the language pop-up is shown", "Tamil 2D", "End", "Total", "Seats", "Close browser");

    var saved = service.save(access, opened.id(), new Recordings.SaveRequest(null, null, null));
    assertThat(saved.updated()).isTrue();
    assertThat(saved.version()).isEqualTo(2);
    var graph = org.mockito.ArgumentCaptor.forClass(JsonNode.class);
    verify(workflows).saveNewVersion(org.mockito.ArgumentMatchers.eq(workflow.id()), graph.capture());
    JsonNode g = graph.getValue();
    Map<String, JsonNode> byLabel = new HashMap<>();
    g.path("nodes").forEach(n -> byLabel.put(n.path("label").asText(), n));
    JsonNode branch = byLabel.get("If the language pop-up is shown");
    assertThat(branch.path("type").asText()).isEqualTo("BRANCH");
    assertThat(byLabel.get("Tamil 2D").path("config").path("optional").asBoolean()).isTrue();
    assertThat(byLabel.get("Total").path("config").path("disabled").asBoolean()).isTrue();
    assertThat(byLabel.get("Book tickets").path("config").path("irreversible").asBoolean()).isTrue();
    assertThat(byLabel.get("Tamil 2D").path("config").has("irreversible")).isFalse();
    // Steps kept their node ids, so {{ nodes.step_4.text }} still reads the Total.
    assertThat(byLabel.get("Total").path("id").asText()).isEqualTo("step_4");
    assertThat(byLabel.get("Accept cookies").path("id").asText()).isNotIn("step_1", "step_2",
        "step_3", "step_4", "step_5");
    // The pop-up branch: true runs Tamil 2D, false goes straight to Total; both meet there.
    List<String> fromBranch = new ArrayList<>();
    g.path("edges").forEach(e -> {
      if (e.path("from").asText().equals(branch.path("id").asText())) {
        fromBranch.add(e.path("branch").asText() + "->" + e.path("to").asText());
      }
    });
    assertThat(fromBranch).containsExactlyInAnyOrder(
        "true->" + byLabel.get("Tamil 2D").path("id").asText(),
        "false->" + byLabel.get("Total").path("id").asText());
    // Reading it back gives the same steps.
    var again = RecordingGraph.open(g);
    assertThat(again.steps().stream().map(s -> s.path("action").asText()).toList())
        .containsExactly("browser.open", "browser.click", "browser.click", "flow.if",
            "browser.click", "flow.endIf", "browser.getText", "browser.setText", "browser.close");
    assertThat(recordingRows.get(opened.id()).getStatus()).isEqualTo("saved");
  }

  @Test
  void anEditKeepsTheStepGroupsDrawnInTheBuilderForStepsStillThere() {
    JsonNode before = Json.read("{\"nodes\":[],\"edges\":[],\"groups\":["
        + "{\"id\":\"grp_a\",\"title\":\"Coach and date\",\"nodes\":[\"step_2\",\"step_3\",\"step_9\"],"
        + "\"locked\":true,\"collapsed\":true},"
        + "{\"id\":\"grp_b\",\"title\":\"Gone\",\"nodes\":[\"step_9\"]}]}");
    com.fasterxml.jackson.databind.node.ObjectNode after = (com.fasterxml.jackson.databind.node.ObjectNode)
        Json.read("{\"nodes\":[{\"id\":\"trigger\",\"type\":\"TRIGGER\"},{\"id\":\"step_2\"},"
            + "{\"id\":\"step_3\"},{\"id\":\"step_4\"}],\"edges\":[]}");
    RecordingGraph.keepGroups(after, before);
    assertThat(after.path("groups")).hasSize(1);
    JsonNode g = after.path("groups").get(0);
    assertThat(g.path("title").asText()).isEqualTo("Coach and date");
    assertThat(g.path("locked").asBoolean()).isTrue();
    assertThat(g.path("collapsed").asBoolean()).isTrue();
    assertThat(g.path("nodes").toString()).isEqualTo("[\"step_2\",\"step_3\"]");
    // A graph with no groups stays without them.
    com.fasterxml.jackson.databind.node.ObjectNode plain = (com.fasterxml.jackson.databind.node.ObjectNode)
        Json.read("{\"nodes\":[{\"id\":\"step_2\"}],\"edges\":[]}");
    RecordingGraph.keepGroups(plain, Json.read("{\"nodes\":[]}"));
    assertThat(plain.has("groups")).isFalse();
  }

  @Test
  void anEditedRecordingPastDraftCanOnlyBeSavedAsANewOne() {
    WorkflowDto draft = savedRecording();
    WorkflowDto approved = new WorkflowDto(draft.id(), draft.userId(), draft.name(), null,
        draft.graph(), null, null, WorkflowOrigin.RECORDED,
        com.jizza.engine.api.enums.WorkflowStatus.APPROVED, null, 1, null, Instant.now());
    when(workflows.find(draft.id())).thenReturn(Optional.of(approved));
    when(devices.handFile(any(), anyString(), anyString(), any())).thenReturn(UUID.randomUUID());
    var opened = service.openForEdit(access, draft.id(), browser.id(), null);
    service.stop(access, opened.id());

    assertThatThrownBy(() -> service.save(access, opened.id(), new Recordings.SaveRequest(null, null, null)))
        .isInstanceOf(ConflictException.class).hasMessageContaining("Save it as a new recording");
    var copy = service.save(access, opened.id(), new Recordings.SaveRequest("Book copy", null, null, true));
    assertThat(copy.updated()).isFalse();
    assertThat(savedWorkflows.get(savedWorkflows.size() - 1).name()).isEqualTo("Book copy");
  }

  @Test
  void aGraphForkedInTheBuilderIsRefusedForEditing() {
    var graph = Json.read("{\"nodes\":[{\"id\":\"start\",\"type\":\"TRIGGER\",\"config\":{}},"
        + "{\"id\":\"open\",\"type\":\"DEVICE_ACTION\",\"config\":{\"preset\":\"web\",\"action\":\"browser.open\",\"target\":\"sameBrowser\",\"inputs\":{\"url\":\"https://a.example.com\"}}},"
        + "{\"id\":\"b\",\"type\":\"BRANCH\",\"config\":{\"condition\":\"true\"}},"
        + "{\"id\":\"end\",\"type\":\"END\",\"config\":{}}],"
        + "\"edges\":[{\"from\":\"start\",\"to\":\"open\"},{\"from\":\"open\",\"to\":\"b\"},"
        + "{\"from\":\"b\",\"to\":\"end\",\"branch\":\"true\"},{\"from\":\"b\",\"to\":\"end\",\"branch\":\"false\"}]}");
    assertThatThrownBy(() -> RecordingGraph.open(graph)).isInstanceOf(ValidationException.class)
        .hasMessageContaining("only be changed in the builder");
  }

  @Test
  void workflowsRunningTheRecordingAreFoundAndTheirInputsUpdated() {
    WorkflowDto module = savedRecording();
    var parentGraph = Json.read("{\"nodes\":[{\"id\":\"start\",\"type\":\"TRIGGER\",\"config\":{}},"
        + "{\"id\":\"run\",\"type\":\"SUB_WORKFLOW\",\"label\":\"Book it\",\"config\":{\"workflowId\":\""
        + module.id() + "\",\"inputs\":{\"oldInput\":\"x\"}}},"
        + "{\"id\":\"end\",\"type\":\"END\",\"config\":{}}],"
        + "\"edges\":[{\"from\":\"start\",\"to\":\"run\"},{\"from\":\"run\",\"to\":\"end\"}]}");
    WorkflowDto parent = new WorkflowDto(UUID.randomUUID(), access.userId(), "Friday booking", null,
        parentGraph, null, null, WorkflowOrigin.USER_BUILT,
        com.jizza.engine.api.enums.WorkflowStatus.DRAFT, null, 3, null, Instant.now());
    when(workflows.list(access.userId())).thenReturn(List.of(module, parent));
    when(workflows.saveNewVersion(any(), any())).thenAnswer(i -> new WorkflowDto(parent.id(),
        access.userId(), parent.name(), null, i.getArgument(1), null, null,
        WorkflowOrigin.USER_BUILT, com.jizza.engine.api.enums.WorkflowStatus.DRAFT, null, 4, null,
        Instant.now()));

    var linked = service.linked(access, module.id());
    assertThat(linked).hasSize(1);
    assertThat(linked.get(0).stepLabels()).containsExactly("Book it");
    assertThat(linked.get(0).missingInputs()).containsExactly("seats");
    assertThat(linked.get(0).unknownInputs()).containsExactly("oldInput");
    assertThat(linked.get(0).canUpdate()).isTrue();

    var done = service.updateLinked(access, module.id(), List.of(parent.id()));
    assertThat(done.get(0).updated()).isTrue();
    var graph = org.mockito.ArgumentCaptor.forClass(JsonNode.class);
    verify(workflows).saveNewVersion(org.mockito.ArgumentMatchers.eq(parent.id()), graph.capture());
    JsonNode inputs = graph.getValue().path("nodes").get(1).path("config").path("inputs");
    assertThat(inputs.has("oldInput")).isFalse();
    assertThat(inputs.has("seats")).isTrue();
  }

  // ---- recorder Phase 2 --------------------------------------------------------------------

  private static final String LIST = "{\"strategies\":[{\"by\":\"css\",\"value\":\"li.inv:nth-child(1)\"}]}";

  private void send(UUID recordingId, JsonNode step) {
    service.accept(browser.id(), access.userId(), "browser.recording.step", event(recordingId, step));
  }

  private UUID recordedLoop() {
    var id = started().id();
    send(id, step(0, "browser.open", "Open", "{\"url\":\"https://portal.example.com\"}", false));
    send(id, Json.read("{\"seq\":1,\"action\":\"flow.each\",\"version\":1,"
        + "\"label\":\"Repeat for each \\\"Invoice\\\"\",\"input\":{\"list\":{\"itemCss\":\"li.inv\","
        + "\"element\":" + LIST + "},\"max\":10},\"meta\":{\"list\":{\"title\":\"Invoice\"},"
        + "\"eachId\":\"sneaky\",\"childId\":\"" + UUID.randomUUID() + "\"}}"));
    send(id, Json.read("{\"seq\":2,\"action\":\"browser.clickItem\",\"version\":1,"
        + "\"label\":\"Choose Invoice \\\"INV-1\\\"\",\"input\":{\"element\":" + LIST + ","
        + "\"itemCss\":\"li.inv\",\"item\":\"INV-1\"},\"meta\":{\"list\":{\"title\":\"Invoice\"}}}"));
    send(id, step(3, "browser.getText", "Amount", "{\"element\":" + ELEMENT + "}", false));
    send(id, Json.read("{\"seq\":4,\"action\":\"flow.endEach\",\"version\":1,\"label\":\"End of loop\","
        + "\"input\":{},\"meta\":{}}"));
    service.stop(access, id);
    return id;
  }

  @Test
  void aRecordingWithALoopSavesTheRepeatedStepsFirstAsPartOfIt() {
    WorkflowLibrary lib = mock(WorkflowLibrary.class);
    when(library.getIfAvailable()).thenReturn(lib);
    var id = recordedLoop();
    // Ids naming saved workflows never come from the browser.
    JsonNode each = service.get(access, id).steps().get(1).step();
    assertThat(each.path("action").asText()).isEqualTo("flow.each");
    assertThat(each.path("meta").has("childId")).isFalse();
    assertThat(each.path("meta").has("eachId")).isFalse();

    var result = service.save(access, id, new Recordings.SaveRequest("Invoices", null, null));

    assertThat(savedWorkflows).hasSize(2);
    WorkflowDto child = savedWorkflows.get(0);
    WorkflowDto parent = savedWorkflows.get(1);
    assertThat(child.name()).isEqualTo("Invoices - for each Invoice");
    assertThat(child.origin()).isEqualTo(WorkflowOrigin.RECORDED);
    assertThat(child.status()).isEqualTo(com.jizza.engine.api.enums.WorkflowStatus.DRAFT);
    assertThat(com.jizza.engine.api.workflow.graph.RecordedLoops.isLoopChild(child.graph())).isTrue();
    assertThat(com.jizza.engine.api.workflow.graph.RecordedLoops.children(parent.graph()))
        .containsExactly(savedIds.get(0));
    assertThat(result.workflowId()).isEqualTo(savedIds.get(1));
    // Only the recording goes into the library.
    verify(lib).describe(org.mockito.ArgumentMatchers.eq(access.userId()),
        org.mockito.ArgumentMatchers.eq(savedIds.get(1)), any());
    verify(lib, org.mockito.Mockito.never()).describe(any(),
        org.mockito.ArgumentMatchers.eq(savedIds.get(0)), any());
  }

  @Test
  void anEditedLoopGetsANewVersionOfTheStepsItRepeats() {
    var id = recordedLoop();
    service.save(access, id, new Recordings.SaveRequest("Invoices", null, null));
    WorkflowDto childMade = savedWorkflows.get(0);
    WorkflowDto parentMade = savedWorkflows.get(1);
    var status = com.jizza.engine.api.enums.WorkflowStatus.DRAFT;
    WorkflowDto child = new WorkflowDto(savedIds.get(0), access.userId(), childMade.name(), null,
        childMade.graph(), null, null, WorkflowOrigin.RECORDED, status, null, 1, null, Instant.now());
    WorkflowDto parent = new WorkflowDto(savedIds.get(1), access.userId(), parentMade.name(), null,
        parentMade.graph(), null, null, WorkflowOrigin.RECORDED, status, null, 1, null, Instant.now());
    when(workflows.find(child.id())).thenReturn(Optional.of(child));
    when(workflows.find(parent.id())).thenReturn(Optional.of(parent));
    when(workflows.list(access.userId())).thenReturn(List.of());
    when(devices.handFile(any(), anyString(), anyString(), any())).thenReturn(UUID.randomUUID());
    when(workflows.saveNewVersion(any(), any())).thenAnswer(i -> new WorkflowDto(i.getArgument(0),
        access.userId(), i.getArgument(0).equals(child.id()) ? child.name() : parent.name(), null,
        i.getArgument(1), null, null, WorkflowOrigin.RECORDED, status, null, 2, null, Instant.now()));

    var opened = service.openForEdit(access, parent.id(), browser.id(), Json.obj());
    var actions = service.get(access, opened.id()).steps().stream()
        .map(s -> s.step().path("action").asText()).toList();
    assertThat(actions).containsExactly("browser.open", "flow.each", "browser.clickItem",
        "browser.getText", "flow.endEach", "browser.close");
    service.stop(access, opened.id());
    service.save(access, opened.id(), new Recordings.SaveRequest(null, null, null));

    var order = org.mockito.Mockito.inOrder(workflows);
    order.verify(workflows).saveNewVersion(org.mockito.ArgumentMatchers.eq(child.id()), any());
    order.verify(workflows).saveNewVersion(org.mockito.ArgumentMatchers.eq(parent.id()), any());
    verify(workflows, org.mockito.Mockito.never()).delete(any());
  }

  @Test
  void aConditionOnWhatThePageSaysIsTakenFromTheBrowser() {
    var id = started().id();
    send(id, step(0, "browser.open", "Open", "{\"url\":\"https://portal.example.com\"}", false));
    send(id, Json.read("{\"seq\":1,\"action\":\"flow.if\",\"version\":1,\"label\":\"Only if the "
        + "page address has \\\"/results\\\"\",\"input\":{\"when\":\"check\",\"timeoutMs\":3000,"
        + "\"check\":{\"check\":\"url\",\"text\":\"/results\"}},\"meta\":{}}"));
    send(id, Json.read("{\"seq\":2,\"action\":\"flow.if\",\"version\":1,\"label\":\"Only if\","
        + "\"input\":{\"when\":\"check\",\"check\":{\"check\":\"text\",\"text\":\"x\"}},\"meta\":{}}"));
    send(id, step(3, "browser.click", "Book", "{\"element\":" + ELEMENT + "}", false));
    send(id, Json.read("{\"seq\":4,\"action\":\"flow.endIf\",\"version\":1,\"label\":\"End\",\"input\":{},\"meta\":{}}"));
    service.stop(access, id);

    var steps = service.get(access, id).steps();
    // A text check with no element to read is not a condition.
    assertThat(steps.stream().map(s -> s.step().path("action").asText()).toList())
        .containsExactly("browser.open", "flow.if", "browser.click", "flow.endIf");
    // Review can change it to a number check, and back.
    var edited = service.edit(access, id, List.of(new Recordings.EditOp("update", 1, null, null,
        null, null, null, null, Json.obj().set("check", Json.read("{\"check\":\"number\","
            + "\"compare\":\"gt\",\"number\":10,\"element\":" + ELEMENT + "}")))));
    assertThat(edited.steps().get(1).step().path("input").path("check").path("compare").asText())
        .isEqualTo("gt");
    assertThatThrownBy(() -> service.edit(access, id, List.of(new Recordings.EditOp("update", 1,
        null, null, null, null, null, null, Json.obj().set("check",
            Json.read("{\"check\":\"number\",\"number\":10,\"element\":" + ELEMENT + "}"))))))
        .isInstanceOf(ValidationException.class).hasMessageContaining("how to compare");
    service.edit(access, id, List.of(new Recordings.EditOp("update", 1, null, null, null, null,
        null, null, Json.obj().put("when", "shown").set("element", Json.read(ELEMENT)))));
    assertThat(service.get(access, id).steps().get(1).step().path("input").path("when").asText())
        .isEqualTo("shown");

    service.save(access, id, new Recordings.SaveRequest("Book", null, null));
    assertThat(savedWorkflows.get(0).graph().toString()).contains("browser.exists");
  }

  @Test
  void aNoteIsSetFromTheSidePanelOrReviewAndClearedWithNothing() {
    var id = started().id();
    send(id, step(0, "browser.click", "Book", "{\"element\":" + ELEMENT + "}", false));
    service.accept(browser.id(), access.userId(), "browser.recording.edit", Json.obj()
        .put("recordingId", id.toString()).put("op", "note").put("seq", 0)
        .put("note", "The site asks twice"));
    assertThat(service.get(access, id).steps().get(0).step().path("meta").path("note").asText())
        .isEqualTo("The site asks twice");
    service.stop(access, id);

    service.edit(access, id, List.of(new Recordings.EditOp("note", 0, null, null, null, null,
        null, null, null, "Because the site asks")));
    assertThat(service.get(access, id).steps().get(0).step().path("meta").path("note").asText())
        .isEqualTo("Because the site asks");
    assertThatThrownBy(() -> service.edit(access, id, List.of(new Recordings.EditOp("note", 0,
        null, null, null, null, null, null, null, "x".repeat(501)))))
        .isInstanceOf(ValidationException.class);
    service.edit(access, id, List.of(new Recordings.EditOp("note", 0, null, null, null, null,
        null, null, null, "")));
    assertThat(service.get(access, id).steps().get(0).step().path("meta").has("note")).isFalse();
  }

  @Test
  void aNamedValueIsCheckedRenamedAndUsedByALaterStep() {
    var id = started().id();
    send(id, step(0, "browser.getText", "Fare", "{\"element\":" + ELEMENT + "}", false));
    send(id, step(1, "browser.getText", "Tax", "{\"element\":" + ELEMENT + "}", false));
    send(id, step(2, "browser.setText", "Amount", "{\"element\":" + ELEMENT + ",\"text\":\"12\"}", false));
    service.stop(access, id);

    java.util.function.Function<JsonNode, Recordings.EditOp> name = patch ->
        new Recordings.EditOp("update", 0, null, null, null, null, null, null, patch);
    assertThatThrownBy(() -> service.edit(access, id, List.of(name.apply(Json.obj().put("variable", "9x")))))
        .isInstanceOf(ValidationException.class).hasMessageContaining("letters");
    service.edit(access, id, List.of(name.apply(Json.obj().put("variable", "fare"))));
    assertThatThrownBy(() -> service.edit(access, id, List.of(new Recordings.EditOp("update", 1,
        null, null, null, null, null, null, Json.obj().put("variable", "fare")))))
        .isInstanceOf(ValidationException.class).hasMessageContaining("already");
    assertThatThrownBy(() -> service.edit(access, id, List.of(new Recordings.EditOp("update", 2,
        null, null, null, null, null, null, Json.obj().put("variable", "amount")))))
        .isInstanceOf(ValidationException.class).hasMessageContaining("reads text");

    // The amount typed is the fare read earlier; a value read later can't be used.
    var fromFare = new Recordings.Input(null, null, null, null, null, null, null, null, null, null,
        null, null, null, null, Json.obj().put("variable", "fare").put("key", "text"));
    service.edit(access, id, List.of(new Recordings.EditOp("map", 2, null, null, "text", fromFare,
        null, null)));
    assertThat(service.get(access, id).steps().get(2).step().path("mappings").path("text")
        .path("from").path("variable").asText()).isEqualTo("fare");
    assertThatThrownBy(() -> service.edit(access, id, List.of(new Recordings.EditOp("map", 0,
        null, null, "text", fromFare, null, null))))
        .isInstanceOf(ValidationException.class);

    // Renamed, the step using it follows; in use, it can't be taken away.
    service.edit(access, id, List.of(name.apply(Json.obj().put("variable", "price"))));
    assertThat(service.get(access, id).steps().get(2).step().path("mappings").path("text")
        .path("from").path("variable").asText()).isEqualTo("price");
    assertThatThrownBy(() -> service.edit(access, id, List.of(name.apply(Json.obj().put("variable", "")))))
        .isInstanceOf(ValidationException.class).hasMessageContaining("used by a later step");

    service.save(access, id, new Recordings.SaveRequest("Pay", null, null));
    String graph = savedWorkflows.get(0).graph().toString();
    assertThat(graph).contains("{{ nodes.price.text }}").contains("\"id\":\"price\"");
  }

  @Test
  void aStepTooLargeToSendIsKeptTurnedOffAndCantBeTurnedOn() {
    var id = started().id();
    send(id, Json.read("{\"seq\":0,\"action\":\"browser.fillForm\",\"version\":1,\"label\":\"Fill "
        + "Booking\",\"input\":{\"fields\":[]},\"meta\":{\"tooLarge\":true,\"variable\":\"x\"}}"));
    service.stop(access, id);
    JsonNode kept = service.get(access, id).steps().get(0).step();
    assertThat(kept.path("disabled").asBoolean()).isTrue();
    assertThat(kept.path("input")).isEmpty();
    assertThat(kept.path("meta").has("variable")).isFalse();
    assertThatThrownBy(() -> service.edit(access, id, List.of(new Recordings.EditOp("update", 0,
        null, null, null, null, null, null, Json.obj().put("disabled", false)))))
        .isInstanceOf(ValidationException.class).hasMessageContaining("Record it again");
    // It can be deleted like any step.
    service.edit(access, id, List.of(new Recordings.EditOp("delete", 0, null, null, null, null,
        null, null)));
    assertThat(service.get(access, id).steps().get(0).deleted()).isTrue();
  }
}
