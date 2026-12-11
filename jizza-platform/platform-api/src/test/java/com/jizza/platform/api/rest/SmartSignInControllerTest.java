package com.jizza.platform.api.rest;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.device.DeviceAgentGateway;
import com.jizza.engine.api.error.AuthException;
import com.jizza.engine.api.security.AuthService;
import com.jizza.engine.security.session.SessionCookies;
import com.jizza.engine.security.smartsignin.SmartSignInService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/** A device still on its pairing probation cannot look at or approve a sign-in. */
class SmartSignInControllerTest {

  private final DeviceAgentGateway.Caller caller =
      new DeviceAgentGateway.Caller(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
  private SmartSignInService smartSignIn;
  private DeviceAgentGateway devices;
  private SmartSignInController controller;

  @BeforeEach
  void setUp() {
    smartSignIn = mock(SmartSignInService.class);
    devices = mock(DeviceAgentGateway.class);
    when(devices.authenticate("token")).thenReturn(caller);
    when(devices.personalOwner(caller))
        .thenReturn(Optional.of(new DeviceAgentGateway.Owned(caller.userId(), "Pixel")));
    when(devices.mayApproveSignIn(caller)).thenReturn(false);
    when(devices.verifySignature(any(), any(), any())).thenReturn(true);
    controller = new SmartSignInController(smartSignIn, mock(SessionCookies.class), devices,
        mock(AuthService.class));
  }

  @Test
  void aDeviceOnProbationCannotScan() {
    assertThatThrownBy(() -> controller.deviceScan("Bearer token",
        new SmartSignInController.Scan("code"), new MockHttpServletRequest()))
        .isInstanceOf(AuthException.class)
        .hasMessageContaining("paired recently");
    verify(smartSignIn, never()).scan(any(), any(), any());
  }

  @Test
  void aDeviceOnProbationCannotApprove() {
    assertThatThrownBy(() -> controller.deviceDecide("Bearer token",
        new SmartSignInController.DeviceDecide("code", true, "sig")))
        .isInstanceOf(AuthException.class)
        .hasMessageContaining("paired recently");
    verify(smartSignIn, never()).decide(any(), any(), anyBoolean(), any(), anyBoolean(), any(),
        any());
  }
}
