package com.jizza.engine.webauto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.autonomy.AutonomyGate;
import com.jizza.engine.api.crypto.EncryptionService;
import com.jizza.engine.api.device.DeviceActionCatalog;
import com.jizza.engine.api.device.DeviceActionSpec;
import com.jizza.engine.api.device.DeviceCommandDto;
import com.jizza.engine.api.device.DeviceCommandRequest;
import com.jizza.engine.api.device.DeviceCommands;
import com.jizza.engine.api.device.DeviceDto;
import com.jizza.engine.api.device.DeviceTarget;
import com.jizza.engine.api.device.Devices;
import com.jizza.engine.api.dto.WorkflowDto;
import com.jizza.engine.api.enums.WorkflowOrigin;
import com.jizza.engine.api.enums.WorkflowStatus;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.realtime.RealtimeGateway;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.webauto.RecordingIntake;
import com.jizza.engine.api.webauto.Recordings;
import com.jizza.engine.api.workflow.WorkflowRegistry;
import com.jizza.engine.api.workflow.library.ReuseProfile;
import com.jizza.engine.api.workflow.library.WorkflowIntents;
import com.jizza.engine.api.workflow.library.WorkflowLibrary;
import com.jizza.engine.persistence.entity.WebRecordingEntity;
import com.jizza.engine.persistence.entity.WebRecordingStepEntity;
import com.jizza.engine.persistence.repository.WebRecordingRepository;
import com.jizza.engine.persistence.repository.WebRecordingStepRepository;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps what a person does in their own browser while they record it, lets them review it, and
 * saves it as an ordinary workflow module.
 *
 * <p>Recordings come from a browser ({@code browser.recording.*}, started here) or from Windows apps
 * ({@code desktop.recording.*}, started on the PC with a hotkey, which this then follows with a
 * {@code ui.record} command so the person can stop it here too). Both are reviewed and saved the
 * same way.
 *
 * <p>Events arrive from a device and are trusted only when they come from the device the recording
 * was started on, for its owner, while it is still recording. Typed values can be sensitive, so
 * every step is encrypted at rest, a step marked sensitive never keeps a value, and nothing in
 * here logs step contents.
 */
@Service
public class RecordingService implements Recordings, RecordingIntake {

  private static final Logger log = LoggerFactory.getLogger(RecordingService.class);

  static final String TOPIC = "web-recordings";
  static final String STATUS_RECORDING = "recording";
  static final String STATUS_REVIEW = "review";
  static final String STATUS_SAVED = "saved";
  static final String STATUS_DISCARDED = "discarded";
  static final String STATUS_FAILED = "failed";

  private static final String RECORD_ACTION = "browser.record";
  static final String DESKTOP_RECORD_ACTION = "ui.record";
  static final String KIND_WEB = "web";
  static final String KIND_DESKTOP = "desktop";
  static final String WEB_EVENTS = "browser.recording.";
  static final String DESKTOP_EVENTS = "desktop.recording.";
  private static final int MAX_STEPS = 500;
  private static final int MAX_STEP_CHARS = 32 * 1024;
  private static final int MAX_SITES = 20;
  private static final Duration EVENT_GRACE = Duration.ofSeconds(3);
  private static final Duration RECORD_TIMEOUT = Duration.ofMinutes(31);
  private static final Set<String> TYPES =
      Set.of("text", "number", "boolean", "date", "datetime", "list", "map", "file", "any");
  private static final Set<String> VALUE_FIELDS = Set.of("text", "value", "password", "secret",
      "promptText");
  private static final Set<String> CHECKS = Set.of("browser.exists", "browser.getText",
      StepCompiler.ASSERT);
  private static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");

  private final WebRecordingRepository recordings;
  private final WebRecordingStepRepository steps;
  private final Devices devices;
  private final DeviceCommands commands;
  private final DeviceActionCatalog catalog;
  private final EncryptionService encryption;
  private final WorkflowRegistry workflows;
  private final ObjectProvider<WorkflowLibrary> library;
  private final ObjectProvider<RealtimeGateway> realtime;
  private final WebGuardrails guardrails;
  private ObjectProvider<WorkflowIntents> intents;
  private ObjectProvider<RecordWithJizzaService> jizza;

  /** Record with Jizza (video, AI suggestions); optional for isolated tests. */
  @org.springframework.beans.factory.annotation.Autowired(required = false)
  void setJizza(ObjectProvider<RecordWithJizzaService> jizza) {
    this.jizza = jizza;
  }

  private RecordWithJizzaService jizza() {
    return jizza == null ? null : jizza.getIfAvailable();
  }

  /** Suggests how the person would ask for a saved recording; optional for isolated tests. */
  @org.springframework.beans.factory.annotation.Autowired(required = false)
  void setIntents(ObjectProvider<WorkflowIntents> intents) {
    this.intents = intents;
  }

  public RecordingService(WebRecordingRepository recordings, WebRecordingStepRepository steps,
                          Devices devices, DeviceCommands commands, DeviceActionCatalog catalog,
                          EncryptionService encryption, WorkflowRegistry workflows,
                          ObjectProvider<WorkflowLibrary> library,
                          ObjectProvider<RealtimeGateway> realtime, AgentDirectory agents,
                          AutonomyGate autonomy) {
    this.recordings = recordings;
    this.steps = steps;
    this.devices = devices;
    this.commands = commands;
    this.catalog = catalog;
    this.encryption = encryption;
    this.workflows = workflows;
    this.library = library;
    this.realtime = realtime;
    this.guardrails = new WebGuardrails(agents, autonomy);
  }

  // ---- person's side -----------------------------------------------------------------------

  @Override
  @Transactional
  public Recording start(Access access, UUID deviceId, String url, String name) {
    return start(access, deviceId, url, name, false);
  }

  @Override
  @Transactional
  public Recording start(Access access, UUID deviceId, String url, String name, boolean withJizza) {
    RecordWithJizzaService rwj = withJizza ? jizza() : null;
    if (withJizza && (rwj == null || !rwj.enabled())) {
      throw new ValidationException("Record with Jizza is turned off on this Jizza");
    }
    DeviceDto device = devices.list(access.workspaceId(), access.userId()).stream()
        .filter(candidate -> candidate.id().equals(deviceId))
        .findFirst()
        .orElseThrow(() -> new NotFoundException("Browser", deviceId));
    String cleanUrl = webUrl(url);
    String cleanName = name == null ? "" : name.strip();
    if (cleanName.isEmpty() || cleanName.length() > 120) {
      throw new ValidationException("Give the recording a name of up to 120 characters");
    }
    DeviceActionSpec spec = catalog.resolve(RECORD_ACTION, 0)
        .filter(candidate -> "browser".equals(candidate.capability()))
        .orElseThrow(() -> new ValidationException("Recording is not available"));
    if (!device.declares(spec.action())) {
      throw new ValidationException(device.name() + " cannot record");
    }
    boolean busy = recordings.findByOwnerIdAndStatusInOrderByUpdatedAtDesc(
        access.userId(), List.of(STATUS_RECORDING)).stream()
        .anyMatch(r -> deviceId.equals(r.getDeviceId()));
    if (busy) throw new ConflictException(device.name() + " is already recording");

    WebRecordingEntity recording = new WebRecordingEntity();
    recording.setId(UUID.randomUUID());
    recording.setOwnerId(access.userId());
    recording.setWorkspaceId(access.workspaceId());
    recording.setDeviceId(deviceId);
    recording.setName(cleanName);
    recording.setStartUrl(cleanUrl);
    recording.setStatus(STATUS_RECORDING);
    recording.setSites(new String[] {host(cleanUrl)});
    recording.setStartedAt(Instant.now());
    recording.setUpdatedAt(Instant.now());
    if (rwj != null) recording.setSource(RecordWithJizzaService.SOURCE);
    recordings.saveAndFlush(recording);

    ObjectNode input = Json.obj().put("recordingId", recording.getId().toString())
        .put("url", cleanUrl).put("maxMinutes", 30);
    Duration timeout = RECORD_TIMEOUT;
    if (rwj != null) {
      // The video and pictures are sent before the command ends, so it lasts long enough for that.
      input.put("maxMinutes", rwj.maxMinutes());
      input.set("jizza", rwj.commandInput());
      timeout = rwj.commandTimeout();
    }
    guardrails.judge(access, device, spec, input, "Recording");
    DeviceCommandDto sent = commands.submit(new DeviceCommandRequest(access.userId(),
        access.workspaceId(), DeviceTarget.device(deviceId), spec.action(), spec.version(), input,
        timeout, null, null, "web-record:" + recording.getId(), true));
    recording.setCommandId(sent.id());
    recordings.save(recording);
    if (rwj != null) rwj.created(recording);
    publish(recording, null);
    return view(recording, device.name(), null);
  }

