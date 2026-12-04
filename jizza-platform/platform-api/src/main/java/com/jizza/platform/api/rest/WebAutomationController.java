package com.jizza.platform.api.rest;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.util.RequiresPermission;
import com.jizza.engine.api.webauto.BrowserAgents;
import com.jizza.engine.api.webauto.DesignTimeService;
import com.jizza.engine.api.webauto.LocatorFixes;
import com.jizza.engine.api.webauto.Recordings;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.usecase.webauto.WebAutomationUseCase;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Design-time browser discovery and literal step testing for the workflow builder. */
@RestController
@RequestMapping("/api/web")
public class WebAutomationController {

  public record TestStepRequest(UUID deviceId, String action, Integer version, JsonNode inputs) {}

  public record PickRequest(UUID deviceId, String sessionId, String url, String prompt) {}

  public record StartRecordingRequest(UUID deviceId, String url, String name, Boolean withJizza) {}

  public record EditStepsRequest(List<Recordings.EditOp> ops) {}

  /** Edit recording: the saved recording, the browser to edit it in, and test values. */
  public record EditSavedRequest(UUID workflowId, UUID deviceId, JsonNode testValues) {}

  public record UpdateLinkedRequest(List<UUID> workflowIds) {}

  /** One of the suggestions by index, or the person's own pick on the page. */
  public record ApplyFixRequest(Integer candidateIndex, UUID pickCommandId) {}

  private final WebAutomationUseCase web;

  public WebAutomationController(WebAutomationUseCase web) {
    this.web = web;
  }

  @RequiresPermission(Permissions.DEVICE_VIEW)
  @GetMapping("/browsers")
  public List<BrowserAgents.Browser> browsers() {
    return web.browsers(CurrentWorkspace.access());
  }

  @RequiresPermission(Permissions.DEVICE_USE)
  @PostMapping("/test-step")
  public DesignTimeService.Result testStep(@RequestBody TestStepRequest request) {
    return web.testStep(CurrentWorkspace.access(), request.deviceId(), request.action(),
        request.version(), request.inputs());
  }

  @RequiresPermission(Permissions.DEVICE_USE)
  @PostMapping("/pick")
  public DesignTimeService.PickStarted pick(@RequestBody PickRequest request) {
    return web.startPick(CurrentWorkspace.access(), request.deviceId(), request.sessionId(),
        request.url(), request.prompt());
  }

  @RequiresPermission(Permissions.DEVICE_VIEW)
  @GetMapping("/pick/{commandId}")
  public DesignTimeService.PickResult pickResult(@PathVariable UUID commandId) {
    return web.pickResult(CurrentWorkspace.access(), commandId);
  }

  @RequiresPermission(Permissions.DEVICE_USE)
  @PostMapping("/recordings")
  public Recordings.Recording startRecording(@RequestBody StartRecordingRequest request) {
    return web.startRecording(CurrentWorkspace.access(), request.deviceId(), request.url(),
        request.name(), Boolean.TRUE.equals(request.withJizza()));
  }

  @RequiresPermission(Permissions.DEVICE_USE)
  @PostMapping("/recordings/edit")
  public Recordings.Recording editSavedRecording(@RequestBody EditSavedRequest request) {
    if (request == null || request.workflowId() == null || request.deviceId() == null) {
      throw new ValidationException("Choose the recording and the browser to edit it in");
    }
    return web.editSavedRecording(CurrentWorkspace.access(), request.workflowId(),
        request.deviceId(), request.testValues());
  }

