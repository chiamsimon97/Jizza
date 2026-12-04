package com.jizza.platform.usecase.webauto;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.webauto.BrowserAgents;
import com.jizza.engine.api.webauto.DesignTimeService;
import com.jizza.engine.api.webauto.LocatorFixes;
import com.jizza.engine.api.webauto.Recordings;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Manual web-step design actions, kept behind device ownership checks in the engine ports. */
@Service
public class WebAutomationUseCase {

  private final BrowserAgents browsers;
  private final DesignTimeService designTime;
  private final Recordings recordings;
  private final LocatorFixes fixes;
  private final AuditLog audit;

  public WebAutomationUseCase(BrowserAgents browsers, DesignTimeService designTime,
                              Recordings recordings, LocatorFixes fixes, AuditLog audit) {
    this.browsers = browsers;
    this.designTime = designTime;
    this.recordings = recordings;
    this.fixes = fixes;
    this.audit = audit;
  }

  public List<BrowserAgents.Browser> browsers(Access access) {
    return browsers.list(access);
  }

  public DesignTimeService.Result testStep(Access access, UUID deviceId, String action,
                                           Integer version, JsonNode inputs) {
    DesignTimeService.Result result =
        designTime.testStep(access, deviceId, action, version, inputs);
    audit.record(access.userId(), ActorType.USER, null, "web.step_tested", action,
        Json.obj().put("deviceId", deviceId.toString()).put("status", result.status()));
    return result;
  }

  public DesignTimeService.PickStarted startPick(Access access, UUID deviceId, String sessionId,
                                                 String url, String prompt) {
    DesignTimeService.PickStarted started =
        designTime.startPick(access, deviceId, sessionId, url, prompt);
    audit.record(access.userId(), ActorType.USER, null, "web.pick_started",
        started.commandId().toString(), Json.obj().put("deviceId", deviceId.toString()));
    return started;
  }

  public DesignTimeService.PickResult pickResult(Access access, UUID commandId) {
    return designTime.pickResult(access, commandId);
  }

  public Recordings.Recording startRecording(Access access, UUID deviceId, String url, String name) {
    return startRecording(access, deviceId, url, name, false);
  }

  /** {@code withJizza}: Record with Jizza, with a video of the tab and AI suggestions after. */
  public Recordings.Recording startRecording(Access access, UUID deviceId, String url, String name,
                                             boolean withJizza) {
    Recordings.Recording started = recordings.start(access, deviceId, url, name, withJizza);
    audit.record(access.userId(), ActorType.USER, null, "web.recording_started", started.name(),
        Json.obj().put("recordingId", started.id().toString()).put("deviceId", deviceId.toString())
            .put("withJizza", withJizza));
    return started;
  }

  public Recordings.Recording editSavedRecording(Access access, UUID workflowId, UUID deviceId,
                                                 JsonNode testValues) {
    Recordings.Recording opened = recordings.openForEdit(access, workflowId, deviceId, testValues);
    audit.record(access.userId(), ActorType.USER, null, "web.recording_edit_started", opened.name(),
        Json.obj().put("recordingId", opened.id().toString())
            .put("workflowId", workflowId.toString()).put("deviceId", deviceId.toString()));
    return opened;
  }

  public List<Recordings.Linked> linkedWorkflows(Access access, UUID workflowId) {
    return recordings.linked(access, workflowId);
  }

  public List<Recordings.LinkedUpdate> updateLinkedWorkflows(Access access, UUID workflowId,
                                                             List<UUID> targets) {
    List<Recordings.LinkedUpdate> done = recordings.updateLinked(access, workflowId, targets);
    for (Recordings.LinkedUpdate update : done) {
      if (!update.updated()) continue;
      audit.record(access.userId(), ActorType.USER, null, "workflow.saved", update.name(),
          Json.obj().put("workflowId", update.workflowId().toString())
              .put("version", update.version()).put("reason", "recording inputs updated"));
    }
    return done;
  }

