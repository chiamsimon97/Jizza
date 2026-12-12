package com.jizza.engine.devices.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.crypto.EncryptionService;
import com.jizza.engine.api.device.DeviceActionCatalog;
import com.jizza.engine.api.device.DeviceAgentGateway.Caller;
import com.jizza.engine.api.dto.NotificationDto;
import com.jizza.engine.api.notification.NotificationBus;
import com.jizza.engine.api.storage.StorageProvider;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.devices.broker.CommandBroker;
import com.jizza.engine.devices.config.DeviceProperties;
import com.jizza.engine.devices.events.DeviceEventIntake;
import com.jizza.engine.devices.gateway.MessageSignatures.Verdict;
import com.jizza.engine.devices.registry.DeviceRegistryService;
import com.jizza.engine.persistence.entity.DeviceEntity;
import com.jizza.engine.persistence.repository.DeviceCommandRepository;
import com.jizza.engine.persistence.repository.DeviceFileRepository;
import com.jizza.engine.persistence.repository.DeviceLogRepository;
import com.jizza.engine.persistence.repository.DeviceRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** Device approvals follow the phone's access level and never trust a client's own biometric flag. */
class AgentGatewayApprovalsTest {

  private final UUID ownerId = UUID.randomUUID();
  private final UUID deviceId = UUID.randomUUID();
  private final UUID notificationId = UUID.randomUUID();
  private final Caller caller = new Caller(deviceId, ownerId, UUID.randomUUID());
  private DeviceEntity device;
  private NotificationBus bus;
  private MessageSignatures signatures;
  private DeviceProperties props;
  private AgentGatewayService gateway;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    device = new DeviceEntity();
    device.setOwnerUserId(ownerId);
    device.setPlatform("android");
    device.setPhoneAccess("approve");
    device.setName("Pixel");
    DeviceRepository devices = mock(DeviceRepository.class);
    when(devices.findById(deviceId)).thenReturn(Optional.of(device));

    bus = mock(NotificationBus.class);
    NotificationDto item = mock(NotificationDto.class);
    when(item.userId()).thenReturn(ownerId);
    when(bus.get(notificationId)).thenReturn(item);
    ObjectProvider<NotificationBus> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(bus);

    signatures = mock(MessageSignatures.class);
    when(signatures.check(eq(deviceId), any())).thenReturn(Verdict.ACCEPT);
    props = new DeviceProperties();
    gateway = new AgentGatewayService(mock(DeviceRegistryService.class), mock(CommandBroker.class),
        mock(DeviceEventIntake.class), mock(DeviceHub.class), mock(DeviceActionCatalog.class),
        devices, mock(DeviceCommandRepository.class), mock(DeviceFileRepository.class),
        mock(DeviceLogRepository.class), mock(StorageProvider.class),
        mock(EncryptionService.class), provider, props, signatures);
  }

  private ObjectNode approve(boolean signed) {
    ObjectNode envelope = Json.obj().put("v", 1).put("id", "m-1").put("type", "answer");
    envelope.set("body", Json.obj().put("notificationId", notificationId.toString())
        .put("decision", "approve").put("biometric", true));
    if (signed) envelope.put("sig", "c2lnbmVk");
    return envelope;
  }

  private static boolean refused(JsonNode reply) {
    return reply != null && "error".equals(reply.path("type").asText());
  }

  @Test
  void anUnsignedApprovalClaimingBiometricsIsRefused() {
    assertThat(refused(gateway.receive(caller, approve(false)))).isTrue();
    verify(bus, never()).answer(any(), any());
  }

  @Test
  void aSignedApprovalFromAnApprovePhoneIsAccepted() {
    assertThat(refused(gateway.receive(caller, approve(true)))).isFalse();
    verify(bus).answer(eq(notificationId), any());
  }

  @Test
  void aViewOnlyPhoneCannotApproveEvenWhenSigned() {
    device.setPhoneAccess("read");
    assertThat(refused(gateway.receive(caller, approve(true)))).isTrue();
    verify(bus, never()).answer(any(), any());
  }

  @Test
  void theOwnerCanLetAnOlderAppApproveUnsigned() {
    props.setAllowUnsignedAnswerApprovals(true);
    assertThat(refused(gateway.receive(caller, approve(false)))).isFalse();
    verify(bus).answer(eq(notificationId), any());
  }

  @Test
  void onlyAnApprovingPhoneMayApproveASignIn() {
    assertThat(gateway.personalOwner(caller)).isPresent();
    device.setPhoneAccess("read");
    assertThat(gateway.personalOwner(caller)).isEmpty();
    device.setPhoneAccess("full");
    device.setPlatform("browser");
    assertThat(gateway.personalOwner(caller)).isEmpty();
    device.setPlatform("macos");
    assertThat(gateway.personalOwner(caller)).isEmpty();
    device.setPlatform("ios");
    assertThat(gateway.personalOwner(caller)).isPresent();
  }
}