  @Override
  @Transactional
  public Recording openForEdit(Access access, UUID workflowId, UUID deviceId, JsonNode testValues) {
    WorkflowDto workflow = workflows.find(workflowId)
        .filter(w -> access.userId().equals(w.userId()))
        .orElseThrow(() -> new NotFoundException("Recording", workflowId));
    RecordingGraph.Opened opened = RecordingGraph.open(workflow.graph(), childGraphs(access));
    DeviceDto device = devices.list(access.workspaceId(), access.userId()).stream()
        .filter(candidate -> candidate.id().equals(deviceId))
        .findFirst()
        .orElseThrow(() -> new NotFoundException("Browser", deviceId));
    DeviceActionSpec spec = catalog.resolve(RECORD_ACTION, 0)
        .filter(candidate -> "browser".equals(candidate.capability()))
        .orElseThrow(() -> new ValidationException("Recording is not available"));
    if (!device.declares(spec.action())) throw new ValidationException(device.name() + " cannot record");
    List<WebRecordingEntity> open = recordings.findByOwnerIdAndStatusInOrderByUpdatedAtDesc(
        access.userId(), List.of(STATUS_RECORDING));
    if (open.stream().anyMatch(r -> deviceId.equals(r.getDeviceId()))) {
      throw new ConflictException(device.name() + " is already recording");
    }
    if (opened.steps().size() > MAX_STEPS) throw new ValidationException("This recording is too long to edit");

    WebRecordingEntity recording = new WebRecordingEntity();
    recording.setId(UUID.randomUUID());
    recording.setOwnerId(access.userId());
    recording.setWorkspaceId(access.workspaceId());
    recording.setDeviceId(deviceId);
    recording.setName(workflow.name().length() > 120 ? workflow.name().substring(0, 120) : workflow.name());
    recording.setStartUrl(opened.startUrl());
    recording.setStatus(STATUS_RECORDING);
    recording.setSites(new String[] {host(opened.startUrl())});
    recording.setSourceWorkflowId(workflow.id());
    recording.setSourceVersion(workflow.version());
    recording.setStepCount(opened.steps().size());
    recording.setStartedAt(Instant.now());
    recording.setUpdatedAt(Instant.now());
    recordings.saveAndFlush(recording);
    int position = 0;
    for (ObjectNode step : opened.steps()) {
      WebRecordingStepEntity entity = new WebRecordingStepEntity();
      entity.setRecordingId(recording.getId());
      entity.setSeq(step.path("seq").asInt());
      entity.setPosition(position++);
      entity.setStep(encryption.encryptString(Json.write(step)));
      steps.save(entity);
    }

    // The steps go to the browser as a file: a long recording does not fit in one message.
    ArrayNode forBrowser = Json.mapper().createArrayNode();
    for (ObjectNode step : opened.steps()) forBrowser.add(EditSteps.forBrowser(step, testValues));
    byte[] file = Json.write(Json.obj().put("name", recording.getName()).set("steps", forBrowser))
        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
    UUID fileId = devices.handFile(deviceId, "recording-steps.json", "application/json", file);

    ObjectNode input = Json.obj().put("recordingId", recording.getId().toString())
        .put("url", opened.startUrl()).put("maxMinutes", 30).put("mapFirst", false);
    input.putObject("edit").put("stepsFile", fileId.toString()).put("stepCount", forBrowser.size())
        .put("name", recording.getName());
    guardrails.judge(access, device, spec, input, "Recording");
    DeviceCommandDto sent = commands.submit(new DeviceCommandRequest(access.userId(),
        access.workspaceId(), DeviceTarget.device(deviceId), spec.action(), spec.version(), input,
        RECORD_TIMEOUT, null, null, "web-edit:" + recording.getId(), true));
    recording.setCommandId(sent.id());
    recordings.save(recording);
    publish(recording, null);
    return view(recording, device.name(), null);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Linked> linked(Access access, UUID workflowId) {
    WorkflowDto module = workflows.find(workflowId)
        .filter(w -> access.userId().equals(w.userId()))
        .orElseThrow(() -> new NotFoundException("Recording", workflowId));
    return LinkedWorkflows.find(module, workflows.list(access.userId()));
  }

  @Override
  @Transactional
  public List<LinkedUpdate> updateLinked(Access access, UUID workflowId, List<UUID> targets) {
    WorkflowDto module = workflows.find(workflowId)
        .filter(w -> access.userId().equals(w.userId()))
        .orElseThrow(() -> new NotFoundException("Recording", workflowId));
    List<LinkedUpdate> out = new ArrayList<>();
    List<WorkflowDto> mine = workflows.list(access.userId());
    for (UUID target : targets == null ? List.<UUID>of() : targets) {
      WorkflowDto linkedWorkflow = mine.stream().filter(w -> w.id().equals(target)).findFirst()
          .orElse(null);
      if (linkedWorkflow == null) {
        out.add(new LinkedUpdate(target, null, false, null, "Not found"));
        continue;
      }
      if (linkedWorkflow.status() != WorkflowStatus.DRAFT) {
        out.add(new LinkedUpdate(target, linkedWorkflow.name(), false, linkedWorkflow.version(),
            "It is " + linkedWorkflow.status().name().toLowerCase().replace('_', ' ')
                + ", so changes to it go through review"));
        continue;
      }
      ObjectNode graph = LinkedWorkflows.update(module, linkedWorkflow.graph());
      if (graph == null) {
        out.add(new LinkedUpdate(target, linkedWorkflow.name(), false, linkedWorkflow.version(),
            "Already up to date"));
        continue;
      }
      WorkflowDto saved = workflows.saveNewVersion(target, graph);
      out.add(new LinkedUpdate(target, saved.name(), true, saved.version(), null));
    }
    return out;
  }

  @Override
  @Transactional
  public List<Recording> list(Access access, Collection<String> statuses) {
    List<WebRecordingEntity> found = statuses == null || statuses.isEmpty()
        ? recordings.findByOwnerIdOrderByUpdatedAtDesc(access.userId())
        : recordings.findByOwnerIdAndStatusInOrderByUpdatedAtDesc(access.userId(), statuses);
    List<Recording> out = new ArrayList<>();
    for (WebRecordingEntity recording : found) {
      if (STATUS_DISCARDED.equals(recording.getStatus())) continue;
      reconcile(recording);
      out.add(view(recording, deviceName(recording), null));
    }
    return out;
  }

  @Override
  @Transactional
  public Recording get(Access access, UUID id) {
    WebRecordingEntity recording = owned(access, id);
    reconcile(recording);
    return view(recording, deviceName(recording), liveAndDeleted(id));
  }

  @Override
  @Transactional
  public Recording edit(Access access, UUID id, List<EditOp> ops) {
    WebRecordingEntity recording = recordings.lockById(id)
        .filter(r -> r.getOwnerId().equals(access.userId()))
        .orElseThrow(() -> new NotFoundException("Recording", id));
    if (!STATUS_REVIEW.equals(recording.getStatus())) {
      throw new ConflictException("Only a recording in review can be edited");
    }
    List<Held> held = load(id);
    boolean suggested = RecordWithJizzaService.SUGGESTION.equals(recording.getSource());
    for (EditOp op : ops == null ? List.<EditOp>of() : ops) {
      if (op != null && "attachRecording".equals(op.op())) {
        attachRecording(access, recording, held, op);
        continue;
      }
      apply(held, op, true);
      if (suggested) markReviewed(held, op);
    }
    persist(recording, held);
    publish(recording, null);
    return view(recording, deviceName(recording), toViews(held));
  }

  @Override
  @Transactional
  public Recording stop(Access access, UUID id) {
    WebRecordingEntity recording = recordings.lockById(id)
        .filter(r -> r.getOwnerId().equals(access.userId()))
        .orElseThrow(() -> new NotFoundException("Recording", id));
    if (STATUS_RECORDING.equals(recording.getStatus())) {
      if (recording.getCommandId() != null) {
        commands.cancel(recording.getCommandId(), "The person stopped the recording");
      }
      toReview(recording);
    }
    return view(recording, deviceName(recording), liveAndDeleted(id));
  }

  @Override
  @Transactional
  public void discard(Access access, UUID id) {
    WebRecordingEntity recording = recordings.lockById(id)
        .filter(r -> r.getOwnerId().equals(access.userId()))
        .orElseThrow(() -> new NotFoundException("Recording", id));
    if (STATUS_SAVED.equals(recording.getStatus())) {
      recordings.delete(recording);
      return;
    }
    if (STATUS_RECORDING.equals(recording.getStatus()) && recording.getCommandId() != null) {
      commands.cancel(recording.getCommandId(), "The person discarded the recording");
    }
    recording.setStatus(STATUS_DISCARDED);
    recording.setUpdatedAt(Instant.now());
    recordings.save(recording);
    RecordWithJizzaService rwj = jizza();
    if (rwj != null) rwj.discarded(recording);
    publish(recording, null);
  }

  @Override
  @Transactional
  public SaveResult save(Access access, UUID id, SaveRequest request) {
    WebRecordingEntity recording = recordings.lockById(id)
        .filter(r -> r.getOwnerId().equals(access.userId()))
        .orElseThrow(() -> new NotFoundException("Recording", id));
    if (!STATUS_REVIEW.equals(recording.getStatus())) {
      throw new ConflictException("Only a recording in review can be saved");
    }
    String name = request == null || request.name() == null || request.name().isBlank()
        ? recording.getName() : request.name().strip();
    if (name.length() > 120) throw new ValidationException("A name can be at most 120 characters");
    List<JsonNode> live = new ArrayList<>();
    for (Held h : load(id)) if (!h.entity.isDeleted()) live.add(h.node);
    if (live.isEmpty()) throw new ValidationException("There are no steps to save");
    boolean suggested = RecordWithJizzaService.SUGGESTION.equals(recording.getSource());
    if (suggested) unreviewed(live);

    boolean asNew = request != null && Boolean.TRUE.equals(request.asNew());
    if (recording.getSourceWorkflowId() != null && !asNew) {
      return saveEdit(access, recording, live, name, request);
    }
    // The steps a loop repeats are saved first, as a workflow of their own, part of this one.
    ObjectNode graph = compile(recording, live, false, name,
        (childName, childGraph, each) -> newChild(access, childName, childGraph));
    WorkflowDto saved = workflows.save(new WorkflowDto(null, access.userId(), name,
        request == null ? null : request.description(), graph, null, null,
        WorkflowOrigin.RECORDED, WorkflowStatus.DRAFT, null, 1, null, null));

    WorkflowLibrary lib = library.getIfAvailable();
    if (lib != null) lib.describe(access.userId(), saved.id(), reuseFor(request, graph, name));
    // How the person would ask for it in chat ("book a train ticket"), so a recording named
    // anything at all is found by what it does. Suggested once it is saved, never in the way.
    if (lib != null && (request == null || request.reuse() == null)) {
      WorkflowIntents intents = this.intents == null ? null : this.intents.getIfAvailable();
      if (intents != null) intents.suggestLater(access.userId(), saved.id());
    }

    recording.setStatus(STATUS_SAVED);
    recording.setWorkflowId(saved.id());
    recording.setUpdatedAt(Instant.now());
    recordings.save(recording);
    RecordWithJizzaService rwj = jizza();
    if (suggested && rwj != null) rwj.approved(access, recording, live, saved.id());
    steps.deleteAllFor(id);
    publish(recording, null);
    return new SaveResult(saved.id(), saved.version());
  }

  /**
   * A suggested workflow is saved only once the person has gone through every step: each one
   * accepted or changed, nothing Jizza could not map left in, every element picked. Checked here
   * as well as on the page, so no request can skip the review.
   */
  static void unreviewed(List<JsonNode> live) {
    int open = 0;
    for (JsonNode step : live) {
      if (step.path("meta").path("ai").path("unmapped").asBoolean(false)) {
        throw new ValidationException("Leave out the steps Jizza could not map before saving");
      }
      if (needsPick(step)) {
        throw new ValidationException("Pick the element of '" + step.path("label").asText("a step")
            + "' on the page, or delete that step, before saving");
      }
      String review = step.path("meta").path("review").asText("");
      if (!"accepted".equals(review) && !"edited".equals(review)) open++;
    }
    if (open > 0) {
      throw new ValidationException(open + (open == 1 ? " step is" : " steps are")
          + " not reviewed yet. Accept, change or delete each step before saving");
    }
  }

  /**
   * Record with Jizza: a suggested workflow as a draft in review, in the browser that recorded it
   * (so steps can be tried and picked again there). Its steps were checked against the catalogue
   * by the caller; they are stored like any recorded step, encrypted.
   */
  @Transactional
  UUID suggestionDraft(WebRecordingEntity from, String name, String startUrl, List<ObjectNode> found,
                       UUID suggestionId) {
    WebRecordingEntity recording = new WebRecordingEntity();
    recording.setId(UUID.randomUUID());
    recording.setOwnerId(from.getOwnerId());
    recording.setWorkspaceId(from.getWorkspaceId());
    recording.setDeviceId(from.getDeviceId());
    recording.setKind(KIND_WEB);
    String clean = name == null || name.isBlank() ? from.getName() : name.strip();
    recording.setName(clean.length() > 120 ? clean.substring(0, 120).strip() : clean);
    recording.setStartUrl(startUrl == null ? from.getStartUrl() : startUrl);
    recording.setStatus(STATUS_REVIEW);
    recording.setSource(RecordWithJizzaService.SUGGESTION);
    // Where it came from, so the walkthrough can be found from the draft (no step contents).
    recording.setImported(Json.write(Json.obj().put("from", RecordWithJizzaService.SUGGESTION)
        .put("recordingId", from.getId().toString()).put("suggestionId", suggestionId.toString())));
    recording.setSites(new String[] {host(recording.getStartUrl())});
    recording.setStepCount(found.size());
    recording.setStartedAt(Instant.now());
    recording.setStoppedAt(Instant.now());
    recording.setUpdatedAt(Instant.now());
    recordings.saveAndFlush(recording);
    for (int i = 0; i < found.size(); i++) {
      ObjectNode step = found.get(i);
      step.put("seq", i);
      WebRecordingStepEntity entity = new WebRecordingStepEntity();
      entity.setRecordingId(recording.getId());
      entity.setSeq(i);
      entity.setPosition(i);
      entity.setStep(encryption.encryptString(Json.write(step)));
      steps.save(entity);
      if (step.path("meta").path("url").isTextual()) addSite(recording, step.path("meta").get("url").asText());
    }
    recordings.save(recording);
    publish(recording, null);
    return recording.getId();
  }

  /** The recorded steps of a recording, in order, deleted ones left out (decrypted). */
  List<ObjectNode> liveSteps(UUID recordingId) {
    List<ObjectNode> out = new ArrayList<>();
    for (Held h : load(recordingId)) if (!h.entity.isDeleted()) out.add(h.node);
    return out;
  }

  /** Discards a draft (a dismissed suggestion) as the person would. */
  @Transactional
  void discardDraft(UUID draftId) {
    recordings.lockById(draftId).ifPresent(draft -> {
      if (!STATUS_REVIEW.equals(draft.getStatus())) return;
      draft.setStatus(STATUS_DISCARDED);
      draft.setUpdatedAt(Instant.now());
      recordings.save(draft);
      publish(draft, null);
    });
  }

  /** Edit recording: the edited steps become a new version of the recording they came from. */
  private SaveResult saveEdit(Access access, WebRecordingEntity recording, List<JsonNode> live,
                              String name, SaveRequest request) {
    WorkflowDto source = workflows.find(recording.getSourceWorkflowId())
        .filter(w -> access.userId().equals(w.userId()))
        .orElseThrow(() -> new ConflictException("The recording this was opened from is gone. "
            + "Save it as a new recording instead"));
    if (source.status() != WorkflowStatus.DRAFT) {
      throw new ConflictException("'" + source.name() + "' is "
          + source.status().name().toLowerCase().replace('_', ' ')
          + ", so changes to it go through review. Save it as a new recording instead");
    }
    // A loop that was there keeps its workflow, which gets a new version; a new loop gets one.
    List<UUID> before = com.jizza.engine.api.workflow.graph.RecordedLoops.children(source.graph());
    List<UUID> kept = new ArrayList<>();
    ObjectNode graph = compile(recording, live, false, name, (childName, childGraph, each) -> {
      UUID old = uuid(each.path("meta").path("childId").asText(null));
      WorkflowDto existing = old == null || !before.contains(old) || kept.contains(old) ? null
          : workflows.find(old).filter(w -> access.userId().equals(w.userId())
              && w.status() == WorkflowStatus.DRAFT
              && com.jizza.engine.api.workflow.graph.RecordedLoops.isLoopChild(w.graph()))
              .orElse(null);
      if (existing == null) return newChild(access, childName, childGraph);
      kept.add(existing.id());
      WorkflowDto child = workflows.saveNewVersion(existing.id(), childGraph);
      if (!childName.equals(child.name())) {
        child = workflows.save(new WorkflowDto(child.id(), access.userId(), childName,
            child.description(), child.graph(), child.inputSchema(), child.triggerConfig(),
            child.origin(), child.status(), child.owningAgentId(), child.version(),
            child.sourceTaskId(), null));
      }
      return new StepCompiler.Child(child.id(), child.name(), fingerprint(childGraph));
    });
    // A loop taken out takes the steps it repeated with it.
    for (UUID gone : before) if (!kept.contains(gone)) workflows.delete(gone);
    try {
      RecordingGraph.Opened before2 = RecordingGraph.open(source.graph(), childGraphs(access));
      RecordingGraph.keepOutputs(graph, before2.outputs());
      RecordingGraph.keepInputDetails(graph, before2.inputs());
      RecordingGraph.keepResultMessage(graph, source.graph());
      RecordingGraph.keepGroups(graph, source.graph());
    } catch (ValidationException e) {
      // Changed in the builder since it was opened: what the edit made is what is saved.
    }
    WorkflowDto saved = workflows.saveNewVersion(source.id(), graph);
    String description = request == null || request.description() == null
        ? saved.description() : request.description();
    if (!name.equals(saved.name()) || !java.util.Objects.equals(description, saved.description())) {
      saved = workflows.save(new WorkflowDto(saved.id(), access.userId(), name, description,
          saved.graph(), saved.inputSchema(), saved.triggerConfig(), saved.origin(),
          saved.status(), saved.owningAgentId(), saved.version(), saved.sourceTaskId(), null));
    }
    recording.setStatus(STATUS_SAVED);
    recording.setWorkflowId(saved.id());
    recording.setUpdatedAt(Instant.now());
    recordings.save(recording);
    steps.deleteAllFor(recording.getId());
    publish(recording, null);
    return new SaveResult(saved.id(), saved.version(), true,
        LinkedWorkflows.find(saved, workflows.list(access.userId())));
  }

  /** The steps a loop repeats, saved as a draft that is part of the recording (never listed). */
  private StepCompiler.Child newChild(Access access, String name, ObjectNode graph) {
    WorkflowDto child = workflows.save(new WorkflowDto(null, access.userId(), name, null, graph,
        null, null, WorkflowOrigin.RECORDED, WorkflowStatus.DRAFT, null, 1, null, null));
    return new StepCompiler.Child(child.id(), child.name(), fingerprint(graph));
  }

  /** As the registry fingerprints a saved graph. */
  private static String fingerprint(ObjectNode graph) {
    return com.jizza.engine.api.workflow.graph.WorkflowGraph.from(graph).fingerprint();
  }

  /** The graphs of this person's workflows that a recording's loops run, by id. */
  private java.util.function.Function<String, JsonNode> childGraphs(Access access) {
    return id -> {
      UUID child = uuid(id);
      return child == null ? null : workflows.find(child)
          .filter(w -> access.userId().equals(w.userId()))
          .map(WorkflowDto::graph).orElse(null);
    };
  }

  @Override
  @Transactional
  public JsonNode insertable(Access access, UUID id) {
    WebRecordingEntity recording = recordings.lockById(id)
        .filter(r -> r.getOwnerId().equals(access.userId()))
        .orElseThrow(() -> new NotFoundException("Recording", id));
    if (!STATUS_REVIEW.equals(recording.getStatus())) {
      throw new ConflictException("Only a recording in review can be inserted");
    }
    List<JsonNode> live = new ArrayList<>();
    for (Held h : load(id)) if (!h.entity.isDeleted()) live.add(h.node);
    if (live.isEmpty()) throw new ValidationException("There are no steps to insert");
    ObjectNode graph = compile(recording, live, true);
    recording.setStatus(STATUS_SAVED);
    recording.setUpdatedAt(Instant.now());
    recordings.save(recording);
    steps.deleteAllFor(id);
    publish(recording, null);
    return graph;
  }

  // ---- files -------------------------------------------------------------------------------

  @Override
  @Transactional(readOnly = true)
  public Exported export(Access access, UUID workflowId) {
    WorkflowDto workflow = workflows.find(workflowId)
        .filter(w -> access.userId().equals(w.userId()))
        .orElseThrow(() -> new NotFoundException("Recording", workflowId));
    if (workflow.origin() != WorkflowOrigin.RECORDED
        || com.jizza.engine.api.workflow.graph.RecordedLoops.isLoopChild(workflow.graph())) {
      throw new ValidationException("Only a saved recording can be exported");
    }
    RecordingGraph.Opened opened;
    try {
      opened = RecordingGraph.open(workflow.graph(), childGraphs(access));
    } catch (ValidationException e) {
      throw new ValidationException("Only a browser recording that can be opened as steps can be "
          + "exported. " + e.getMessage());
    }
    // A saved login goes by its name: the one this person's browsers know it by.
    Map<String, String> logins = new java.util.HashMap<>();
    for (DeviceDto device : devices.list(access.workspaceId(), access.userId())) {
      JsonNode items = device.items() == null ? null : device.items().path("logins");
      if (items == null) continue;
      for (JsonNode login : items) {
        String id = login.path("id").asText("");
        String loginName = login.path("name").asText("").strip();
        if (!id.isEmpty() && !loginName.isEmpty()) logins.putIfAbsent(id, loginName);
      }
    }
    ObjectNode file = RecordingExport.toFile(workflow.name(), workflow.description(), opened,
        logins::get, Instant.now());
    return new Exported(RecordingExport.fileName(workflow.name()), file);
  }

  @Override
  @Transactional
  public Recording importFile(Access access, JsonNode file) {
    RecordingFile.Read read = RecordingFile.read(file);
    String url = webUrl(read.startUrl());
    String name = read.name() == null || read.name().isBlank() ? "Imported recording" : read.name();
    if (name.length() > 120) name = name.substring(0, 120).strip();
    if (read.steps().size() > MAX_STEPS) {
      throw new ValidationException("A recording holds at most " + MAX_STEPS + " steps; this file has "
          + read.steps().size());
    }
    List<String> skipped = new ArrayList<>(read.skipped());
    Set<String> names = new java.util.HashSet<>();
    List<ObjectNode> kept = new ArrayList<>();
    for (ObjectNode raw : read.steps()) {
      ObjectNode step = imported(raw, read, names, skipped);
      if (step != null) kept.add(step);
    }
    if (kept.isEmpty()) throw new ValidationException("This file has no steps Jizza can import");

    WebRecordingEntity recording = new WebRecordingEntity();
    recording.setId(UUID.randomUUID());
    recording.setOwnerId(access.userId());
    recording.setWorkspaceId(access.workspaceId());
    // Made from a file: no browser recorded it, and none is needed to review and save it.
    recording.setDeviceId(null);
    recording.setKind(KIND_WEB);
    recording.setName(name);
    recording.setStartUrl(url);
    recording.setStatus(STATUS_REVIEW);
    recording.setSites(new String[] {host(url)});
    ObjectNode note = Json.obj().put("from", read.from());
    if (read.description() != null && !read.description().isBlank()) {
      String description = read.description();
      note.put("description", description.length() > 1000 ? description.substring(0, 1000) : description);
    }
    ArrayNode left = note.putArray("skipped");
    skipped.stream().limit(50).forEach(left::add);
    recording.setImported(Json.write(note));
    recording.setStepCount(kept.size());
    recording.setStartedAt(Instant.now());
    recording.setStoppedAt(Instant.now());
    recording.setUpdatedAt(Instant.now());
    recordings.saveAndFlush(recording);
    for (int i = 0; i < kept.size(); i++) {
      ObjectNode step = kept.get(i);
      step.put("seq", i);
      WebRecordingStepEntity entity = new WebRecordingStepEntity();
      entity.setRecordingId(recording.getId());
      entity.setSeq(i);
      entity.setPosition(i);
      entity.setStep(encryption.encryptString(Json.write(step)));
      steps.save(entity);
      if (step.path("meta").path("url").isTextual()) addSite(recording, step.path("meta").get("url").asText());
    }
    recordings.save(recording);
    publish(recording, null);
    return view(recording, null, liveAndDeleted(recording.getId()));
  }

  /**
   * One step of an imported file, kept as a recorded step is (see {@link #kept}), or null when it
   * can't be (said in {@code skipped}). A Jizza file's inputs come back as the inputs they were,
   * without a default; a saved login's name is shown, and one is chosen in review.
   */
  private ObjectNode imported(ObjectNode raw, RecordingFile.Read read, Set<String> names,
                              List<String> skipped) {
    String action = raw.path("action").asText("");
    String label = raw.path("label").asText(action);
    boolean control = StepCompiler.IF.equals(action) && conditionInput(raw.path("input"))
        || StepCompiler.END_IF.equals(action) || StepCompiler.ELSE.equals(action)
        || StepCompiler.EACH.equals(action) && raw.path("input").path("list").path("element").isObject()
        || StepCompiler.END_EACH.equals(action);
    int version = raw.path("version").canConvertToInt() ? raw.path("version").asInt(1) : 1;
    boolean known = action.startsWith("browser.") && !RECORD_ACTION.equals(action)
        && catalog.find(action, version).isPresent();
    if (!control && !known) {
      skipped.add("A step Jizza can't do (" + (label.length() > 80 ? label.substring(0, 80) : label) + ")");
      return null;
    }
    JsonNode mappings = raw.path("mappings");
    JsonNode secret = raw.path("secretRef");
    ObjectNode copy = raw.deepCopy();
    copy.put("version", version);
    copy.remove("secretRef");
    if (copy.path("input") instanceof ObjectNode in) {
      // Sessions belong to a run, never to a file.
      in.remove(List.of("session", "secretRef"));
    } else {
      copy.putObject("input");
    }
    if (!(copy.path("meta") instanceof ObjectNode)) copy.putObject("meta");
    ObjectNode step = kept(copy, names::contains);
    if (step == null) {
      skipped.add("A step too large to keep (" + (label.length() > 80 ? label.substring(0, 80) : label) + ")");
      return null;
    }
    ObjectNode meta = (ObjectNode) step.get("meta");
    meta.put("imported", read.from());
    String variable = StepCompiler.variableOf(step);
    if (variable != null) names.add(variable);
    boolean sensitive = meta.path("sensitive").asBoolean(false);
    if (!sensitive) {
      ObjectNode restored = importedMappings(step, mappings, read.inputs());
      if (!restored.isEmpty()) step.set("mappings", restored);
    }
    // A saved login, by its name: chosen again in review from the logins of this account.
    if (secret.isObject()) {
      String loginName = secret.path("loginName").asText("").strip();
      if (loginName.length() > 200) loginName = loginName.substring(0, 200);
      if (!loginName.isEmpty()) meta.put("loginName", loginName);
      if (!sensitive && "username".equals(secret.path("field").asText())) {
        // The username of a saved login: off until the login is chosen, so nothing empty is
        // typed. Review shows the login's name beside the choice ({@code meta.loginName}).
        if (step.path("input") instanceof ObjectNode in) in.put("text", "");
        step.put("disabled", true);
        meta.put("loginField", "username");
      }
    }
    checkLocators(step);
    return step;
  }

  /**
   * A Jizza file's inputs as the review keeps them: each checked as the person would have made
   * it (a good name, a known type, a catalogue that holds), with what the file's inputs said about
   * it, and no default; a value read earlier stays one. A field the step does not have is left out.
   */
  private static ObjectNode importedMappings(ObjectNode step, JsonNode mappings,
                                             Map<String, JsonNode> inputs) {
    ObjectNode out = Json.obj();
    if (!mappings.isObject()) return out;
    for (java.util.Iterator<Map.Entry<String, JsonNode>> it = mappings.fields(); it.hasNext(); ) {
      Map.Entry<String, JsonNode> entry = it.next();
      String field = entry.getKey();
      JsonNode m = entry.getValue();
      if (field.length() > 200 || !field.matches("[A-Za-z0-9_.]+") || !m.isObject()
          || StepCompiler.valueAt(step.path("input"), field) == null) {
        continue;
      }
      JsonNode from = m.path("from");
      if (from.isObject()) {
        String variable = from.path("variable").asText("");
        String key = from.path("key").asText("text");
        if (NAME.matcher(variable).matches() && StepCompiler.VARIABLE_KEYS.contains(key)) {
          out.putObject(field).putObject("from").put("variable", variable).put("key", key);
        }
        continue;
      }
      String name = m.path("name").asText("");
      String type = m.path("type").asText("text");
      if (!NAME.matcher(name).matches() || !TYPES.contains(type)) continue;
      // What the run form said about it: from the file's inputs, then the mapping's own.
      ObjectNode said = inputs.get(name) instanceof ObjectNode i ? i.deepCopy() : Json.obj();
      m.fields().forEachRemaining(e -> said.set(e.getKey(), e.getValue()));
      ObjectNode mapping = Json.obj().put("name", name).put("type", type);
      String format = said.path("format").asText("").strip();
      if (!format.isEmpty() && format.length() <= 40 && ("date".equals(type) || "datetime".equals(type))) {
        mapping.put("format", format);
      }
      boolean required = m.path("required").asBoolean(false);
      if (required) mapping.put("required", true);
      // No default: a run is given the value, or the person sets one in review.
      if (required || listChoice(step, field)) mapping.put("default", "");
      try {
        describe(mapping, new Recordings.Input(name, type, null, null, null,
            said.path("label").asText(null), said.path("group").asText(null),
            said.path("ask").asText(null), said.get("options"), said.get("synonyms"),
            said.path("min").isNumber() ? said.get("min").asDouble() : null,
            said.path("max").isNumber() ? said.get("max").asDouble() : null,
            said.path("pattern").asText(null), said.path("patternHint").asText(null)));
      } catch (ValidationException e) {
        // A catalogue that does not hold is left for the person to set again.
        mapping = Json.obj().put("name", name).put("type", type);
        if (required) mapping.put("required", true).put("default", "");
      }
      out.set(field, mapping);
    }
    return out;
  }

  private static void addNote(ObjectNode meta, String note) {
    String was = meta.path("note").asText("").strip();
    String both = was.isEmpty() ? note : was + ". " + note;
    meta.put("note", both.length() > StepCompiler.MAX_NOTE ? both.substring(0, StepCompiler.MAX_NOTE) : both);
  }

  /** The keys of a step's inputs that hold an element, and where in them. */
  private static final List<String> LOCATOR_PATHS = List.of("element", "to", "waitElement", "until",
      "within.element", "check.element", "list.element", "list.within.element");

  /**
   * Each element of an imported step, checked as the browser takes it: a way to find it that the
   * locator can't hold is left out, and a step whose element has none left is kept turned off.
   */
  private void checkLocators(ObjectNode step) {
    JsonNode schema = catalog.find("browser.click", 2)
        .map(spec -> spec.input().path("properties").path("element")).orElse(null);
    if (schema == null || !schema.isObject() || !(step.path("input") instanceof ObjectNode input)) return;
    JsonNode strategySchema = schema.path("properties").path("strategies").path("items");
    boolean lost = false;
    for (String path : LOCATOR_PATHS) {
      JsonNode found = StepCompiler.valueAt(input, path);
      if (found instanceof ObjectNode locator) lost |= !usable(locator, schema, strategySchema);
    }
    for (String list : List.of("fields", "outcomes")) {
      for (JsonNode item : input.path(list)) {
        if (item.path("element") instanceof ObjectNode locator) {
          lost |= !usable(locator, schema, strategySchema);
        }
      }
    }
    if (lost) {
      step.put("disabled", true);
      addNote((ObjectNode) step.get("meta"), DevToolsImport.NO_ELEMENT_NOTE);
    }
  }

  private static boolean usable(ObjectNode locator, JsonNode schema, JsonNode strategySchema) {
    if (com.jizza.engine.api.tool.ToolSchemaValidator.validate(schema, locator).valid()) return true;
    if (locator.path("strategies").isArray() && strategySchema.isObject()) {
      ArrayNode good = Json.mapper().createArrayNode();
      for (JsonNode strategy : locator.get("strategies")) {
        if (com.jizza.engine.api.tool.ToolSchemaValidator.validate(strategySchema, strategy).valid()) {
          good.add(strategy);
        }
      }
      locator.set("strategies", good);
    }
    for (String chain : List.of("shadow", "frames")) {
      JsonNode now = locator.get(chain);
      if (now != null && !com.jizza.engine.api.tool.ToolSchemaValidator.validate(
          schema.path("properties").path(chain), now).valid()) {
        locator.remove(chain);
        // Without the shadow roots or frames it is in, it can't be found where it is.
        locator.set("strategies", Json.mapper().createArrayNode());
      }
    }
    if (locator.path("fingerprint").isObject() && !com.jizza.engine.api.tool.ToolSchemaValidator
        .validate(schema.path("properties").path("fingerprint"), locator.get("fingerprint")).valid()) {
      locator.remove("fingerprint");
    }
    if (locator.has("label") && !locator.get("label").isTextual()) locator.remove("label");
    return com.jizza.engine.api.tool.ToolSchemaValidator.validate(schema, locator).valid();
  }

  // ---- device's side -----------------------------------------------------------------------

  @Override
  @Transactional
  public void accept(UUID deviceId, UUID ownerId, String name, JsonNode data) {
    UUID recordingId = uuid(data == null ? null : data.path("recordingId").asText(null));
    String kind = name.startsWith(DESKTOP_EVENTS) ? KIND_DESKTOP : KIND_WEB;
    String event = name.substring((KIND_DESKTOP.equals(kind) ? DESKTOP_EVENTS : WEB_EVENTS).length());
    if (KIND_DESKTOP.equals(kind) && "started".equals(event)) {
      startedOnDevice(deviceId, ownerId, recordingId, data);
      return;
    }
    if (KIND_WEB.equals(kind) && "requested".equals(event)) {
      requestedOnDevice(deviceId, ownerId, data);
      return;
    }
    WebRecordingEntity recording = recordingId == null ? null
        : recordings.lockById(recordingId).orElse(null);
    if (KIND_WEB.equals(kind) && "media".equals(event)) {
      RecordWithJizzaService rwj = jizza();
      if (recording == null || rwj == null || !recording.getOwnerId().equals(ownerId)
          || !deviceId.equals(recording.getDeviceId())) {
        log.info("Dropped media for recording {}: not from its device and owner", recordingId);
        return;
      }
      if ("discarded".equals(data.path("reason").asText(""))
          && (STATUS_RECORDING.equals(recording.getStatus())
              || STATUS_REVIEW.equals(recording.getStatus()))) {
        recording.setStatus(STATUS_DISCARDED);
        recording.setStoppedAt(Instant.now());
        recording.setUpdatedAt(Instant.now());
        recordings.save(recording);
        publish(recording, null);
      } else if (STATUS_RECORDING.equals(recording.getStatus())) {
        toReview(recording);
      }
      rwj.received(recording, data);
      return;
    }
    if (recording == null || !recording.getOwnerId().equals(ownerId)
        || !deviceId.equals(recording.getDeviceId())
        || !kind.equals(recording.getKind())
        || !(STATUS_RECORDING.equals(recording.getStatus()) || lateEvent(recording, event))) {
      log.info("Dropped {} for recording {}: not from its device and owner, or not recording",
          name, recordingId);
      return;
    }
    switch (event) {
      case "step" -> addStep(recording, data.path("step"), data.get("after"));
      case "edit" -> deviceEdit(recording, data);
      case "stopped" -> {
        if (data.path("discarded").asBoolean(false)
            && (STATUS_RECORDING.equals(recording.getStatus())
                || STATUS_REVIEW.equals(recording.getStatus()))) {
          // Cancel in the side panel: nothing is kept; a saved recording being edited stays as it was.
          recording.setStatus(STATUS_DISCARDED);
          recording.setStoppedAt(Instant.now());
          recording.setUpdatedAt(Instant.now());
          recordings.save(recording);
          publish(recording, null);
        } else if (STATUS_RECORDING.equals(recording.getStatus())) {
          toReview(recording);
        }
      }
      default -> log.info("Dropped unknown recording event {}", name);
    }
  }

  /**
   * Events are handled by queue workers, so a step can be handled just after the recording went to
   * review. Steps (and a repeated stopped) are still taken for a short while, so the last steps
   * are not lost.
   */
  private boolean lateEvent(WebRecordingEntity recording, String event) {
    return STATUS_REVIEW.equals(recording.getStatus()) && recording.getStoppedAt() != null
        && recording.getStoppedAt().isAfter(Instant.now().minus(EVENT_GRACE))
        && ("step".equals(event) || "stopped".equals(event));
  }

  /**
   * Record with Jizza asked for in the browser's side panel: the same as starting it on the
   * Recordings page, for the page the person is on, with the guardrails applied. Ignored while the
   * feature is off; the side panel then says Jizza didn't start it.
   */
  private void requestedOnDevice(UUID deviceId, UUID ownerId, JsonNode data) {
    RecordWithJizzaService rwj = jizza();
    if (rwj == null || !rwj.enabled()) {
      log.info("Dropped a Record with Jizza request: the feature is off");
      return;
    }
    DeviceDto device = devices.find(deviceId).orElse(null);
    if (device == null) return;
    String url = data == null ? "" : data.path("url").asText("");
    String host = host(url);
    String name = (host == null ? "Recording" : host) + ", "
        + java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH)
            .withZone(java.time.ZoneId.systemDefault()).format(Instant.now());
    try {
      start(new Access(ownerId, device.workspaceId()), deviceId, url, name, true);
    } catch (RuntimeException e) {
      log.info("A Record with Jizza request was refused: {}", e.getMessage());
    }
  }