  /**
   * A saved recording as a file ({@code <name>.jizza.json}) to share or keep: its steps and inputs,
   * with nothing personal in it.
   */
  @RequiresPermission(Permissions.DEVICE_VIEW)
  @GetMapping("/recordings/export/{workflowId}")
  public ResponseEntity<byte[]> exportRecording(@PathVariable UUID workflowId) {
    Recordings.Exported exported = web.exportRecording(CurrentWorkspace.access(), workflowId);
    byte[] body;
    try {
      body = Json.mapper().writerWithDefaultPrettyPrinter().writeValueAsBytes(exported.file());
    } catch (java.io.IOException e) {
      throw new IllegalStateException("The recording could not be written as a file", e);
    }
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_JSON)
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
            .filename(exported.fileName(), StandardCharsets.UTF_8).build().toString())
        .body(body);
  }

  /**
   * A recording file made into a draft to review: a Jizza recording file or a Chrome DevTools
   * Recorder recording (JSON, at most 1 MB). No browser is needed for it.
   */
  @RequiresPermission(Permissions.DEVICE_USE)
  @PostMapping("/recordings/import")
  public Recordings.Recording importRecording(HttpServletRequest request) throws java.io.IOException {
    int max = RecordingFiles.MAX_BYTES;
    if (request.getContentLengthLong() > max) throw RecordingFiles.tooLarge();
    byte[] body = request.getInputStream().readNBytes(max + 1);
    if (body.length > max) throw RecordingFiles.tooLarge();
    if (body.length == 0) throw new ValidationException("Choose a recording file to import");
    JsonNode file;
    try {
      file = Json.mapper().readTree(body);
    } catch (java.io.IOException e) {
      throw new ValidationException("This file is not JSON, so it can't be a recording");
    }
    if (file == null || !file.isObject()) {
      throw new ValidationException("This file is not a recording: it holds no steps");
    }
    return web.importRecording(CurrentWorkspace.access(), file);
  }

  /** The limits on an imported recording file. */
  static final class RecordingFiles {
    static final int MAX_BYTES = 1024 * 1024;

    private RecordingFiles() {}

    static ValidationException tooLarge() {
      return new ValidationException("A recording file can be at most 1 MB");
    }
  }

  /** The workflows that run a saved recording as a step. */
  @RequiresPermission(Permissions.DEVICE_VIEW)
  @GetMapping("/recordings/linked/{workflowId}")
  public List<Recordings.Linked> linkedWorkflows(@PathVariable UUID workflowId) {
    return web.linkedWorkflows(CurrentWorkspace.access(), workflowId);
  }

  @RequiresPermission(Permissions.DEVICE_USE)
  @PostMapping("/recordings/linked/{workflowId}/update")
  public List<Recordings.LinkedUpdate> updateLinkedWorkflows(@PathVariable UUID workflowId,
                                                             @RequestBody UpdateLinkedRequest request) {
    return web.updateLinkedWorkflows(CurrentWorkspace.access(), workflowId,
        request == null ? List.of() : request.workflowIds());
  }

  @RequiresPermission(Permissions.DEVICE_VIEW)
  @GetMapping("/recordings")
  public List<Recordings.Recording> recordings(@RequestParam(required = false) List<String> status) {
    return web.recordings(CurrentWorkspace.access(), status);
  }

  @RequiresPermission(Permissions.DEVICE_VIEW)
  @GetMapping("/recordings/{id}")
  public Recordings.Recording recording(@PathVariable UUID id) {
    return web.recording(CurrentWorkspace.access(), id);
  }

  @RequiresPermission(Permissions.DEVICE_USE)
  @PatchMapping("/recordings/{id}/steps")
  public Recordings.Recording editSteps(@PathVariable UUID id, @RequestBody EditStepsRequest request) {
    return web.editRecording(CurrentWorkspace.access(), id, request.ops());
  }

  @RequiresPermission(Permissions.DEVICE_USE)
  @PostMapping("/recordings/{id}/stop")
  public Recordings.Recording stopRecording(@PathVariable UUID id) {
    return web.stopRecording(CurrentWorkspace.access(), id);
  }

  @RequiresPermission(Permissions.DEVICE_USE)
  @DeleteMapping("/recordings/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void discardRecording(@PathVariable UUID id) {
    web.discardRecording(CurrentWorkspace.access(), id);
  }

  @RequiresPermission(Permissions.DEVICE_USE)
  @PostMapping("/recordings/{id}/save")
  public Recordings.SaveResult saveRecording(@PathVariable UUID id,
                                             @RequestBody Recordings.SaveRequest request) {
    return web.saveRecording(CurrentWorkspace.access(), id, request);
  }

  /** Steps for a workflow being built; not in the saved-module routes above. */
  @RequiresPermission(Permissions.DEVICE_USE)
  @PostMapping("/recordings/{id}/insert")
  public JsonNode insertRecording(@PathVariable UUID id) {
    return web.insertableRecording(CurrentWorkspace.access(), id);
  }

  @RequiresPermission(Permissions.DEVICE_VIEW)
  @GetMapping("/fixes")
  public List<LocatorFixes.Fix> fixes(@RequestParam(required = false) String status) {
    return web.fixes(CurrentWorkspace.access(), status);
  }

  @RequiresPermission(Permissions.DEVICE_USE)
  @PostMapping("/fixes/{id}/apply")
  public LocatorFixes.Applied applyFix(@PathVariable UUID id,
                                       @RequestBody(required = false) ApplyFixRequest request) {
    if (request != null && request.pickCommandId() != null) {
      return web.applyPickedFix(CurrentWorkspace.access(), id, request.pickCommandId());
    }
    if (request == null || request.candidateIndex() == null) {
      throw new ValidationException("Choose which suggestion to use");
    }
    return web.applyFix(CurrentWorkspace.access(), id, request.candidateIndex());
  }

  @RequiresPermission(Permissions.DEVICE_USE)
  @PostMapping("/fixes/{id}/dismiss")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void dismissFix(@PathVariable UUID id) {
    web.dismissFix(CurrentWorkspace.access(), id);
  }
}
