package com.jizza.platform.usecase.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.PermissionEvaluator;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.device.DeviceActionCatalog;
import com.jizza.engine.api.device.DeviceCommandDto;
import com.jizza.engine.api.device.DeviceCommands;
import com.jizza.engine.api.device.DeviceDto;
import com.jizza.engine.api.device.DeviceStatus;
import com.jizza.engine.api.device.Devices;
import com.jizza.engine.api.error.NotFoundException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** On a shared device, members see and cancel only their own commands and files (JZ-29). */
class DeviceUseCaseCommandsTest {

  private final UUID workspace = UUID.randomUUID();
  private final UUID alice = UUID.randomUUID();
  private final UUID bob = UUID.randomUUID();
  private final UUID sharedId = UUID.randomUUID();
  private final UUID bobsCommandId = UUID.randomUUID();
  private final UUID bobsFileId = UUID.randomUUID();
  private Devices devices;
  private DeviceCommands commands;
  private PermissionEvaluator permissions;
  private DeviceUseCase useCase;

  @BeforeEach
  void setUp() {
    devices = mock(Devices.class);
    commands = mock(DeviceCommands.class);
    permissions = mock(PermissionEvaluator.class);
    DeviceDto shared = mock(DeviceDto.class);
    when(shared.id()).thenReturn(sharedId);
    when(shared.workspaceId()).thenReturn(workspace);
    when(shared.ownerUserId()).thenReturn(null);
    when(shared.status()).thenReturn(DeviceStatus.ACTIVE);
    when(devices.find(sharedId)).thenReturn(Optional.of(shared));
    DeviceCommandDto bobs = mock(DeviceCommandDto.class);
    when(bobs.id()).thenReturn(bobsCommandId);
    when(bobs.deviceId()).thenReturn(sharedId);
    when(bobs.userId()).thenReturn(bob);
    when(commands.find(bobsCommandId)).thenReturn(Optional.of(bobs));
    when(devices.file(bobsFileId)).thenReturn(Optional.of(new Devices.DeviceFile(bobsFileId,
        sharedId, bobsCommandId, "shot.png", "image/png", 3, new byte[3])));
    useCase = new DeviceUseCase(devices, commands, mock(DeviceActionCatalog.class), permissions,
        mock(AuditLog.class));
  }

  @Test
  void aMemberListsOnlyTheirOwnCommandsOnASharedDevice() {
    Access access = new Access(alice, workspace);
    when(commands.recentBy(sharedId, alice, 50)).thenReturn(List.of());

    assertThat(useCase.commands(access, sharedId, 50)).isEmpty();
    verify(commands).recentBy(sharedId, alice, 50);
    verify(commands, never()).recent(any(), anyInt());
  }

  @Test
  void aMemberCannotCancelAnotherMembersCommandOrReadItsFiles() {
    Access access = new Access(alice, workspace);

    assertThatThrownBy(() -> useCase.cancelCommand(access, sharedId, bobsCommandId))
        .isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> useCase.file(access, sharedId, bobsFileId))
        .isInstanceOf(NotFoundException.class);
    verify(commands, never()).cancel(any(), any());
  }

  @Test
  void theIssuerStillSeesCancelsAndReadsTheirOwn() {
    Access access = new Access(bob, workspace);

    useCase.cancelCommand(access, sharedId, bobsCommandId);
    verify(commands).cancel(bobsCommandId, "Cancelled in Settings");
    assertThat(useCase.file(access, sharedId, bobsFileId).id()).isEqualTo(bobsFileId);
  }

  @Test
  void aDeviceManagerSeesAndCancelsEveryonesCommands() {
    when(permissions.isAllowed(alice, workspace, Permissions.DEVICE_MANAGE)).thenReturn(true);
    Access access = new Access(alice, workspace);

    useCase.commands(access, sharedId, 50);
    verify(commands).recent(sharedId, 50);
    useCase.cancelCommand(access, sharedId, bobsCommandId);
    verify(commands).cancel(bobsCommandId, "Cancelled in Settings");
    assertThat(useCase.file(access, sharedId, bobsFileId).id()).isEqualTo(bobsFileId);
  }
}