  /**
   * A person pressed the record hotkey on their PC. The PC chose the id and is already capturing,
   * so this keeps the recording and sends a {@code ui.record} command that attaches to it: that
   * command is how Stop here reaches the PC, and how a PC that goes away ends the recording.
   * A repeated event (the PC resends until acked) changes nothing.
   */
  private void startedOnDevice(UUID deviceId, UUID ownerId, UUID recordingId, JsonNode data) {
    if (recordingId == null || recordings.findById(recordingId).isPresent()) return;
    DeviceDto device = devices.find(deviceId).orElse(null);
    if (device == null || !device.declares(DESKTOP_RECORD_ACTION)) {
      log.info("Dropped a desktop recording from a device that cannot record");
      return;
    }
    DeviceActionSpec spec = catalog.resolve(DESKTOP_RECORD_ACTION, 0).orElse(null);
    if (spec == null) return;
    // One recording per PC: one left open (a lost stop) goes to review.
    for (WebRecordingEntity open : recordings.findByOwnerIdAndStatusInOrderByUpdatedAtDesc(
        ownerId, List.of(STATUS_RECORDING))) {
      if (!deviceId.equals(open.getDeviceId())) continue;
      if (open.getCommandId() != null) commands.cancel(open.getCommandId(), "A new recording started");
      toReview(open);
    }

    String name = data.path("name").asText("").strip();
    String app = data.path("app").asText("").strip();
    if (name.isEmpty()) name = app.isEmpty() ? "Recording on " + device.name() : app + " task";
    if (name.length() > 120) name = name.substring(0, 120);
    WebRecordingEntity recording = new WebRecordingEntity();
    recording.setId(recordingId);
    recording.setOwnerId(ownerId);
    recording.setWorkspaceId(device.workspaceId());
    recording.setDeviceId(deviceId);
    recording.setKind(KIND_DESKTOP);
    recording.setApp(app.isEmpty() ? null : app.substring(0, Math.min(200, app.length())));
    recording.setName(name);
    recording.setStatus(STATUS_RECORDING);
    recording.setStartedAt(Instant.now());
    recording.setUpdatedAt(Instant.now());
    recordings.saveAndFlush(recording);

    ObjectNode input = Json.obj().put("recordingId", recordingId.toString()).put("attach", true)
        .put("maxMinutes", 30);
    try {
      guardrails.judge(new Access(ownerId, device.workspaceId()), device, spec, input, "Recording");
    } catch (RuntimeException e) {
      log.info("Desktop recording {} refused by the guardrails", recordingId);
      recording.setStatus(STATUS_FAILED);
      recording.setStoppedAt(Instant.now());
      recordings.save(recording);
      publish(recording, null);
      return;
    }
    DeviceCommandDto sent = commands.submit(new DeviceCommandRequest(ownerId,
        device.workspaceId(), DeviceTarget.device(deviceId), spec.action(), spec.version(), input,
        RECORD_TIMEOUT, null, null, "desktop-record:" + recordingId, true));
    recording.setCommandId(sent.id());
    recordings.save(recording);
    publish(recording, null);
  }

