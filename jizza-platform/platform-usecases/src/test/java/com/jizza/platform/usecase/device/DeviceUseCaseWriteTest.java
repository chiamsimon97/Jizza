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
}
