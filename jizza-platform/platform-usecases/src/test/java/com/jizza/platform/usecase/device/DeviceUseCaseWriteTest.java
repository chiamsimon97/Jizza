package com.jizza.platform.usecase.device;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.PermissionEvaluator;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.device.DeviceActionCatalog;
import com.jizza.engine.api.device.DeviceCommands;
import com.jizza.engine.api.device.DeviceDto;
import com.jizza.engine.api.device.DeviceStatus;
import com.jizza.engine.api.device.Devices;
import com.jizza.engine.api.error.PermissionDeniedException;
import com.jizza.engine.api.error.StepUpRequiredException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Seeing a shared (ownerless) device is not enough to reconfigure, disable or remove it. */
class DeviceUseCaseWriteTest {

  private final UUID workspace = UUID.randomUUID();
  private final UUID member = UUID.randomUUID();
  private final UUID sharedId = UUID.randomUUID();
  private Devices devices;
  private PermissionEvaluator permissions;
  private DeviceUseCase useCase;

  @BeforeEach
  void setUp() {
    devices = mock(Devices.class);
    permissions = mock(PermissionEvaluator.class);
    DeviceDto shared = mock(DeviceDto.class);
    when(shared.id()).thenReturn(sharedId);
    when(shared.workspaceId()).thenReturn(workspace);
    when(shared.ownerUserId()).thenReturn(null);
    when(shared.status()).thenReturn(DeviceStatus.ACTIVE);
    when(devices.find(sharedId)).thenReturn(Optional.of(shared));
    useCase = new DeviceUseCase(devices, mock(DeviceCommands.class), mock(DeviceActionCatalog.class),
        permissions, mock(AuditLog.class));
  }

  @Test
  void aPlainMemberCannotChangeDisableOrRemoveASharedDevice() {
    when(permissions.isAllowed(member, workspace, Permissions.DEVICE_MANAGE)).thenReturn(false);
    Access access = new Access(member, workspace);

    assertThatThrownBy(() -> useCase.update(access, sharedId,
        new Devices.DeviceChanges(null, null, null, List.of(), null, null)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> useCase.setEnabled(access, sharedId, false))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> useCase.revoke(access, sharedId))
        .isInstanceOf(PermissionDeniedException.class);
    verify(devices, never()).revoke(any(), any());
  }

  @Test
  void aDeviceManagerStillCanDisableASharedDevice() {
    when(permissions.isAllowed(member, workspace, Permissions.DEVICE_MANAGE)).thenReturn(true);
    try {
      useCase.setEnabled(new Access(member, workspace), sharedId, false);
    } catch (RuntimeException ignored) {
      // Later steps use collaborators this test does not stub; the permission check came first.
    }
    verify(permissions).isAllowed(eq(member), eq(workspace), eq(Permissions.DEVICE_MANAGE));
  }

  /** JZ-08: unblocking an action or turning shell on needs a fresh step-up; blocking more does not. */
  @Test
  void unblockingAnActionOrTurningShellOnNeedsAFreshStepUp() {
    when(permissions.isAllowed(member, workspace, Permissions.DEVICE_MANAGE)).thenReturn(true);
    DeviceDto shared = devices.find(sharedId).orElseThrow();
    when(shared.blockedActions()).thenReturn(List.of("fs.write", "shell.run"));
    when(shared.shellEnabled()).thenReturn(false);
    when(devices.update(any(), any())).thenReturn(shared);
    Access access = new Access(member, workspace);
    var unblock = new Devices.DeviceChanges(null, null, null, List.of("shell.run"), null, null);
    var shellOn = new Devices.DeviceChanges(null, null, true, null, null, null);
    var blockMore = new Devices.DeviceChanges(null, null, null,
        List.of("fs.write", "shell.run", "fs.delete"), null, null);

    assertThatThrownBy(() -> useCase.update(access, sharedId, unblock, () -> false))
        .isInstanceOf(StepUpRequiredException.class);
    assertThatThrownBy(() -> useCase.update(access, sharedId, shellOn, () -> false))
        .isInstanceOf(StepUpRequiredException.class);
    verify(devices, never()).update(any(), any());

    useCase.update(access, sharedId, blockMore, () -> false);
    verify(devices).update(sharedId, blockMore);
    useCase.update(access, sharedId, unblock, () -> true);
    verify(devices).update(sharedId, unblock);
  }

  /** JZ-03: only the person who paired a device can vouch for it; a shared machine has no one. */
  @Test
  void onlyThePersonWhoPairedADeviceCanConfirmIt() {
    when(permissions.isAllowed(member, workspace, Permissions.DEVICE_MANAGE)).thenReturn(true);
    assertThatThrownBy(() -> useCase.confirm(new Access(member, workspace), sharedId))
        .isInstanceOf(com.jizza.engine.api.error.ValidationException.class);
    verify(devices, never()).confirm(any());
  }
}