  private void addStep(WebRecordingEntity recording, JsonNode raw, JsonNode after) {
    String prefix = KIND_DESKTOP.equals(recording.getKind()) ? "ui." : "browser.";
    String action = raw.path("action").asText("");
    // Conditions around steps ("Only if … is shown", "Only if "Fare" is at most 3000") and
    // loops ("Repeat for each invoice"), each with its end.
    boolean condition = KIND_WEB.equals(recording.getKind())
        && (StepCompiler.IF.equals(action) && conditionInput(raw.path("input"))
            || StepCompiler.END_IF.equals(action) || StepCompiler.ELSE.equals(action)
            || StepCompiler.EACH.equals(action) && raw.path("input").path("list").path("element").isObject()
            || StepCompiler.END_EACH.equals(action));
    if (!raw.isObject() || !raw.path("seq").isInt() || raw.path("seq").asInt() < 0
        || !(action.startsWith(prefix) || condition)
        || DESKTOP_RECORD_ACTION.equals(action) || RECORD_ACTION.equals(action)) {
      log.info("Dropped a malformed step for recording {}", recording.getId());
      return;
    }
    int seq = raw.get("seq").asInt();
    List<WebRecordingStepEntity> stored = steps.ordered(recording.getId());
    if (stored.size() >= MAX_STEPS) {
      log.info("Dropped a step for recording {}: too many steps", recording.getId());
      return;
    }
    if (stored.stream().anyMatch(s -> s.getSeq() == seq)) return;

    ObjectNode step = kept((ObjectNode) raw, name -> variableTaken(recording.getId(), name, -1));
    if (step == null) {
      log.info("Dropped an oversized step for recording {}", recording.getId());
      return;
    }

    WebRecordingStepEntity entity = new WebRecordingStepEntity();
    entity.setRecordingId(recording.getId());
    entity.setSeq(seq);
    if (after != null && after.isInt()) {
      // Edit recording: a step added where the person is in the steps, after step `after`
      // (-1: first).
      List<Held> held = load(recording.getId());
      int at = 0;
      for (int i = 0; i < held.size(); i++) {
        if (held.get(i).entity.getSeq() == after.asInt()) at = i + 1;
      }
      Held added = new Held(entity, step);
      added.changed = true;
      held.add(at, added);
      persist(recording, held);
    } else {
      // seq only grows, so it orders steps; a review edit renumbers positions from 0
      entity.setPosition(seq);
      entity.setStep(encryption.encryptString(Json.write(step)));
      steps.save(entity);
    }

    recording.setStepCount((int) stored.stream().filter(s -> !s.isDeleted()).count() + 1);
    if (KIND_WEB.equals(recording.getKind())) addSite(recording, step.path("meta").path("url").asText(null));
    recording.setUpdatedAt(Instant.now());
    recordings.save(recording);
    publish(recording, Json.obj().put("seq", seq).put("action", step.path("action").asText())
        .put("label", step.path("label").asText("")));
  }

