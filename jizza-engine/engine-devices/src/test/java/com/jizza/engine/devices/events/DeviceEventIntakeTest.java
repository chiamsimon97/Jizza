package com.jizza.engine.devices.events;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.authz.PermissionEvaluator;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.enums.WorkflowStatus;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.webauto.RecordingIntake;
import com.jizza.engine.api.workflow.WorkflowEngine;
import com.jizza.engine.persistence.entity.DeviceEntity;
import com.jizza.engine.persistence.repository.DeviceRepository;
import com.jizza.engine.persistence.repository.WorkflowRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class DeviceEventIntakeTest {

  @SuppressWarnings("unchecked")
  @Test
  void recordingEventsGoToTheRecordingServiceAndNeverStartAWorkflow() {
    UUID deviceId = UUID.randomUUID();
    UUID owner = UUID.randomUUID();
    DeviceEntity device = new DeviceEntity();
    device.setId(deviceId);
    device.setName("Chrome");
    device.setStatus("active");
    device.setOwnerUserId(owner);
    DeviceRepository devices = mock(DeviceRepository.class);
    when(devices.findById(deviceId)).thenReturn(Optional.of(device));
    WorkflowRepository workflows = mock(WorkflowRepository.class);
    WorkflowEngine engine = mock(WorkflowEngine.class);
    RecordingIntake recordings = mock(RecordingIntake.class);
    ObjectProvider<WorkflowEngine> engines = mock(ObjectProvider.class);
    when(engines.getIfAvailable()).thenReturn(engine);
    ObjectProvider<RecordingIntake> intake = mock(ObjectProvider.class);
    when(intake.getIfAvailable()).thenReturn(recordings);
    var service = new DeviceEventIntake(mock(ObjectProvider.class), devices, workflows, engines,
        mock(AuditLog.class), intake, mock(ObjectProvider.class));

    var data = Json.obj().put("recordingId", UUID.randomUUID().toString());
    var payload = Json.obj().put("deviceId", deviceId.toString())
        .put("name", "browser.recording.step");
    payload.set("data", data);
    int started = service.handle(payload);

    org.assertj.core.api.Assertions.assertThat(started).isZero();
    verify(recordings).accept(deviceId, owner, "browser.recording.step", data);
    verify(workflows, never()).findByUserIdAndStatus(any(), any(WorkflowStatus.class));
    verify(engine, never()).start(any(), org.mockito.ArgumentMatchers.anyInt(), any(), any());
  }

  @SuppressWarnings("unchecked")
  @Test
  void aDesktopRecordingStartIsHandledBeforeTheAckAndItsStepsAreQueued() {
    UUID deviceId = UUID.randomUUID();
    UUID owner = UUID.randomUUID();
    DeviceEntity device = new DeviceEntity();
    device.setId(deviceId);
    device.setName("Office PC");
    device.setStatus("active");
    device.setOwnerUserId(owner);
    DeviceRepository devices = mock(DeviceRepository.class);
    when(devices.findById(deviceId)).thenReturn(Optional.of(device));
    RecordingIntake recordings = mock(RecordingIntake.class);
    ObjectProvider<RecordingIntake> intake = mock(ObjectProvider.class);
    when(intake.getIfAvailable()).thenReturn(recordings);
    com.jizza.engine.api.queue.JobQueue queue = mock(com.jizza.engine.api.queue.JobQueue.class);
    ObjectProvider<com.jizza.engine.api.queue.JobQueue> queues = mock(ObjectProvider.class);
    when(queues.getIfAvailable()).thenReturn(queue);
    var service = new DeviceEventIntake(queues, devices, mock(WorkflowRepository.class),
        mock(ObjectProvider.class), mock(AuditLog.class), intake, mock(ObjectProvider.class));

    var data = Json.obj().put("recordingId", UUID.randomUUID().toString());
    service.accept(deviceId, owner, Json.obj().put("name", "desktop.recording.started").set("data", data));
    service.accept(deviceId, owner, Json.obj().put("name", "desktop.recording.step").set("data", data));

    verify(recordings).accept(deviceId, owner, "desktop.recording.started", data);
    verify(queue).enqueue(any(), any(), any(com.fasterxml.jackson.databind.JsonNode.class));
  }

  /** A shared machine whose enroller left the account: its events start nothing and record nothing. */
  @SuppressWarnings("unchecked")
  @Test
  void aSharedMachinesEventsAreDroppedOnceItsEnrollerMayNoLongerUseTheAccountsDevices() {
    Fixture f = sharedMachine(false);

    var data = Json.obj().put("recordingId", UUID.randomUUID().toString());
    int recordingStarted = f.service.handle(event(f.deviceId, "browser.recording.step", data));
    int started = f.service.handle(event(f.deviceId, "file.added", Json.obj()));

    org.assertj.core.api.Assertions.assertThat(recordingStarted).isZero();
    org.assertj.core.api.Assertions.assertThat(started).isZero();
    verify(f.recordings, never()).accept(any(), any(), any(), any());
    verify(f.workflows, never()).findByUserIdAndStatus(any(), any(WorkflowStatus.class));
    verify(f.audit, never()).record(any(), any(), any(), any(), any(), any());
  }

  @SuppressWarnings("unchecked")
  @Test
  void aSharedMachinesEventsStillActAsItsEnrollerWhileTheyAreAMemberWhoMayUseDevices() {
    Fixture f = sharedMachine(true);

    var data = Json.obj().put("recordingId", UUID.randomUUID().toString());
    f.service.handle(event(f.deviceId, "browser.recording.step", data));

    verify(f.recordings).accept(f.deviceId, f.enroller, "browser.recording.step", data);
  }

  private record Fixture(DeviceEventIntake service, UUID deviceId, UUID enroller,
                         RecordingIntake recordings, WorkflowRepository workflows, AuditLog audit) {}

  @SuppressWarnings("unchecked")
  private static Fixture sharedMachine(boolean enrollerMayUseDevices) {
    UUID deviceId = UUID.randomUUID();
    UUID enroller = UUID.randomUUID();
    UUID workspace = UUID.randomUUID();
    DeviceEntity device = new DeviceEntity();
    device.setId(deviceId);
    device.setName("Front desk");
    device.setStatus("active");
    device.setWorkspaceId(workspace);
    device.setEnrolledBy(enroller);
    DeviceRepository devices = mock(DeviceRepository.class);
    when(devices.findById(deviceId)).thenReturn(Optional.of(device));
    WorkflowRepository workflows = mock(WorkflowRepository.class);
    ObjectProvider<WorkflowEngine> engines = mock(ObjectProvider.class);
    when(engines.getIfAvailable()).thenReturn(mock(WorkflowEngine.class));
    RecordingIntake recordings = mock(RecordingIntake.class);
    ObjectProvider<RecordingIntake> intake = mock(ObjectProvider.class);
    when(intake.getIfAvailable()).thenReturn(recordings);
    PermissionEvaluator evaluator = mock(PermissionEvaluator.class);
    when(evaluator.isAllowed(enroller, workspace, Permissions.DEVICE_USE))
        .thenReturn(enrollerMayUseDevices);
    ObjectProvider<PermissionEvaluator> permissions = mock(ObjectProvider.class);
    when(permissions.getIfAvailable()).thenReturn(evaluator);
    AuditLog audit = mock(AuditLog.class);
    var service = new DeviceEventIntake(mock(ObjectProvider.class), devices, workflows, engines,
        audit, intake, permissions);
    return new Fixture(service, deviceId, enroller, recordings, workflows, audit);
  }

  private static com.fasterxml.jackson.databind.node.ObjectNode event(
      UUID deviceId, String name, com.fasterxml.jackson.databind.JsonNode data) {
    var payload = Json.obj().put("deviceId", deviceId.toString()).put("name", name);
    payload.set("data", data);
    return payload;
  }
}