  public List<Recordings.Recording> recordings(Access access, Collection<String> statuses) {
    return recordings.list(access, statuses);
  }

  public Recordings.Recording recording(Access access, UUID id) {
    return recordings.get(access, id);
  }

  public Recordings.Recording editRecording(Access access, UUID id, List<Recordings.EditOp> ops) {
    return recordings.edit(access, id, ops);
  }

  public Recordings.Recording stopRecording(Access access, UUID id) {
    return recordings.stop(access, id);
  }

  public void discardRecording(Access access, UUID id) {
    recordings.discard(access, id);
    audit.record(access.userId(), ActorType.USER, null, "web.recording_discarded", id.toString(),
        Json.obj().put("recordingId", id.toString()));
  }

  public Recordings.SaveResult saveRecording(Access access, UUID id, Recordings.SaveRequest request) {
    Recordings.SaveResult saved = recordings.save(access, id, request);
    audit.record(access.userId(), ActorType.USER, null, "web.recording_saved", id.toString(),
        Json.obj().put("recordingId", id.toString()).put("workflowId", saved.workflowId().toString())
            .put("version", saved.version()));
    return saved;
  }

  /** A saved recording as a file to share, with nothing personal in it. */
  public Recordings.Exported exportRecording(Access access, UUID workflowId) {
    Recordings.Exported exported = recordings.export(access, workflowId);
    audit.record(access.userId(), ActorType.USER, null, "web.recording_exported",
        workflowId.toString(), Json.obj().put("workflowId", workflowId.toString()));
    return exported;
  }

  /** A recording file (Jizza's own, or Chrome DevTools Recorder's) made into a draft in review. */
  public Recordings.Recording importRecording(Access access, JsonNode file) {
    Recordings.Recording imported = recordings.importFile(access, file);
    audit.record(access.userId(), ActorType.USER, null, "web.recording_imported", imported.name(),
        Json.obj().put("recordingId", imported.id().toString())
            .put("from", imported.imported() == null ? null : imported.imported().path("from").asText(null))
            .put("steps", imported.stepCount()));
    return imported;
  }

  public JsonNode insertableRecording(Access access, UUID id) {
    JsonNode graph = recordings.insertable(access, id);
    audit.record(access.userId(), ActorType.USER, null, "web.recording_inserted", id.toString(),
        Json.obj().put("recordingId", id.toString()));
    return graph;
  }

  public List<LocatorFixes.Fix> fixes(Access access, String status) {
    return fixes.list(access, status);
  }

  /** Only ever on the person's word: the fix changes the workflow the step belongs to. */
  /** Applies the element the person picked on the page with {@code pickCommandId}. */
  public LocatorFixes.Applied applyPickedFix(Access access, UUID id, UUID pickCommandId) {
    DesignTimeService.PickResult picked = designTime.pickResult(access, pickCommandId);
    if (!"done".equals(picked.status()) || picked.element() == null) {
      throw new ValidationException("Pick the element on the page first");
    }
    LocatorFixes.Applied applied = fixes.applyElement(access, id, picked.element());
    audit.record(access.userId(), ActorType.USER, null, "web.fix_applied", id.toString(),
        Json.obj().put("fixId", id.toString()).put("workflowId", applied.workflowId().toString())
            .put("version", applied.version()).put("picked", pickCommandId.toString()));
    return applied;
  }

  public LocatorFixes.Applied applyFix(Access access, UUID id, int candidateIndex) {
    LocatorFixes.Applied applied = fixes.apply(access, id, candidateIndex);
    audit.record(access.userId(), ActorType.USER, null, "web.fix_applied", id.toString(),
        Json.obj().put("fixId", id.toString()).put("workflowId", applied.workflowId().toString())
            .put("version", applied.version()).put("candidate", candidateIndex));
    return applied;
  }

  public void dismissFix(Access access, UUID id) {
    fixes.dismiss(access, id);
    audit.record(access.userId(), ActorType.USER, null, "web.fix_dismissed", id.toString(),
        Json.obj().put("fixId", id.toString()));
  }
}