  /**
   * What is kept of a step that came from outside (a browser while recording, or a file): no
   * inputs or ids of a saved recording, a name for its value only when it is a good one and not
   * taken, a note of at most 500 characters, and for a password or a secret answer no value at
   * all. Null when it is too large to keep.
   */
  private static ObjectNode kept(ObjectNode raw, java.util.function.Predicate<String> variableTaken) {
    ObjectNode step = raw.deepCopy();
    step.remove("mappings");
    // Node ids belong to the steps read back from a saved recording, never to a device's step.
    step.remove("nodeId");
    if (step.path("meta").isObject()) {
      ObjectNode meta = (ObjectNode) step.get("meta");
      meta.remove(List.of("config", "branchId", "eachId", "childId"));
      if (meta.path("tooLarge").asBoolean(false)) {
        // Over the event limit even when slimmed: kept turned off, to be recorded again.
        meta.put("tooLarge", true);
        step.set("input", Json.obj());
        step.put("disabled", true);
      }
      String variable = StepCompiler.variableOf(step);
      if (meta.has("variable") && (variable == null || !NAME.matcher(variable).matches()
          || Set.of("start", "end").contains(variable) || variableTaken.test(variable))) {
        log.info("Dropped a value name on a step");
        meta.remove("variable");
      } else if (variable != null) {
        meta.put("variable", variable);
      }
      if (meta.path("note").isTextual()) {
        String note = meta.get("note").asText().strip();
        if (note.isEmpty()) meta.remove("note");
        else meta.put("note", note.length() > StepCompiler.MAX_NOTE ? note.substring(0, StepCompiler.MAX_NOTE) : note);
      } else {
        meta.remove("note");
      }
    }
    boolean sensitive = step.path("meta").path("sensitive").asBoolean(false);
    if (sensitive) {
      if (step.path("input").isObject()) VALUE_FIELDS.forEach(((ObjectNode) step.get("input"))::remove);
      step.putNull("secretRef");
      if (StepCompiler.secretPrompt(step)) {
        // A prompt that asked for something secret: its answer is never kept, so each run asks
        // for it, as an input the person sees in review.
        ObjectNode answer = step.putObject("mappings").putObject("promptText")
            .put("name", "dialogAnswer").put("type", "text").put("required", true).put("default", "");
        String asked = step.path("meta").path("dialog").path("message").asText("").strip();
        if (!asked.isEmpty()) answer.put("label", asked.length() > MAX_TEXT ? asked.substring(0, MAX_TEXT) : asked);
      }
    }
    return Json.write(step).length() > MAX_STEP_CHARS ? null : step;
  }

  private void deviceEdit(WebRecordingEntity recording, JsonNode data) {
    String op = data.path("op").asText("");
    // The side panel may delete, move, rename, note, and turn a typed value into an input (never
    // a password: map refuses those). Choosing a saved login stays with the person in Jizza.
    if (!Set.of("delete", "move", "relabel", "map", "update", "note", "path").contains(op)
        || !data.path("seq").isInt()) {
      log.info("Dropped an unsupported recording edit for {}", recording.getId());
      return;
    }
    Recordings.Input input = null;
    if ("map".equals(op)) {
      JsonNode in = data.path("input");
      // A null input is an unmap: the field goes back to the value it was recorded with.
      if (!(in.isObject() || in.isNull()) || !data.path("field").isTextual()) {
        log.info("Dropped a recording edit for {}: map needs a field and an input", recording.getId());
        return;
      }
      if (in.isObject()) {
        // The browser names no default, but for a kind of row a run may leave out (no
        // infants): an empty list, so runs start with none instead of the ones recorded.
        JsonNode none = in.path("default").isArray() && in.path("default").isEmpty()
            ? in.get("default") : null;
        input = new Recordings.Input(in.path("name").asText(null), in.path("type").asText(null),
            none, in.path("format").asText(null), in.path("required").asBoolean(false) ? true : null,
            in.path("label").asText(null), in.path("group").asText(null), in.path("ask").asText(null),
            in.get("options"), in.get("synonyms"),
            in.path("min").isNumber() ? in.get("min").asDouble() : null,
            in.path("max").isNumber() ? in.get("max").asDouble() : null,
            in.path("pattern").asText(null), in.path("patternHint").asText(null));
      }
    }
    List<Held> held = load(recording.getId());
    try {
      apply(held, new EditOp(op, data.get("seq").asInt(),
          data.path("toIndex").isInt() ? data.get("toIndex").asInt() : null,
          data.path("label").asText(null), data.path("field").asText(null), input, null, null,
          data.get("patch"), data.path("note").isTextual() ? data.get("note").asText() : null,
          data.get("path"), null), false);
    } catch (RuntimeException e) {
      log.info("Dropped a recording edit for {}: {}", recording.getId(), e.getMessage());
      return;
    }
    persist(recording, held);
    publish(recording, null);
  }

  // ---- edits -------------------------------------------------------------------------------

  /** One editable step: its row and the decrypted JSON, written back together. */
  private static final class Held {
    final WebRecordingStepEntity entity;
    ObjectNode node;
    boolean changed;

    Held(WebRecordingStepEntity entity, ObjectNode node) {
      this.entity = entity;
      this.node = node;
    }
  }

  private void apply(List<Held> held, EditOp op, boolean person) {
    if (op == null || op.op() == null) throw new ValidationException("An edit needs an op");
    if ("insertCheck".equals(op.op())) {
      insertCheck(held, op);
      return;
    }
    Held target = held.stream().filter(h -> h.entity.getSeq() == op.seq()).findFirst()
        .orElseThrow(() -> new ValidationException("Step " + op.seq() + " is not in this recording"));
    switch (op.op()) {
      case "delete" -> {
        target.entity.setDeleted(true);
        target.changed = true;
      }
      case "move" -> move(held, target, op.toIndex());
      case "relabel" -> {
        String label = op.label() == null ? "" : op.label().strip();
        if (label.isEmpty() || label.length() > 200) {
          throw new ValidationException("A step name can be 1 to 200 characters");
        }
        target.node.put("label", label);
        target.changed = true;
      }
      case "restore" -> {
        // Undo of a delete: the step keeps its place, so it simply shows again.
        target.entity.setDeleted(false);
        target.changed = true;
      }
      case "removeField" -> removeField(target, op.toIndex());
      case "map" -> map(held, target, op);
      case "note" -> note(target, op.note());
      case "secret" -> {
        if (!person) throw new ValidationException("Only the person chooses a saved login");
        secret(target, op.secretRef());
      }
      case "update" -> update(held, target, op.patch());
      case "accept" -> {
        // Record with Jizza: the person checked the suggested step and keeps it as it is.
        if (target.node.path("meta").path("ai").path("unmapped").asBoolean(false)) {
          throw new ValidationException("Jizza has no action for this one. Leave it out instead");
        }
        if (needsPick(target.node)) {
          throw new ValidationException("Pick this step's element on the page first, or delete it");
        }
        target.changed = true;
      }
      case "merge" -> merge(held, target);
      case "path" -> {
        ObjectNode meta = target.node.withObject("/meta");
        if (op.path() == null || op.path().isNull()) {
          meta.remove("path");
        } else {
          meta.set("path", pathOf(held, op.path(), target.entity.getSeq()));
        }
        target.changed = true;
      }
      default -> throw new ValidationException("Unknown edit '" + op.op() + "'");
    }
  }

  /**
   * A path a step may be put on: its parent, an earlier step of the recording (not the step
   * itself), and the field, value or choice it belongs to, each a short text.
   */
  private static ObjectNode pathOf(List<Held> held, JsonNode raw, int self) {
    if (!raw.isObject() || !raw.path("parent").canConvertToInt()) {
      throw new ValidationException("A path names the step it belongs to");
    }
    int parent = raw.get("parent").asInt();
    if (parent == self || held.stream().noneMatch(h -> h.entity.getSeq() == parent
        && !h.entity.isDeleted())) {
      throw new ValidationException("Step " + parent + " can't have this path");
    }
    ObjectNode path = Json.obj().put("parent", parent);
    for (String key : List.of("field", "value", "choice", "label", "id")) {
      JsonNode value = raw.get(key);
      if (value == null || value.isNull()) continue;
      String text = value.asText("").strip();
      if (text.isEmpty()) continue;
      if (value.isContainerNode() || text.length() > 200) {
        throw new ValidationException("A path's " + key + " is a text of at most 200 characters");
      }
      path.put(key, text);
    }
    if (raw.hasNonNull("on")) {
      String on = raw.get("on").asText("");
      if (!Set.of("popup", "always").contains(on)) {
        throw new ValidationException("A path runs when a popup shows or always");
      }
      path.put("on", on);
    }
    return path;
  }

  /**
   * Record a path: the steps of another recording the person made in the browser go on a path of
   * step {@code op.seq()}, after it and the steps already on its paths. That recording is used up.
   */
  private void attachRecording(Access access, WebRecordingEntity recording, List<Held> held,
                               EditOp op) {
    if (op.recordingId() == null || op.recordingId().equals(recording.getId())) {
      throw new ValidationException("Name the recording whose steps go on the path");
    }
    WebRecordingEntity other = recordings.lockById(op.recordingId())
        .filter(r -> r.getOwnerId().equals(access.userId()))
        .orElseThrow(() -> new NotFoundException("Recording", op.recordingId()));
    if (!STATUS_REVIEW.equals(other.getStatus())) {
      throw new ConflictException("That recording is not finished yet");
    }
    int parent = op.seq();
    ObjectNode raw = op.path() != null && op.path().isObject()
        ? ((ObjectNode) op.path()).deepCopy() : Json.obj();
    raw.put("parent", parent);
    ObjectNode path = pathOf(held, raw, -1);
    int at = -1;
    for (int i = 0; i < held.size(); i++) {
      Held h = held.get(i);
      if (h.entity.getSeq() == parent
          || h.node.path("meta").path("path").path("parent").asInt(-1) == parent) {
        at = i;
      }
    }
    int seq = held.stream().mapToInt(h -> h.entity.getSeq()).max().orElse(-1);
    int added = 0;
    for (Held from : load(other.getId())) {
      if (from.entity.isDeleted()) continue;
      String action = from.node.path("action").asText("");
      // Opening the page again belongs to the recording, not to the path.
      if (StepCompiler.OPEN.equals(action) || StepCompiler.CLOSE.equals(action)) continue;
      ObjectNode step = kept(from.node, name -> false);
      if (step == null) continue;
      step.put("seq", ++seq);
      step.withObject("/meta").set("path", path.deepCopy());
      WebRecordingStepEntity entity = new WebRecordingStepEntity();
      entity.setRecordingId(recording.getId());
      entity.setSeq(seq);
      Held h = new Held(entity, step);
      h.changed = true;
      held.add(++at, h);
      added++;
    }
    if (added == 0) throw new ValidationException("That recording has no steps to put on the path");
    other.setStatus(STATUS_SAVED);
    other.setUpdatedAt(Instant.now());
    recordings.save(other);
    steps.deleteAllFor(other.getId());
  }

  /**
   * Record with Jizza review: every step the person accepts or changes is marked so, and saving
   * waits until all of them are. A move or a delete says nothing about the step itself.
   */
  private static void markReviewed(List<Held> held, EditOp op) {
    if (Set.of("delete", "move", "restore", "insertCheck", "path").contains(op.op())) return;
    int seq = op.seq();
    if ("merge".equals(op.op())) {
      Held kept = held.stream().filter(h -> h.entity.getSeq() == seq).findFirst().orElse(null);
      if (kept == null) return;
      for (int i = held.indexOf(kept) + 1; i < held.size(); i++) {
        if (!held.get(i).entity.isDeleted()) {
          review(held.get(i), "edited");
          return;
        }
      }
      return;
    }
    held.stream().filter(h -> h.entity.getSeq() == seq).findFirst()
        .ifPresent(h -> review(h, "accept".equals(op.op()) ? "accepted" : "edited"));
  }

  private static void review(Held h, String state) {
    ObjectNode meta = h.node.path("meta").isObject() ? (ObjectNode) h.node.get("meta")
        : h.node.putObject("meta");
    if ("accepted".equals(state) && "edited".equals(meta.path("review").asText())) return;
    meta.put("review", state);
    h.changed = true;
  }

  /** A suggested step about something seen only in the video: it has no element until picked. */
  static boolean needsPick(JsonNode step) {
    return step.path("meta").path("ai").path("needsPick").asBoolean(false)
        && !step.path("input").path("element").isObject();
  }

  /**
   * Two steps become one only where one existing action does both: the same action on the same
   * element (a field typed twice, a list chosen twice) or two scrolls of the page. The later
   * step's values win, since that is what the person ended with.
   */
  private static void merge(List<Held> held, Held target) {
    Held next = null;
    for (int i = held.indexOf(target) + 1; i < held.size(); i++) {
      if (!held.get(i).entity.isDeleted()) {
        next = held.get(i);
        break;
      }
    }
    if (next == null) throw new ValidationException("There is no next step to merge with");
    String action = target.node.path("action").asText("");
    boolean sameAction = action.equals(next.node.path("action").asText(""))
        && target.node.path("version").asInt(1) == next.node.path("version").asInt(1);
    JsonNode a = target.node.path("input").path("element");
    JsonNode b = next.node.path("input").path("element");
    boolean sameTarget = a.isObject() && b.isObject()
        && (a.equals(b) || (a.path("label").isTextual() && a.path("label").equals(b.path("label"))));
    boolean scrolls = "browser.scroll".equals(action) && a.isMissingNode() && b.isMissingNode();
    if (!sameAction || action.startsWith("flow.") || !(sameTarget || scrolls)) {
      throw new ValidationException("These two can't be merged: no single Jizza action does both. "
          + "Merge works for the same field or list used twice in a row, or two scrolls");
    }
    ArrayNode events = Json.mapper().createArrayNode();
    target.node.path("meta").path("ai").path("events").forEach(events::add);
    next.node.path("meta").path("ai").path("events").forEach(events::add);
    if (next.node.path("meta").path("ai").isObject() && !events.isEmpty()) {
      ((ObjectNode) next.node.get("meta").get("ai")).set("events", events);
    }
    target.entity.setDeleted(true);
    target.changed = true;
    next.changed = true;
  }

