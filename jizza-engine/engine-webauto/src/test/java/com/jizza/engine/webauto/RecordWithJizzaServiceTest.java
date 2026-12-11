package com.jizza.engine.webauto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.llm.CostAccountant;
import com.jizza.engine.api.llm.LlmClient;
import com.jizza.engine.api.llm.LlmResponse;
import com.jizza.engine.api.llm.Msg;
import com.jizza.engine.api.storage.StorageProvider;
import com.jizza.engine.persistence.entity.DeviceFileEntity;
import com.jizza.engine.persistence.entity.WebRecordingMediaEntity;
import com.jizza.engine.persistence.entity.WebRecordingSuggestionEntity;
import com.jizza.engine.persistence.repository.DeviceFileRepository;
import com.jizza.engine.persistence.repository.WebRecordingMediaRepository;
import com.jizza.engine.persistence.repository.WebRecordingSuggestionRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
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

class RecordWithJizzaServiceTest {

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
  private EncryptionService encryption;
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

    encryption = new EncryptionService() {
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
    jizzaSetUp(recordings);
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


  // ---- Record with Jizza -------------------------------------------------------------------

  private final Map<UUID, WebRecordingMediaEntity> mediaRows = new HashMap<>();
  private final Map<UUID, WebRecordingSuggestionEntity> suggestionRows = new HashMap<>();
  private final Map<UUID, DeviceFileEntity> fileRows = new HashMap<>();
  private final List<String> deletedRefs = new ArrayList<>();
  private final List<List<Msg>> modelCalls = new ArrayList<>();
  private final List<com.jizza.engine.api.device.DeviceCommandRequest> sent = new ArrayList<>();
  private AuditLog audit;
  private RecordWithJizzaService jizza;
  private String answer;

  @SuppressWarnings("unchecked")
  private void jizzaSetUp(WebRecordingRepository recordings) {
    when(commands.submit(any())).thenAnswer(i -> {
      sent.add(i.getArgument(0));
      return command(DeviceCommandStatus.DISPATCHED);
    });
    WebRecordingMediaRepository media = mock(WebRecordingMediaRepository.class);
    when(media.save(any())).thenAnswer(i -> {
      WebRecordingMediaEntity m = i.getArgument(0);
      mediaRows.put(m.getRecordingId(), m);
      return m;
    });
    when(media.findById(any())).thenAnswer(i -> Optional.ofNullable(mediaRows.get(i.<UUID>getArgument(0))));
    when(media.lockById(any())).thenAnswer(i -> Optional.ofNullable(mediaRows.get(i.<UUID>getArgument(0))));
    when(media.findByOwnerId(any())).thenAnswer(i -> List.copyOf(mediaRows.values()));
    when(media.findByStatusNotInAndExpiresAtBefore(any(), any())).thenAnswer(i -> mediaRows.values().stream()
        .filter(m -> !((java.util.Collection<String>) i.getArgument(0)).contains(m.getStatus()))
        .filter(m -> m.getExpiresAt().isBefore(i.getArgument(1))).toList());
    WebRecordingSuggestionRepository suggestions = mock(WebRecordingSuggestionRepository.class);
    when(suggestions.save(any())).thenAnswer(i -> {
      WebRecordingSuggestionEntity s = i.getArgument(0);
      suggestionRows.put(s.getId(), s);
      return s;
    });
    when(suggestions.findById(any())).thenAnswer(i -> Optional.ofNullable(suggestionRows.get(i.<UUID>getArgument(0))));
    when(suggestions.findByRecordingIdOrderByIdxAsc(any())).thenAnswer(i -> suggestionRows.values().stream()
        .filter(s -> s.getRecordingId().equals(i.getArgument(0)))
        .sorted(Comparator.comparingInt(WebRecordingSuggestionEntity::getIdx)).toList());
    when(suggestions.findByDraftId(any())).thenAnswer(i -> suggestionRows.values().stream()
        .filter(s -> i.getArgument(0).equals(s.getDraftId())).findFirst());
    DeviceFileRepository files = mock(DeviceFileRepository.class);
    when(files.findByCommandIdOrderByCreatedAtAsc(commandId)).thenAnswer(i -> List.copyOf(fileRows.values()));
    when(files.findById(any())).thenAnswer(i -> Optional.ofNullable(fileRows.get(i.<UUID>getArgument(0))));
    org.mockito.Mockito.doAnswer(i -> fileRows.remove(i.<DeviceFileEntity>getArgument(0).getId()))
        .when(files).delete(any());
    StorageProvider storage = mock(StorageProvider.class);
    when(storage.get(anyString())).thenAnswer(i -> encryption.encrypt(new byte[] {(byte) 0xFF, (byte) 0xD8, 1}));
    org.mockito.Mockito.doAnswer(i -> deletedRefs.add(i.getArgument(0))).when(storage).delete(anyString());

    LlmClient client = new LlmClient() {
      public LlmResponse complete(String model, List<Msg> messages, List<com.jizza.engine.api.tool.ToolSpec> tools) {
        modelCalls.add(messages);
        return new LlmResponse(answer, List.of(), "end_turn", 1000, 200, model, 0, 0, List.of());
      }
      public String modelFor(com.jizza.engine.api.enums.ModelTier tier) { return "claude-sonnet-5-5"; }
    };
    CostAccountant costs = mock(CostAccountant.class);
    when(costs.withinBudget(any())).thenReturn(true);
    when(costs.costOf(any(), any(), any())).thenReturn(0.2);
    audit = mock(AuditLog.class);
    PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
    when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

    ObjectProvider<RecordingService> recorder = mock(ObjectProvider.class);
    when(recorder.getIfAvailable()).thenReturn(service);
    ObjectProvider<LlmClient> llm = mock(ObjectProvider.class);
    when(llm.getIfAvailable()).thenReturn(client);
    ObjectProvider<CostAccountant> costProvider = mock(ObjectProvider.class);
    when(costProvider.getIfAvailable()).thenReturn(costs);
    ObjectProvider<AuditLog> auditProvider = mock(ObjectProvider.class);
    when(auditProvider.getIfAvailable()).thenReturn(audit);
    jizza = new RecordWithJizzaService(true, 15, 157286400L, java.time.Duration.ofDays(7),
        com.jizza.engine.api.enums.ModelTier.STANDARD, 1.5, recordings, media, suggestions, files,
        storage, encryption, recorder, llm, costProvider, auditProvider, tx);
    jizza.runInBackgroundWith(Runnable::run);
    ObjectProvider<RecordWithJizzaService> jp = mock(ObjectProvider.class);
    when(jp.getIfAvailable()).thenReturn(jizza);
    service.setJizza(jp);
  }

  private DeviceFileEntity file(String type, long size) {
    DeviceFileEntity f = new DeviceFileEntity();
    f.setId(UUID.randomUUID());
    f.setDeviceId(browser.id());
    f.setCommandId(commandId);
    f.setName("x");
    f.setContentType(type);
    f.setSize(size);
    f.setStorageRef("ref-" + f.getId());
    fileRows.put(f.getId(), f);
    return f;
  }

  private void deviceEvent(String name, JsonNode data) {
    service.accept(browser.id(), access.userId(), "browser.recording." + name, data);
  }

  private JsonNode stepEvent(UUID id, String json) {
    var data = Json.obj().put("recordingId", id.toString());
    data.set("step", Json.read(json));
    return data;
  }

  private Recordings.Recording recorded() {
    Recordings.Recording r = service.start(access, browser.id(), "https://claims.example/login",
        "Claims", true);
    deviceEvent("step", stepEvent(r.id(), "{\"seq\":0,\"action\":\"browser.click\",\"version\":2,"
        + "\"label\":\"Click New claim\",\"input\":{\"element\":{\"strategies\":[{\"by\":\"text\",\"value\":\"New claim\"}]}},"
        + "\"meta\":{\"url\":\"https://claims.example/home\",\"videoMs\":31000}}"));
    deviceEvent("step", stepEvent(r.id(), "{\"seq\":1,\"action\":\"browser.setText\",\"version\":1,"
        + "\"label\":\"Type into Amount\",\"input\":{\"element\":{\"strategies\":[{\"by\":\"label\",\"value\":\"Amount\"}]},\"text\":\"2345\"},"
        + "\"meta\":{\"url\":\"https://claims.example/new\",\"videoMs\":44000}}"));
    deviceEvent("stopped", Json.obj().put("recordingId", r.id().toString()));
    return r;
  }

  private JsonNode media(UUID id, DeviceFileEntity video, DeviceFileEntity picture) {
    var data = Json.obj().put("recordingId", id.toString()).put("video", true).put("durationMs", 60000);
    data.putArray("segments").addObject().put("fileId", video.getId().toString()).put("idx", 0)
        .put("startMs", 0).put("endMs", 60000);
    data.putArray("frames").addObject().put("fileId", picture.getId().toString()).put("seq", 1)
        .put("kind", "before").put("videoMs", 43700);
    data.putArray("hidden").addObject().put("page", "https://claims.example/new?x=1").put("x", 0.1)
        .put("y", 0.2).put("w", 0.3).put("h", 0.1);
    return data;
  }

  @Test
  void startingAsksTheBrowserForAVideoAndKeepsTheCommandLongEnoughToSendIt() {
    Recordings.Recording r = service.start(access, browser.id(), "https://claims.example", "Claims", true);
    var request = sent.get(sent.size() - 1);
    assertThat(request.input().path("jizza").path("video").asBoolean()).isTrue();
    assertThat(request.input().path("maxMinutes").asInt()).isEqualTo(15);
    assertThat(request.timeout()).isEqualTo(java.time.Duration.ofMinutes(31));
    assertThat(mediaRows.get(r.id()).getStatus()).isEqualTo("waiting");
    assertThat(service.get(access, r.id()).jizza()).isEqualTo("waiting");
    assertThat(service.get(access, r.id()).source()).isEqualTo("jizza");
  }

  @Test
  void turnedOffItIsRefusedAndRequestsFromTheSidePanelAreIgnored() {
    RecordWithJizzaService off = new RecordWithJizzaService(false, 15, 1, java.time.Duration.ofDays(7),
        com.jizza.engine.api.enums.ModelTier.STANDARD, 1.5, null, null, null, null, null, null,
        null, null, null, null, mock(PlatformTransactionManager.class));
    @SuppressWarnings("unchecked")
    ObjectProvider<RecordWithJizzaService> jp = mock(ObjectProvider.class);
    when(jp.getIfAvailable()).thenReturn(off);
    service.setJizza(jp);
    assertThatThrownBy(() -> service.start(access, browser.id(), "https://claims.example", "C", true))
        .isInstanceOf(ValidationException.class).hasMessageContaining("turned off");
    deviceEvent("requested", Json.obj().put("url", "https://claims.example"));
    assertThat(recordingRows).isEmpty();
  }

  @Test
  void theSidePanelCanAskForOne() {
    deviceEvent("requested", Json.obj().put("url", "https://claims.example/home").put("title", "Claims"));
    assertThat(recordingRows.values()).singleElement().satisfies(r -> {
      assertThat(r.getSource()).isEqualTo("jizza");
      assertThat(r.getName()).startsWith("claims.example, ");
    });
  }

  @Test
  void filesThatAreNotTheRecordingsOwnAreRefused() {
    Recordings.Recording r = recorded();
    DeviceFileEntity video = file("video/webm", 1000);
    DeviceFileEntity stranger = file("image/jpeg", 10);
    stranger.setDeviceId(UUID.randomUUID());
    deviceEvent("media", media(r.id(), video, stranger));
    assertThat(mediaRows.get(r.id()).getStatus()).isEqualTo("failed");
    assertThat(mediaRows.get(r.id()).getErrorKind()).isEqualTo("media");
    assertThat(modelCalls).isEmpty();
  }

  @Test
  void aPagePreviewFromAnotherDeviceIsNeverServed() {
    answer = "{\"workflows\":[]}";
    Recordings.Recording r = service.start(access, browser.id(), "https://claims.example/login",
        "Claims", true);
    DeviceFileEntity victims = file("image/jpeg", 10);
    victims.setDeviceId(UUID.randomUUID());
    victims.setCommandId(UUID.randomUUID());
    DeviceFileEntity ownPreview = file("image/jpeg", 10);
    deviceEvent("step", stepEvent(r.id(), "{\"seq\":0,\"action\":\"browser.click\",\"version\":2,"
        + "\"label\":\"Click\",\"input\":{\"element\":{\"strategies\":[{\"by\":\"text\",\"value\":\"Go\"}]}},"
        + "\"meta\":{\"url\":\"https://claims.example/home\",\"pagePreview\":\"" + victims.getId() + "\"}}"));
    deviceEvent("step", stepEvent(r.id(), "{\"seq\":1,\"action\":\"browser.click\",\"version\":2,"
        + "\"label\":\"Click\",\"input\":{\"element\":{\"strategies\":[{\"by\":\"text\",\"value\":\"Next\"}]}},"
        + "\"meta\":{\"url\":\"https://claims.example/next\",\"pagePreview\":\"" + ownPreview.getId() + "\"}}"));
    deviceEvent("stopped", Json.obj().put("recordingId", r.id().toString()));
    DeviceFileEntity video = file("video/webm", 1000);
    DeviceFileEntity picture = file("image/jpeg", 10);
    deviceEvent("media", media(r.id(), video, picture));

    List<String> frameFiles = new ArrayList<>();
    mediaRows.get(r.id()).getFrames().forEach(f -> frameFiles.add(f.path("fileId").asText()));
    assertThat(frameFiles).doesNotContain(victims.getId().toString())
        .contains(ownPreview.getId().toString(), picture.getId().toString());

    // Even a frame already stored with someone else's file is not served.
    ((com.fasterxml.jackson.databind.node.ArrayNode) mediaRows.get(r.id()).getFrames()).addObject()
        .put("idx", 99).put("fileId", victims.getId().toString()).put("seq", 0).put("kind", "after")
        .put("own", false);
    assertThatThrownBy(() -> jizza.frame(access, r.id(), 99)).isInstanceOf(NotFoundException.class);
    assertThat(jizza.frame(access, r.id(), 0)).isNotEmpty();
  }

  @Test
  void stepsOnlySendsNoVideoAndAsksNoAi() {
    Recordings.Recording r = recorded();
    deviceEvent("media", Json.obj().put("recordingId", r.id().toString()).put("video", false)
        .put("reason", "steps-only"));
    assertThat(mediaRows.get(r.id()).getStatus()).isEqualTo("steps_only");
    assertThat(service.get(access, r.id()).status()).isEqualTo("review");
    assertThat(modelCalls).isEmpty();
  }

  @Test
  void aVideoHeldTheWholeTimeIsStepsOnly() {
    Recordings.Recording r = recorded();
    var data = Json.obj().put("recordingId", r.id().toString()).put("video", true);
    data.putArray("segments");
    deviceEvent("media", data);
    assertThat(mediaRows.get(r.id()).getStatus()).isEqualTo("steps_only");
    assertThat(modelCalls).isEmpty();
  }

  @Test
  void discardingBeforeSendingDiscardsTheRecording() {
    Recordings.Recording r = recorded();
    deviceEvent("media", Json.obj().put("recordingId", r.id().toString()).put("video", false)
        .put("reason", "discarded"));
    assertThat(recordingRows.get(r.id()).getStatus()).isEqualTo("discarded");
  }

  @Test
  void fromVideoToAnApprovedWorkflowThatTheAiNeverTouchesAgain() {
    answer = """
        Here you go: {"workflows":[{"name":"Submit a travel claim","purpose":"Files a claim",
          "steps":[
            {"kind":"recorded","events":[0],"label":"Open a new claim","does":"d","why":"w"},
            {"kind":"recorded","events":[1],"label":"Type the amount",
             "values":{"text":{"input":"amount","type":"number","label":"Amount"}}},
            {"kind":"added","action":"browser.assert","version":1,"input":{"check":"url","text":"/done"},
             "label":"Check the claim went in"},
            {"kind":"unmapped","events":[1],"what":"rotated the receipt"}]}],
          "leftOut":[{"events":[0],"what":"Looked around"}]}""";
    Recordings.Recording r = recorded();
    DeviceFileEntity video = file("video/webm", 5_000_000);
    DeviceFileEntity picture = file("image/jpeg", 40_000);
    deviceEvent("media", media(r.id(), video, picture));

    WebRecordingMediaEntity row = mediaRows.get(r.id());
    assertThat(row.getStatus()).isEqualTo("ready");
    assertThat(row.getVideoBytes()).isEqualTo(5_000_000);
    assertThat(row.getHidden().get(0).path("page").asText()).isEqualTo("https://claims.example/new");
    assertThat(modelCalls).hasSize(1);
    Msg asked = modelCalls.get(0).get(1);
    assertThat(asked.images()).hasSize(1);
    assertThat(asked.images().get(0).label()).contains("step #1");
    assertThat(asked.text()).contains("#1 t=0:44").contains("text=\"2345\"");

    var media = jizza.media(access, r.id());
    assertThat(media.suggestions()).singleElement().satisfies(s -> {
      assertThat(s.name()).isEqualTo("Submit a travel claim");
      assertThat(s.unmappedCount()).isEqualTo(1);
      assertThat(s.addedCount()).isEqualTo(1);
      assertThat(s.inputs()).containsExactly("amount (number)");
    });
    assertThat(media.leftOut()).singleElement().satisfies(l -> assertThat(l.what()).isEqualTo("Looked around"));
    verify(audit).record(any(), any(), any(), org.mockito.ArgumentMatchers.eq("webauto.jizza.suggested"),
        anyString(), any());

    UUID draft = media.suggestions().get(0).draftId();
    Recordings.Recording d = service.get(access, draft);
    assertThat(d.source()).isEqualTo("jizza-suggestion");
    assertThat(d.status()).isEqualTo("review");
    assertThat(d.steps()).hasSize(4);
    assertThat(d.deviceId()).isEqualTo(browser.id());

    assertThatThrownBy(() -> service.save(access, draft, new Recordings.SaveRequest(null, null, null, null)))
        .isInstanceOf(ValidationException.class).hasMessageContaining("Leave out");
    assertThatThrownBy(() -> service.edit(access, draft, List.of(op("accept", 3))))
        .isInstanceOf(ValidationException.class).hasMessageContaining("Leave it out");
    service.edit(access, draft, List.of(op("delete", 3), op("accept", 0), op("accept", 2)));
    assertThatThrownBy(() -> service.save(access, draft, new Recordings.SaveRequest(null, null, null, null)))
        .isInstanceOf(ValidationException.class).hasMessageContaining("1 step is not reviewed");
    service.edit(access, draft, List.of(new Recordings.EditOp("relabel", 1, null, "Type the claim amount",
        null, null, null, null)));
    assertThat(service.get(access, draft).steps().get(1).step().path("meta").path("review").asText())
        .isEqualTo("edited");

    var saved = service.save(access, draft, new Recordings.SaveRequest(null, null, null, null));
    assertThat(saved.workflowId()).isNotNull();
    // The saved workflow is an ordinary recorded one: compiled steps, no model anywhere in it.
    WorkflowDto workflow = savedWorkflows.get(savedWorkflows.size() - 1);
    assertThat(workflow.origin()).isEqualTo(WorkflowOrigin.RECORDED);
    assertThat(workflow.graph().toString()).contains("browser.setText").doesNotContain("LLM")
        .doesNotContain("\"AGENT\"");
    org.mockito.ArgumentCaptor<JsonNode> detail = org.mockito.ArgumentCaptor.forClass(JsonNode.class);
    verify(audit).record(any(), any(), any(), org.mockito.ArgumentMatchers.eq("webauto.jizza.approved"),
        anyString(), detail.capture());
    assertThat(detail.getValue().path("accepted").asInt()).isEqualTo(2);
    assertThat(detail.getValue().path("edited").asInt()).isEqualTo(1);
    assertThat(detail.getValue().path("removed").asInt()).isEqualTo(1);
    assertThat(detail.getValue().toString()).doesNotContain("2345");
    // Every suggestion is decided, so the video and the before-picture are gone.
    assertThat(mediaRows.get(r.id()).getStatus()).isEqualTo("deleted");
    assertThat(deletedRefs).containsExactlyInAnyOrder(video.getStorageRef(), picture.getStorageRef());
    assertThat(suggestionRows.values()).singleElement()
        .satisfies(s -> assertThat(s.getStatus()).isEqualTo("approved"));
  }

  @Test
  void anAnswerThatCanNotBeReadFailsAfterOneRetryAndCanBeAskedAgain() {
    answer = "Sorry, I can't.";
    Recordings.Recording r = recorded();
    deviceEvent("media", media(r.id(), file("video/webm", 10), file("image/jpeg", 10)));
    assertThat(modelCalls).hasSize(2);
    assertThat(mediaRows.get(r.id()).getStatus()).isEqualTo("failed");
    assertThat(jizza.media(access, r.id()).errorMessage()).contains("didn't pass Jizza's checks");
    answer = "{\"workflows\":[],\"leftOut\":[]}";
    jizza.analyse(access, r.id());
    assertThat(mediaRows.get(r.id()).getStatus()).isEqualTo("empty");
  }

  @Test
  void dismissingTheLastSuggestionDeletesTheFilesAndOldFilesAreSweptAway() {
    answer = "{\"workflows\":[{\"name\":\"A\",\"steps\":[{\"kind\":\"recorded\",\"events\":[0]}]}]}";
    Recordings.Recording r = recorded();
    deviceEvent("media", media(r.id(), file("video/webm", 10), file("image/jpeg", 10)));
    var s = jizza.media(access, r.id()).suggestions().get(0);
    jizza.dismiss(access, r.id(), s.id());
    assertThat(recordingRows.get(s.draftId()).getStatus()).isEqualTo("discarded");
    assertThat(mediaRows.get(r.id()).getStatus()).isEqualTo("deleted");

    Recordings.Recording other = recorded();
    DeviceFileEntity stranger = file("image/jpeg", 10);
    stranger.setDeviceId(UUID.randomUUID());
    deviceEvent("media", media(other.id(), file("video/webm", 10), stranger));
    WebRecordingMediaEntity row = mediaRows.get(other.id());
    assertThat(row.getStatus()).isEqualTo("failed");
    row.setExpiresAt(Instant.now().minusSeconds(1));
    jizza.sweep(Instant.now());
    assertThat(row.getStatus()).isEqualTo("deleted");
  }

  @Test
  void mergeOnlyJoinsStepsOneActionCanDo() {
    answer = """
        {"workflows":[{"name":"A","steps":[
          {"kind":"recorded","events":[0]},{"kind":"recorded","events":[1]}]}]}""";
    Recordings.Recording r = recorded();
    deviceEvent("media", media(r.id(), file("video/webm", 10), file("image/jpeg", 10)));
    UUID draft = jizza.media(access, r.id()).suggestions().get(0).draftId();
    assertThatThrownBy(() -> service.edit(access, draft, List.of(op("merge", 0))))
        .isInstanceOf(ValidationException.class).hasMessageContaining("can't be merged");
  }

  private static Recordings.EditOp op(String op, int seq) {
    return new Recordings.EditOp(op, seq, null, null, null, null, null, null);
  }
}