  /**
   * Edit recording's step settings: turned off (kept, never run), optional (skipped when its
   * element is not there), how long a step or a condition waits, what a condition looks for, a
   * new element for the step, or a new typed value.
   */
  private void update(List<Held> held, Held target, JsonNode patch) {
    if (patch == null || !patch.isObject() || patch.isEmpty()) {
      throw new ValidationException("Say what to change");
    }
    String action = target.node.path("action").asText();
    boolean condition = StepCompiler.IF.equals(action);
    boolean control = condition || StepCompiler.END_IF.equals(action)
        || StepCompiler.ELSE.equals(action) || StepCompiler.KEEP.equals(action)
        || StepCompiler.EACH.equals(action) || StepCompiler.END_EACH.equals(action);
    ObjectNode input = target.node.path("input").isObject() ? (ObjectNode) target.node.get("input")
        : target.node.putObject("input");
    for (var it = patch.fields(); it.hasNext(); ) {
      var field = it.next();
      JsonNode value = field.getValue();
      switch (field.getKey()) {
        case "layer" -> layer(target, input, value);
        case "disabled", "optional" -> {
          if (control) throw new ValidationException("A condition can't be " + field.getKey());
          if (!value.isBoolean()) throw new ValidationException(field.getKey() + " is on or off");
          if ("disabled".equals(field.getKey()) && !value.asBoolean()
              && target.node.path("meta").path("tooLarge").asBoolean(false)) {
            throw new ValidationException("This step was too large to keep. Record it again");
          }
          if (value.asBoolean()) target.node.put(field.getKey(), true);
          else target.node.remove(field.getKey());
        }
        case "irreversible" -> {
          // Pay, Place order, Book: never sent twice without the person having checked.
          if (control) throw new ValidationException("A condition can't be marked as final");
          if (!value.isBoolean()) throw new ValidationException("irreversible is on or off");
          ObjectNode meta = target.node.path("meta").isObject() ? (ObjectNode) target.node.get("meta")
              : target.node.putObject("meta");
          if (value.asBoolean()) meta.put("irreversible", true);
          else meta.remove("irreversible");
        }
        case "poll" -> {
          if (!StepCompiler.WAIT_FOR.equals(action)) {
            throw new ValidationException("Only 'Wait until the page answers' can keep looking");
          }
          ObjectNode meta = target.node.path("meta").isObject() ? (ObjectNode) target.node.get("meta")
              : target.node.putObject("meta");
          if (value.isNull()) meta.remove("poll");
          else meta.set("poll", StepCompiler.pollRule(value));
        }
        case "transform" -> {
          // What the site asks of an uploaded picture: the browser fits it before handing it over.
          if (!"browser.uploadFile".equals(action)) {
            throw new ValidationException("Only an Upload step can fit a picture");
          }
          if (value.isNull() || value.isObject() && value.isEmpty()) input.remove("transform");
          else input.set("transform", pictureFit(value));
        }
        case "tapPicture" -> {
          // A seat map or a picture to pick from: each run shows it and the person taps.
          if (!value.isBoolean() || !value.asBoolean()) {
            throw new ValidationException("tapPicture can only be turned on");
          }
          if (!"browser.click".equals(action)) {
            throw new ValidationException("Only a click can become taps on a picture");
          }
          target.node.put("action", "browser.tapPoints");
          target.node.put("version", 1);
          for (String clickOnly : List.of("button", "modifiers", "clickCount", "offset")) {
            input.remove(clickOnly);
          }
          String label = target.node.path("label").asText("");
          if (label.startsWith("Click ")) {
            target.node.put("label", "Let me tap on " + label.substring("Click ".length()));
          }
        }
        case "download" -> {
          // A click that started a download while recording: the run clicks the same way and
          // keeps the file it gets for the next steps (and the run's result).
          if (!value.isBoolean() || !value.asBoolean()) {
            throw new ValidationException("download can only be turned on");
          }
          if (!"browser.click".equals(action)) {
            throw new ValidationException("Only a click can become a download");
          }
          target.node.put("action", "browser.download");
          target.node.put("version", 1);
          for (String clickOnly : List.of("button", "modifiers", "clickCount", "trusted")) {
            input.remove(clickOnly);
          }
          String label = target.node.path("label").asText("");
          if (label.startsWith("Click ")) {
            target.node.put("label", "Download from " + label.substring("Click ".length()));
          }
        }
        case "readAs" -> {
          if (!StepCompiler.READS_TEXT.contains(action)) {
            throw new ValidationException("Only a step that reads text can read it as a value");
          }
          ObjectNode meta = target.node.path("meta").isObject() ? (ObjectNode) target.node.get("meta")
              : target.node.putObject("meta");
          if (value.isNull() || "text".equals(value.path("as").asText(""))) meta.remove("readAs");
          else meta.set("readAs", StepCompiler.readAsRule(value));
        }
        case "outcomes" -> {
          if (!StepCompiler.WAIT_FOR.equals(action)) {
            throw new ValidationException("Only 'Wait until the page answers' has outcomes");
          }
          if (!value.isArray() || value.isEmpty() || value.size() > 8
              || Json.write(value).length() > MAX_STEP_CHARS / 2) {
            throw new ValidationException("Wait for one to eight things");
          }
          // Checked as it will be compiled: each has its own name.
          StepCompiler.waitForRules(Json.obj().set("outcomes", value.deepCopy()), Json.obj());
          input.set("outcomes", value.deepCopy());
        }
        case "timeoutMs" -> {
          if (!value.isInt() || value.asInt() < 0 || value.asInt() > 120_000) {
            throw new ValidationException("A wait is 0 to 120 seconds");
          }
          if (control && !condition) throw new ValidationException("This step does not wait");
          input.put("timeoutMs", value.asInt());
        }
        case "when" -> {
          if (!condition || !Set.of("shown", "missing", StepCompiler.WHEN_CHECK).contains(value.asText())) {
            throw new ValidationException("A condition is 'shown', 'missing' or 'check'");
          }
          if (StepCompiler.WHEN_CHECK.equals(value.asText()) && !input.path("check").isObject()
              && !patch.path("check").isObject()) {
            throw new ValidationException("Say what the condition checks");
          }
          input.put("when", value.asText());
        }
        case "check" -> {
          // What a condition on the page checks: its text, a number, the page address.
          if (!condition) throw new ValidationException("Only a condition checks what the page says");
          if (Json.write(value).length() > MAX_STEP_CHARS / 2) {
            throw new ValidationException("That check can't be used");
          }
          StepCompiler.checkCondition(value, target.node.path("label").asText(""));
          ObjectNode check = Json.obj();
          for (String key : List.of("check", "element", "text", "match", "ignoreCase", "compare", "number")) {
            if (value.hasNonNull(key)) check.set(key, value.get(key).deepCopy());
          }
          input.set("check", check);
          input.put("when", StepCompiler.WHEN_CHECK);
          // A value the check no longer has can't stay an input or a value read earlier.
          if (target.node.path("mappings") instanceof ObjectNode mappings) {
            for (String key : List.of("check.text", "check.number")) {
              if (StepCompiler.valueAt(input, key) == null) mappings.remove(key);
            }
          }
        }
        case "variable" -> variable(held, target, value);
        case "max" -> {
          if (!StepCompiler.EACH.equals(action)) throw new ValidationException("Only a loop has a most");
          if (!value.isInt() || value.asInt() < 1 || value.asInt() > StepCompiler.MAX_EACH) {
            throw new ValidationException("A loop goes through 1 to " + StepCompiler.MAX_EACH + " items");
          }
          input.put("max", value.asInt());
        }
        case "element" -> {
          if (!value.isObject() || Json.write(value).length() > MAX_STEP_CHARS / 2) {
            throw new ValidationException("That element can't be used");
          }
          if (!condition && !input.path("element").isObject()) {
            throw new ValidationException("This step has no element to change");
          }
          input.set("element", value.deepCopy());
        }
        case "value" -> {
          String path = value.path("field").asText("");
          JsonNode now = StepCompiler.valueAt(input, path);
          boolean typed = path.matches("fields\\.\\d{1,3}\\.value")
              || Set.of("text", "value", "url", "keys", "query", "item", "within.item", "date",
                  "state", "check.text", "check.number").contains(path);
          if (!typed || now == null || !now.isValueNode()) {
            throw new ValidationException("This step has no '" + path + "' value to change");
          }
          if (target.node.path("meta").path("sensitive").asBoolean(false)) {
            throw new ValidationException("A password is never kept. Choose a saved login");
          }
          JsonNode next = value.get("value");
          if (next == null || !next.isValueNode() || next.asText().length() > 10_000) {
            throw new ValidationException("That value can't be used");
          }
          int dot = path.lastIndexOf('.');
          JsonNode parent = dot < 0 ? input : StepCompiler.valueAt(input, path.substring(0, dot));
          String key = path.substring(dot + 1);
          if (parent instanceof ObjectNode object) object.set(key, next.deepCopy());
          else if (parent instanceof ArrayNode array) array.set(Integer.parseInt(key), next.deepCopy());
          JsonNode mapping = target.node.path("mappings").path(path);
          // A list choice's input stays without a default: runs choose from the page then.
          if (mapping.isObject() && !listChoice(target.node, path)) {
            ((ObjectNode) mapping).set("default", next.deepCopy());
          }
        }
        default -> throw new ValidationException("'" + field.getKey() + "' can't be changed here");
      }
    }
    target.changed = true;
  }

  private static final Set<String> LAYER_KINDS = Set.of("text", "select", "checkbox", "checkboxes",
      "radio", "date", "datepicker", "combobox", "list");

  /**
   * Edit form, from the side panel: a device layer's fields, groups and buttons as the person
   * changed them (added, removed, moved, another kind, mandatory, fixed or for each run). Values
   * that were module inputs follow their field by its id; a field taken away takes its input.
   */
  private void layer(Held target, ObjectNode input, JsonNode value) {
    if (!"browser.fillLayer".equals(target.node.path("action").asText())) {
      throw new ValidationException("Only a device layer step has a form to edit");
    }
    if (!value.isObject() || !value.path("fields").isArray() || !value.path("buttons").isArray()) {
      throw new ValidationException("A layer needs its fields and buttons");
    }
    JsonNode fields = value.get("fields");
    JsonNode buttons = value.get("buttons");
    if (fields.size() > 80) throw new ValidationException("A layer holds at most 80 fields");
    if (buttons.isEmpty() || buttons.size() > 20) {
      throw new ValidationException("A layer needs 1 to 20 buttons");
    }
    Set<String> ids = new java.util.HashSet<>();
    for (JsonNode field : fields) {
      String id = field.path("id").asText("");
      if (id.isBlank() || id.length() > 40 || !ids.add(id)) {
        throw new ValidationException("Each field needs its own id");
      }
      if (!LAYER_KINDS.contains(field.path("kind").asText(""))) {
        throw new ValidationException("'" + field.path("kind").asText("") + "' is not a kind of field");
      }
      if (!field.path("element").isObject()) {
        throw new ValidationException("Pick " + field.path("label").asText(id) + " on the page");
      }
    }
    Set<String> buttonIds = new java.util.HashSet<>();
    Set<String> names = new java.util.HashSet<>();
    for (JsonNode button : buttons) {
      String id = button.path("id").asText("");
      String name = button.path("name").asText("").strip();
      if (id.isBlank() || !buttonIds.add(id) || name.isEmpty()
          || !names.add(name.toLowerCase(java.util.Locale.ROOT))) {
        throw new ValidationException("Each button needs its own id and name");
      }
      if (!button.path("element").isObject()) {
        throw new ValidationException("Pick the " + name + " button on the page");
      }
    }
    // Module inputs are kept by field path: move each with its field's id.
    Map<String, String> oldIds = new java.util.HashMap<>();
    int at = 0;
    for (JsonNode field : input.path("fields")) oldIds.put("fields." + at++ + ".value", field.path("id").asText(""));
    Map<String, Integer> newIndex = new java.util.HashMap<>();
    at = 0;
    for (JsonNode field : fields) newIndex.put(field.path("id").asText(), at++);
    if (target.node.path("mappings").isObject()) {
      ObjectNode mappings = (ObjectNode) target.node.get("mappings");
      ObjectNode moved = Json.obj();
      mappings.fields().forEachRemaining(entry -> {
        String id = oldIds.get(entry.getKey());
        if (id == null) {
          moved.set(entry.getKey(), entry.getValue());
        } else if (newIndex.containsKey(id)) {
          moved.set("fields." + newIndex.get(id) + ".value", entry.getValue());
        }
      });
      target.node.set("mappings", moved);
    }
    ArrayNode kept = Json.mapper().createArrayNode();
    for (JsonNode field : fields) {
      ObjectNode copy = field.deepCopy();
      if (copy.path("sensitive").asBoolean(false)) copy.remove("value");
      kept.add(copy);
    }
    input.set("fields", kept);
    input.set("buttons", buttons.deepCopy());
    if (value.path("groups").isArray()) input.set("groups", value.get("groups").deepCopy());
    String button = value.path("button").asText("").strip();
    if (button.isEmpty()) input.remove("button");
    else input.put("button", button);
    if (Json.write(target.node).length() > MAX_STEP_CHARS * 4) {
      throw new ValidationException("That form is too large to keep as one step");
    }
  }

  /** A picture fit as the browser takes it: sizes in range, a format it can write. */
  static ObjectNode pictureFit(JsonNode value) {
    if (!value.isObject()) throw new ValidationException("Say how to fit the picture");
    ObjectNode fit = Json.obj();
    for (var limit : List.of(Map.entry("maxKb", 10_240), Map.entry("width", 10_000),
        Map.entry("height", 10_000))) {
      JsonNode n = value.get(limit.getKey());
      if (n == null || n.isNull()) continue;
      if (!n.canConvertToInt() || !n.isIntegralNumber() || n.asInt() < 1 || n.asInt() > limit.getValue()) {
        throw new ValidationException(limit.getKey() + " is a whole number from 1 to " + limit.getValue());
      }
      fit.put(limit.getKey(), n.asInt());
    }
    String format = value.path("format").asText("");
    if (!format.isEmpty()) {
      if (!Set.of("jpeg", "png", "webp").contains(format)) {
        throw new ValidationException("A picture can be made JPEG, PNG or WebP");
      }
      fit.put("format", format);
    }
    var known = Set.of("maxKb", "width", "height", "format");
    value.fieldNames().forEachRemaining(name -> {
      if (!known.contains(name)) throw new ValidationException("'" + name + "' is not part of fitting a picture");
    });
    if (fit.isEmpty()) throw new ValidationException("Say how to fit the picture");
    return fit;
  }

  private void move(List<Held> held, Held target, Integer toIndex) {
    if (toIndex == null || toIndex < 0) throw new ValidationException("Move needs a position");
    List<Held> live = new ArrayList<>(held.stream().filter(h -> !h.entity.isDeleted()).toList());
    live.remove(target);
    live.add(Math.min(toIndex, live.size()), target);
    List<Held> reordered = new ArrayList<>(live);
    reordered.addAll(held.stream().filter(h -> h.entity.isDeleted()).toList());
    held.clear();
    held.addAll(reordered);
    held.forEach(h -> h.changed = true);
  }

  private void map(List<Held> held, Held target, EditOp op) {
    if (op.field() == null || op.field().isBlank()) throw new ValidationException("Choose a field");
    boolean secretAnswer = StepCompiler.secretPrompt(target.node) && "promptText".equals(op.field());
    if (target.node.path("meta").path("sensitive").asBoolean(false) && !secretAnswer) {
      throw new ValidationException("A password can't become an input. Choose a saved login");
    }
    if (secretAnswer && op.input() == null) {
      throw new ValidationException("The answer to this pop-up looked secret, so each run asks for it");
    }
    ObjectNode mappings = target.node.path("mappings").isObject()
        ? (ObjectNode) target.node.get("mappings") : target.node.putObject("mappings");
    if (op.input() == null) {
      mappings.remove(op.field());
      target.changed = true;
      return;
    }
    JsonNode value = StepCompiler.valueAt(target.node.path("input"), op.field());
    if (op.input().from() != null && !op.input().from().isNull()) {
      mapFromVariable(held, target, op, mappings, value);
      return;
    }
    // A dropdown's one chosen item (items: ["Sleeper"]) is a value too; runs turn the mapped
    // text back into a list.
    // The entries of a repeated section (one per passenger) are one list input as they are.
    boolean entries = "list".equals(op.input().type()) && value != null && value.isArray()
        && "rows".equals(op.field());
    if (!entries && value != null && value.isArray() && value.size() == 1) value = value.get(0);
    if (!entries && !secretAnswer && (value == null || value.isNull() || !value.isValueNode())) {
      throw new ValidationException("This step has no '" + op.field() + "' value to turn into an input");
    }
    String name = op.input().name() == null ? "" : op.input().name().strip();
    if (!NAME.matcher(name).matches()) {
      throw new ValidationException("Input names use letters, numbers and underscores, "
          + "and start with a letter");
    }
    String type = op.input().type() == null ? "text" : op.input().type();
    if (!TYPES.contains(type)) throw new ValidationException("Unknown input type '" + type + "'");
    ObjectNode mapping = Json.obj().put("name", name).put("type", type);
    String format = op.input().format() == null ? "" : op.input().format().strip();
    if (!format.isEmpty() && ("date".equals(type) || "datetime".equals(type))) {
      if (format.length() > 40) throw new ValidationException("That date format is too long");
      mapping.put("format", format);
    }
    if (op.input().mandatory() || secretAnswer) {
      // Mandatory: no recorded value stands in for it, so each run fills it in (on the run form
      // or on the step's card, which waits for it).
      mapping.put("required", true);
      mapping.put("default", "");
    } else if (listChoice(target.node, op.field())) {
      // A choice from a list the page reads again on each run (a theatre, a showtime): the item
      // recorded is not carried as a default, so a run without a value chooses from what the
      // page lists then, never from what it listed while recording.
      mapping.put("default", "");
    } else {
      mapping.set("default", op.input().defaultValue() != null ? op.input().defaultValue() : value);
    }
    describe(mapping, op.input());
    mappings.set(op.field(), mapping);
    target.changed = true;
  }

  /**
   * A field that takes a value read earlier in the recording ("A value read earlier"): no input,
   * the step uses what the named read step found on this run.
   */
  private void mapFromVariable(List<Held> held, Held target, EditOp op, ObjectNode mappings,
                               JsonNode value) {
    JsonNode from = op.input().from();
    String variable = from.path("variable").asText("").strip();
    String key = from.path("key").asText("text");
    if (!StepCompiler.VARIABLE_KEYS.contains(key)) {
      throw new ValidationException("A value read earlier is used as its text or its value");
    }
    if (value != null && value.isArray() && value.size() == 1) value = value.get(0);
    if (value == null || !value.isValueNode()) {
      throw new ValidationException("This step has no '" + op.field() + "' value to take from a value read earlier");
    }
    boolean earlier = false;
    for (Held h : held) {
      if (h == target) break;
      if (!h.entity.isDeleted() && variable.equals(StepCompiler.variableOf(h.node))) earlier = true;
    }
    if (!earlier) throw new ValidationException("Choose a value read before this step");
    ObjectNode mapping = Json.obj();
    mapping.putObject("from").put("variable", variable).put("key", key);
    mappings.set(op.field(), mapping);
    target.changed = true;
  }

  /**
   * A name for the value a "Read text" step reads, so later steps can use it; empty takes it
   * away. Renaming it renames it where later steps use it; one still in use is not taken away.
   */
  private void variable(List<Held> held, Held target, JsonNode value) {
    if (!StepCompiler.READS_TEXT.contains(target.node.path("action").asText())) {
      throw new ValidationException("Only a step that reads text can name its value");
    }
    if (!value.isTextual()) throw new ValidationException("A value's name is text");
    String name = value.asText().strip();
    ObjectNode meta = target.node.path("meta").isObject() ? (ObjectNode) target.node.get("meta")
        : target.node.putObject("meta");
    String old = StepCompiler.variableOf(target.node);
    if (name.isEmpty()) {
      if (old != null && usedBy(held, old)) {
        throw new ValidationException("'" + old + "' is used by a later step. Change that step first");
      }
      meta.remove("variable");
      target.changed = true;
      return;
    }
    if (!NAME.matcher(name).matches() || Set.of("start", "end").contains(name)) {
      throw new ValidationException("A value's name uses letters, numbers and underscores, and "
          + "starts with a letter");
    }
    if (variableTaken(held, name, target)) {
      throw new ValidationException("Another step already reads a value named '" + name + "'");
    }
    meta.put("variable", name);
    if (old != null && !old.equals(name)) {
      for (Held h : held) {
        if (!(h.node.path("mappings") instanceof ObjectNode mappings)) continue;
        for (JsonNode mapping : mappings) {
          if (mapping.path("from") instanceof ObjectNode f && old.equals(f.path("variable").asText())) {
            f.put("variable", name);
            h.changed = true;
          }
        }
      }
    }
    target.changed = true;
  }

  private static boolean usedBy(List<Held> held, String variable) {
    for (Held h : held) {
      if (h.entity.isDeleted()) continue;
      for (JsonNode mapping : h.node.path("mappings")) {
        if (variable.equals(mapping.path("from").path("variable").asText(null))) return true;
      }
    }
    return false;
  }

  private static boolean variableTaken(List<Held> held, String name, Held except) {
    for (Held h : held) {
      if (h != except && !h.entity.isDeleted() && name.equals(StepCompiler.variableOf(h.node))) return true;
    }
    return false;
  }

  /** Whether a step already stored for the recording reads a value named {@code name}. */
  private boolean variableTaken(UUID recordingId, String name, int exceptSeq) {
    for (Held h : load(recordingId)) {
      if (h.entity.getSeq() != exceptSeq && !h.entity.isDeleted()
          && name.equals(StepCompiler.variableOf(h.node))) {
        return true;
      }
    }
    return false;
  }

  /** Why the step is there, in the person's words; empty takes it away. */
  private void note(Held target, String note) {
    String action = target.node.path("action").asText();
    if (StepCompiler.ELSE.equals(action) || StepCompiler.END_IF.equals(action)
        || StepCompiler.END_EACH.equals(action)) {
      throw new ValidationException("This step can't have a note");
    }
    String text = note == null ? "" : note.strip();
    if (text.length() > StepCompiler.MAX_NOTE) {
      throw new ValidationException("A note can be at most " + StepCompiler.MAX_NOTE + " characters");
    }
    ObjectNode meta = target.node.path("meta").isObject() ? (ObjectNode) target.node.get("meta")
        : target.node.putObject("meta");
    if (text.isEmpty()) meta.remove("note");
    else meta.put("note", text);
    target.changed = true;
  }

  /** The input of a condition the browser may send: an element to look for, or a check. */
  private static boolean conditionInput(JsonNode input) {
    if (!StepCompiler.WHEN_CHECK.equals(input.path("when").asText())) {
      return input.path("element").isObject();
    }
    JsonNode check = input.path("check");
    String kind = check.path("check").asText("");
    return check.isObject() && StepCompiler.ASSERT_CHECKS.contains(kind)
        && (StepCompiler.PAGE_CHECKS.contains(kind) || check.path("element").isObject());
  }

  static final int MAX_OPTIONS = 500;
  private static final int MAX_TEXT = 120;

  /**
   * The optional catalogue details of an input: how the run form shows it, when a run asks for it,
   * and what it accepts. Each is checked here so a run never meets a rule it cannot apply.
   */
  static void describe(ObjectNode mapping, Recordings.Input in) {
    java.util.Set<String> seen = new java.util.HashSet<>();
    putText(mapping, "label", in.label(), "label");
    putText(mapping, "group", in.group(), "group");
    if (in.ask() != null && !in.ask().isBlank()) {
      if (!Recordings.Input.ASKS.contains(in.ask())) {
        throw new ValidationException("An input is asked upFront, atStep or ifMissing, not '" + in.ask() + "'");
      }
      mapping.put("ask", in.ask());
    }
    if (in.options() != null && !in.options().isNull()) {
      if (!in.options().isArray()) throw new ValidationException("The choices of an input are a list");
      if (in.options().size() > MAX_OPTIONS) {
        throw new ValidationException("An input can have at most " + MAX_OPTIONS + " choices");
      }
      var options = mapping.putArray("options");
      for (JsonNode o : in.options()) {
        String text = o.isValueNode() ? o.asText().strip() : "";
        if (text.isEmpty() || text.length() > 200 || !seen.add(text)) continue;
        options.add(text);
      }
      if (options.isEmpty()) mapping.remove("options");
    }
    if (in.synonyms() != null && in.synonyms().isObject() && mapping.has("options")) {
      var synonyms = mapping.putObject("synonyms");
      in.synonyms().fields().forEachRemaining(e -> {
        if (synonyms.size() < MAX_OPTIONS && e.getValue().isValueNode()
            && !e.getKey().isBlank() && e.getKey().length() <= 200) {
          if (!seen.contains(e.getValue().asText().strip())) {
            throw new ValidationException("'" + e.getValue().asText() + "' is not one of the accepted values");
          }
          synonyms.put(e.getKey().strip(), e.getValue().asText().strip());
        }
      });
      if (synonyms.isEmpty()) mapping.remove("synonyms");
    }
    if (in.min() != null) mapping.put("min", in.min());
    if (in.max() != null) mapping.put("max", in.max());
    if (in.min() != null && in.max() != null && in.min() > in.max()) {
      throw new ValidationException("The smallest value can't be above the largest");
    }
    if (in.pattern() != null && !in.pattern().isBlank()) {
      if (in.pattern().length() > 300) throw new ValidationException("That pattern is too long");
      try {
        java.util.regex.Pattern.compile(in.pattern());
      } catch (java.util.regex.PatternSyntaxException e) {
        throw new ValidationException("That pattern is not valid: " + e.getDescription());
      }
      mapping.put("pattern", in.pattern());
      putText(mapping, "patternHint", in.patternHint(), "pattern hint");
    }
  }

  private static void putText(ObjectNode mapping, String key, String value, String what) {
    if (value == null || value.isBlank()) return;
    if (value.strip().length() > MAX_TEXT) throw new ValidationException("That " + what + " is too long");
    mapping.put(key, value.strip());
  }

  /** The item, or the card it is in, of a choice from a marked or mapped list. */
  static boolean listChoice(JsonNode step, String field) {
    return "browser.clickItem".equals(step.path("action").asText())
        && ("item".equals(field) || "within.item".equals(field))
        && step.path("meta").path("list").isObject();
  }

  private void secret(Held target, String secretRef) {
    String ref = secretRef == null ? "" : secretRef.strip();
    if (ref.length() > 200) throw new ValidationException("That saved login is not valid");
    boolean sensitive = target.node.path("meta").path("sensitive").asBoolean(false);
    if (ref.isEmpty()) {
      target.node.putNull("secretRef");
      // A username box gets back the text it was recorded with.
      JsonNode typed = target.node.path("meta").path("typedText");
      if (!sensitive && typed.isTextual() && target.node.path("input").isObject()) {
        ((ObjectNode) target.node.get("input")).put("text", typed.asText());
        ((ObjectNode) target.node.get("meta")).remove("typedText");
      }
    } else {
      // A username box typed from a saved login keeps its recorded text aside, for taking the
      // login off again. A password box never has any.
      JsonNode text = target.node.path("input").path("text");
      if (!sensitive && text.isTextual()) {
        if (!target.node.path("meta").isObject()) target.node.set("meta", Json.obj());
        ((ObjectNode) target.node.get("meta")).put("typedText", text.asText());
      }
      if (target.node.path("input").isObject()) {
        VALUE_FIELDS.forEach(((ObjectNode) target.node.get("input"))::remove);
      }
      if (target.node.path("mappings").isObject()) {
        VALUE_FIELDS.forEach(((ObjectNode) target.node.get("mappings"))::remove);
      }
      target.node.put("secretRef", ref);
    }
    target.changed = true;
  }

  /**
   * Removes one field from a form step ({@code input.fields}) or one column from a repeated-rows
   * step ({@code input.columns}, with that column's values dropped from every row). Mappings on
   * later form fields keep pointing at the same field: their {@code fields.N.value} keys shift.
   */
  private void removeField(Held target, Integer index) {
    if (index == null || index < 0) throw new ValidationException("Which field to remove?");
    JsonNode input = target.node.path("input");
    if (!(input instanceof ObjectNode in)) throw new ValidationException("This step has no fields");
    if (in.path("fields").isArray()) {
      ArrayNode fields = (ArrayNode) in.get("fields");
      if (index >= fields.size()) throw new ValidationException("This step has no field " + index);
      fields.remove(index);
      JsonNode mappings = target.node.path("mappings");
      if (mappings instanceof ObjectNode maps) {
        ObjectNode next = Json.obj();
        maps.fields().forEachRemaining(entry -> {
          var m = java.util.regex.Pattern.compile("^fields\\.(\\d+)\\.value$")
              .matcher(entry.getKey());
          if (!m.matches()) {
            next.set(entry.getKey(), entry.getValue());
            return;
          }
          int at = Integer.parseInt(m.group(1));
          if (at == index) return; // the removed field's input goes with it
          next.set(at > index ? "fields." + (at - 1) + ".value" : entry.getKey(),
              entry.getValue());
        });
        target.node.set("mappings", next);
      }
    } else if (in.path("columns").isArray()) {
      ArrayNode columns = (ArrayNode) in.get("columns");
      if (index >= columns.size()) throw new ValidationException("This step has no column " + index);
      String name = columns.get(index).path("name").asText("");
      columns.remove(index);
      if (in.path("rows").isArray() && !name.isEmpty()) {
        for (JsonNode row : in.get("rows")) {
          if (row instanceof ObjectNode r) r.remove(name);
        }
      }
    } else {
      throw new ValidationException("This step has no fields to remove");
    }
    target.changed = true;
  }

  private void insertCheck(List<Held> held, EditOp op) {
    Check check = op.check();
    if (check == null || !CHECKS.contains(check.action())) {
      throw new ValidationException("A check is Check the page shows, Check if element exists or Get text");
    }
    int after = -1;
    JsonNode element = null;
    String label = null;
    for (int i = 0; i < held.size(); i++) {
      Held h = held.get(i);
      if (h.entity.getSeq() == check.afterSeq()) {
        after = i;
        element = h.node.path("input").get("element");
        label = h.node.path("label").asText("the element");
      }
    }
    if (after < 0 || element == null || !element.isObject()) {
      throw new ValidationException("A check needs an earlier step that has an element");
    }
    int seq = held.stream().mapToInt(h -> h.entity.getSeq()).max().orElse(-1) + 1;
    ObjectNode step = Json.obj().put("seq", seq).put("action", check.action()).put("version", 1);
    ObjectNode input = step.putObject("input");
    input.set("element", element.deepCopy());
    if (StepCompiler.ASSERT.equals(check.action())) input.put("check", "shown");
    step.put("label", switch (check.action()) {
      case "browser.exists" -> "Check that " + label;
      case StepCompiler.ASSERT -> "Check that " + label + " is shown";
      default -> "Get text of " + label;
    });
    step.set("meta", Json.obj().put("sensitive", false));
    WebRecordingStepEntity entity = new WebRecordingStepEntity();
    entity.setRecordingId(held.get(after).entity.getRecordingId());
    entity.setSeq(seq);
    Held inserted = new Held(entity, step);
    inserted.changed = true;
    int index = after + 1;
    while (index < held.size() && held.get(index).entity.isDeleted()) index++;
    held.add(index, inserted);
    held.forEach(h -> h.changed = true);
  }

  private void persist(WebRecordingEntity recording, List<Held> held) {
    for (int i = 0; i < held.size(); i++) {
      Held h = held.get(i);
      if (!h.changed && h.entity.getPosition() == i) continue;
      h.entity.setPosition(i);
      h.entity.setStep(encryption.encryptString(Json.write(h.node)));
      steps.save(h.entity);
    }
    recording.setStepCount((int) held.stream().filter(h -> !h.entity.isDeleted()).count());
    recording.setUpdatedAt(Instant.now());
    recordings.save(recording);
  }

  // ---- state -------------------------------------------------------------------------------

  private void toReview(WebRecordingEntity recording) {
    recording.setStatus(STATUS_REVIEW);
    recording.setStoppedAt(Instant.now());
    recording.setUpdatedAt(Instant.now());
    recordings.save(recording);
    publish(recording, null);
  }

  /**
   * A recording whose command has finished without a stopped event is over: the person closed the
   * browser, or the device went away. It goes to review, or fails when nothing was captured.
   */
  @Transactional
  public void reconcile(WebRecordingEntity recording) {
    if (!STATUS_RECORDING.equals(recording.getStatus()) || recording.getCommandId() == null) return;
    DeviceCommandDto command = commands.find(recording.getCommandId()).orElse(null);
    if (command == null || !command.status().finished()) return;
    // The device's last events may still be in the queue when its command finishes.
    if (command.finishedAt() != null && command.finishedAt().isAfter(Instant.now().minus(EVENT_GRACE))) {
      return;
    }
    // Re-read under the row lock: steps may have been stored since this row was loaded.
    WebRecordingEntity held = recordings.lockById(recording.getId()).orElse(null);
    if (held == null || !STATUS_RECORDING.equals(held.getStatus())) return;
    recording = held;
    recording.setStepCount((int) steps.ordered(recording.getId()).stream().filter(s -> !s.isDeleted()).count());
    if (recording.getStepCount() == 0 && command.status() != com.jizza.engine.api.device.DeviceCommandStatus.SUCCEEDED) {
      recording.setStatus(STATUS_FAILED);
      recording.setStoppedAt(Instant.now());
      recording.setUpdatedAt(Instant.now());
      recordings.save(recording);
      publish(recording, null);
    } else {
      toReview(recording);
    }
  }

  /** Housekeeping: finished commands, discarded recordings and reviews nobody came back to. */
  @Transactional
  public void sweep(Instant now) {
    recordings.findByStatus(STATUS_RECORDING).forEach(this::reconcile);
    // A desktop recording whose command could not be sent ends when its time is up.
    for (WebRecordingEntity orphan : recordings.findByStatus(STATUS_RECORDING)) {
      if (orphan.getCommandId() == null && orphan.getUpdatedAt().isBefore(now.minus(RECORD_TIMEOUT))) {
        if (orphan.getStepCount() == 0) {
          orphan.setStatus(STATUS_FAILED);
          orphan.setStoppedAt(now);
          orphan.setUpdatedAt(now);
          recordings.save(orphan);
        } else {
          toReview(orphan);
        }
      }
    }
    for (WebRecordingEntity stale : recordings.findByStatusAndUpdatedAtBefore(
        STATUS_REVIEW, now.minus(Duration.ofDays(7)))) {
      stale.setStatus(STATUS_DISCARDED);
      stale.setUpdatedAt(now);
      recordings.save(stale);
    }
    for (WebRecordingEntity discarded : recordings.findByStatus(STATUS_DISCARDED)) {
      steps.deleteAllFor(discarded.getId());
    }
    RecordWithJizzaService rwj = jizza();
    if (rwj != null) rwj.sweep(now);
  }

  private static ObjectNode compile(WebRecordingEntity recording, List<JsonNode> live,
                                    boolean inline) {
    return compile(recording, live, inline, null, null);
  }

  private static ObjectNode compile(WebRecordingEntity recording, List<JsonNode> live,
                                    boolean inline, String name, StepCompiler.Children children) {
    if (!KIND_DESKTOP.equals(recording.getKind())) {
      return inline ? StepCompiler.compile(recording.getStartUrl(), live, true)
          : StepCompiler.compile(recording.getStartUrl(), live, name, children);
    }
    if (recording.getDeviceId() == null) {
      throw new ValidationException("The PC this was recorded on has been removed");
    }
    return StepCompiler.compileDesktop(recording.getDeviceId(), live, inline);
  }

  private WebRecordingEntity owned(Access access, UUID id) {
    return recordings.findById(id).filter(r -> r.getOwnerId().equals(access.userId()))
        .orElseThrow(() -> new NotFoundException("Recording", id));
  }

  private List<Held> load(UUID id) {
    List<Held> out = new ArrayList<>();
    for (WebRecordingStepEntity entity : steps.ordered(id)) {
      out.add(new Held(entity, (ObjectNode) Json.read(encryption.decryptString(entity.getStep()))));
    }
    return out;
  }

  private List<RecordedStep> liveAndDeleted(UUID id) {
    return toViews(load(id));
  }

  private static List<RecordedStep> toViews(List<Held> held) {
    List<RecordedStep> out = new ArrayList<>();
    for (int i = 0; i < held.size(); i++) {
      Held h = held.get(i);
      out.add(new RecordedStep(h.entity.getSeq(), i, redact(h.node), h.entity.isDeleted()));
    }
    return out;
  }

  /** Sensitive steps hold no value to begin with; this is a second line of defence. */
  private static JsonNode redact(ObjectNode step) {
    if (!step.path("meta").path("sensitive").asBoolean(false)) return step;
    ObjectNode copy = step.deepCopy();
    if (copy.path("input").isObject()) VALUE_FIELDS.forEach(((ObjectNode) copy.get("input"))::remove);
    return copy;
  }

  private Recording view(WebRecordingEntity r, String deviceName, List<RecordedStep> stepViews) {
    JsonNode imported = r.getImported() == null ? null : Json.read(r.getImported());
    RecordWithJizzaService rwj = RecordWithJizzaService.SOURCE.equals(r.getSource()) ? jizza() : null;
    return new Recording(r.getId(), r.getName(), r.getStatus(), r.getDeviceId(), deviceName,
        r.getStartUrl(), r.getStepCount(), r.getWorkflowId(), r.getUpdatedAt(), stepViews,
        r.getKind(), r.getApp(), r.getSourceWorkflowId(), r.getSourceVersion(), imported,
        r.getSource(), rwj == null ? null : rwj.statusOf(r.getId()));
  }

  private String deviceName(WebRecordingEntity r) {
    return r.getDeviceId() == null ? null
        : devices.find(r.getDeviceId()).map(DeviceDto::name).orElse(null);
  }

  private void publish(WebRecordingEntity recording, JsonNode lastStep) {
    RealtimeGateway gateway = realtime.getIfAvailable();
    if (gateway == null) return;
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("recordingId", recording.getId());
    payload.put("status", recording.getStatus());
    payload.put("stepCount", recording.getStepCount());
    if (lastStep != null) payload.put("lastStep", lastStep);
    gateway.publish(recording.getOwnerId(), TOPIC, payload);
  }

  private ReuseProfile reuseFor(SaveRequest request, ObjectNode graph, String name) {
    if (request != null && request.reuse() != null) return request.reuse();
    ArrayNode inputs = StepCompiler.inputsOf(graph);
    List<ReuseProfile.Input> declared = new ArrayList<>();
    inputs.forEach(f -> declared.add(new ReuseProfile.Input(f.path("name").asText(),
        f.path("description").asText(null), f.path("required").asBoolean(false))));
    return new ReuseProfile(name, List.of(), declared,
        new ReuseProfile.Guardrails(true, false, null, List.of(), null), null);
  }

  private void addSite(WebRecordingEntity recording, String url) {
    String host = url == null ? null : host(url);
    if (host == null) return;
    Set<String> sites = new LinkedHashSet<>(List.of(recording.getSites()));
    if (sites.size() < MAX_SITES && sites.add(host)) recording.setSites(sites.toArray(String[]::new));
  }

  private static String webUrl(String url) {
    String value = url == null ? "" : url.strip();
    try {
      URI uri = URI.create(value);
      if (("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) && uri.getHost() != null) {
        return value;
      }
    } catch (IllegalArgumentException ignored) {
      // falls through to the same message
    }
    throw new ValidationException("Start from an address that begins with http:// or https://");
  }

  private static String host(String url) {
    try {
      return URI.create(url).getHost();
    } catch (RuntimeException e) {
      return null;
    }
  }

  private static UUID uuid(String text) {
    try {
      return text == null ? null : UUID.fromString(text);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
