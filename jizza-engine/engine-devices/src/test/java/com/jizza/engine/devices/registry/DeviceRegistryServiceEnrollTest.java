package com.jizza.engine.devices.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.crypto.EncryptionService;
import com.jizza.engine.api.device.DeviceAgentGateway;
import com.jizza.engine.api.error.AuthException;
import com.jizza.engine.api.storage.StorageProvider;
import com.jizza.engine.devices.broker.CommandBroker;
import com.jizza.engine.devices.config.DeviceProperties;
import com.jizza.engine.devices.crypto.DeviceKeys;
import com.jizza.engine.devices.crypto.ServerKeys;
import com.jizza.engine.devices.gateway.DeviceHub;
import com.jizza.engine.persistence.entity.DeviceEnrollmentTokenEntity;
import com.jizza.engine.persistence.entity.DeviceEntity;
import com.jizza.engine.persistence.entity.DevicePairingEntity;
import com.jizza.engine.persistence.entity.UserEntity;
import com.jizza.engine.persistence.entity.WorkspaceEntity;
import com.jizza.engine.persistence.repository.DeviceChallengeRepository;
import com.jizza.engine.persistence.repository.DeviceEnrollmentTokenRepository;
import com.jizza.engine.persistence.repository.DeviceFileRepository;
import com.jizza.engine.persistence.repository.DeviceKeyRepository;
import com.jizza.engine.persistence.repository.DeviceLogRepository;
import com.jizza.engine.persistence.repository.DevicePairingRepository;
import com.jizza.engine.persistence.repository.DevicePushTokenRepository;
import com.jizza.engine.persistence.repository.DeviceRepository;
import com.jizza.engine.persistence.repository.UserRepository;
import com.jizza.engine.persistence.repository.WorkspaceRepository;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** Enrolling devices: whose account they join (JZ-18), one-use codes (JZ-40), probation (JZ-03). */
class DeviceRegistryServiceEnrollTest {

  private final UUID owner = UUID.randomUUID();
  private final UUID workspace = UUID.randomUUID();
  private DeviceRepository devices;
  private DevicePairingRepository pairings;
  private DeviceEnrollmentTokenRepository tokens;
  private UserRepository users;
  private WorkspaceRepository workspaces;
  private DeviceProperties props;
  private DeviceRegistryService registry;
  private String publicKey;

  @SuppressWarnings("unchecked")
  @BeforeEach
  void setUp() throws Exception {
    devices = mock(DeviceRepository.class);
    pairings = mock(DevicePairingRepository.class);
    tokens = mock(DeviceEnrollmentTokenRepository.class);
    users = mock(UserRepository.class);
    workspaces = mock(WorkspaceRepository.class);
    when(devices.save(any())).thenAnswer(call -> {
      DeviceEntity saved = call.getArgument(0);
      if (saved.getId() == null) saved.setId(UUID.randomUUID());
      return saved;
    });
    props = new DeviceProperties();
    ServerKeys serverKeys = mock(ServerKeys.class);
    when(serverKeys.publicKey()).thenReturn("ed25519:server");
    when(serverKeys.fingerprint()).thenReturn("fp");
    registry = new DeviceRegistryService(devices, mock(DeviceKeyRepository.class), pairings, tokens,
        mock(DeviceChallengeRepository.class), mock(DevicePushTokenRepository.class),
        mock(DeviceLogRepository.class), mock(DeviceFileRepository.class), users, workspaces,
        mock(StorageProvider.class), mock(EncryptionService.class), serverKeys,
        mock(DeviceHub.class), mock(CommandBroker.class), mock(AuditLog.class),
        mock(ObjectProvider.class), props);
    publicKey = DeviceKeys.encode(KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        .getPublic());

    UserEntity user = new UserEntity();
    user.setId(owner);
    user.setEmail("owner@example.com");
    when(users.findById(owner)).thenReturn(Optional.of(user));
    WorkspaceEntity ws = new WorkspaceEntity();
    ws.setId(workspace);
    ws.setName("Acme Family");
    when(workspaces.findById(workspace)).thenReturn(Optional.of(ws));
  }

  private DeviceAgentGateway.Enrollment byCode(String code) {
    return new DeviceAgentGateway.Enrollment(code, null, publicKey, "browser", "Chrome",
        "browser", null, null, List.of(1), null);
  }

  private DeviceAgentGateway.Enrollment byToken(String token) {
    return new DeviceAgentGateway.Enrollment(null, token, publicKey, "file", "Front desk",
        "windows", null, null, List.of(1), null);
  }

  private DevicePairingEntity openPairing() {
    DevicePairingEntity pairing = new DevicePairingEntity();
    pairing.setId(UUID.randomUUID());
    pairing.setUserId(owner);
    pairing.setWorkspaceId(workspace);
    pairing.setExpiresAt(Instant.now().plus(Duration.ofMinutes(5)));
    when(pairings.findByCodeHash(anyString())).thenReturn(Optional.of(pairing));
    return pairing;
  }

  private DeviceEnrollmentTokenEntity openToken() {
    DeviceEnrollmentTokenEntity token = new DeviceEnrollmentTokenEntity();
    token.setId(UUID.randomUUID());
    token.setWorkspaceId(workspace);
    token.setCreatedBy(owner);
    token.setUsesLeft(1);
    token.setExpiresAt(Instant.now().plus(Duration.ofDays(1)));
    when(tokens.findByTokenHash(anyString())).thenReturn(Optional.of(token));
    return token;
  }

  @Test
  void theEnrollReplySaysWhoseAccountTheDeviceJoined() {
    DevicePairingEntity pairing = openPairing();
    when(pairings.redeem(eq(pairing.getId()), any())).thenReturn(1);

    DeviceAgentGateway.Enrolled enrolled = registry.enroll(byCode("12345678"), "10.0.0.1");

    assertThat(enrolled.accountName()).isEqualTo("Acme Family");
    assertThat(enrolled.accountEmail()).isEqualTo("owner@example.com");
  }

  @Test
  void aPairingCodeThatAnotherEnrollJustClaimedIsRefused() {
    DevicePairingEntity pairing = openPairing();
    when(pairings.redeem(eq(pairing.getId()), any())).thenReturn(0);

    assertThatThrownBy(() -> registry.enroll(byCode("12345678"), "10.0.0.1"))
        .isInstanceOf(AuthException.class);
    verify(devices, never()).save(any());
  }

  @Test
  void anEnrollmentTokenWhoseLastUseWasJustTakenIsRefused() {
    DeviceEnrollmentTokenEntity token = openToken();
    when(tokens.useOnce(eq(token.getId()), any())).thenReturn(0);

    assertThatThrownBy(() -> registry.enroll(byToken("tok"), "10.0.0.1"))
        .isInstanceOf(AuthException.class);
    verify(devices, never()).save(any());
  }

  @Test
  void anEnrollmentTokenUseIsTakenAtomicallyAndNotByRewritingTheCount() {
    DeviceEnrollmentTokenEntity token = openToken();
    when(tokens.useOnce(eq(token.getId()), any())).thenReturn(1);

    registry.enroll(byToken("tok"), "10.0.0.1");

    verify(tokens).useOnce(eq(token.getId()), any());
    verify(tokens, never()).save(any());
  }

  @Test
  void pairingCodesHaveAsManyDigitsAsTheSettingSays() {
    when(pairings.findByCodeHash(anyString())).thenReturn(Optional.empty());

    assertThat(registry.startPairing(owner, workspace, null).code()).matches("[0-9]{6}");
    props.setPairingCodeDigits(8);
    assertThat(registry.startPairing(owner, workspace, null).code()).matches("[0-9]{8}");
  }

  @Test
  void aNewlyPairedDeviceCannotApproveSignInsUntilItsProbationEndsOrItsOwnerConfirmsIt() {
    DeviceEntity fresh = personalDevice(Instant.now().minus(Duration.ofHours(1)));
    DeviceEntity old = personalDevice(Instant.now().minus(Duration.ofHours(25)));

    assertThat(registry.mayApproveSignIn(fresh.getId())).isFalse();
    assertThat(registry.mayApproveSignIn(old.getId())).isTrue();

    registry.confirm(fresh.getId());
    assertThat(fresh.getConfirmedAt()).isNotNull();
    assertThat(registry.mayApproveSignIn(fresh.getId())).isTrue();
  }

  @Test
  void theProbationCanBeTurnedOff() {
    props.setSignInProbation(Duration.ZERO);
    DeviceEntity fresh = personalDevice(Instant.now());

    assertThat(registry.mayApproveSignIn(fresh.getId())).isTrue();
  }

  private DeviceEntity personalDevice(Instant createdAt) {
    DeviceEntity device = new DeviceEntity();
    device.setId(UUID.randomUUID());
    device.setName("Phone");
    device.setStatus("active");
    device.setOwnerUserId(owner);
    device.setWorkspaceId(workspace);
    device.setCreatedAt(createdAt);
    when(devices.findById(device.getId())).thenReturn(Optional.of(device));
    return device;
  }

  // ── Approval keys (JZ-17) ──────────────────────────────────────────────────────

  private DeviceAgentGateway.Enrollment byCodeWithApprovalKey(String approvalKey) {
    return new DeviceAgentGateway.Enrollment("12345678", null, publicKey, "secure_enclave",
        "iPhone", "ios", null, null, List.of(1), null, approvalKey);
  }

  private DeviceEntity savedDevice() {
    var captor = org.mockito.ArgumentCaptor.forClass(DeviceEntity.class);
    verify(devices, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
    return captor.getValue();
  }

  private static String sign(java.security.PrivateKey key, String text) throws Exception {
    java.security.Signature signer = java.security.Signature.getInstance("SHA256withECDSA");
    signer.initSign(key);
    signer.update(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    return java.util.Base64.getEncoder().encodeToString(signer.sign());
  }

  private static java.security.KeyPair p256() throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
    return generator.generateKeyPair();
  }

  @Test
  void aValidApprovalKeyIsStoredAndTheReplySaysSo() throws Exception {
    DevicePairingEntity pairing = openPairing();
    when(pairings.redeem(eq(pairing.getId()), any())).thenReturn(1);
    java.security.KeyPair approval = p256();
    String offered = "p256:" + java.util.Base64.getEncoder()
        .encodeToString(approval.getPublic().getEncoded());

    DeviceAgentGateway.Enrolled enrolled = registry.enroll(byCodeWithApprovalKey(offered), "10.0.0.1");

    assertThat(enrolled.approvalKeyRegistered()).isTrue();
    assertThat(savedDevice().getApprovalPublicKey()).isEqualTo(offered);
  }

  @Test
  void anInvalidOrMissingApprovalKeyIsNotRegisteredButPairingStillWorks() throws Exception {
    when(pairings.redeem(any(), any())).thenReturn(1);

    openPairing();
    assertThat(registry.enroll(byCodeWithApprovalKey("p256:bm90IGEga2V5"), "10.0.0.1")
        .approvalKeyRegistered()).isFalse();
    openPairing();
    assertThat(registry.enroll(byCodeWithApprovalKey(publicKey), "10.0.0.1") // an Ed25519 key
        .approvalKeyRegistered()).isFalse();
    openPairing();
    assertThat(registry.enroll(byCode("12345678"), "10.0.0.1").approvalKeyRegistered()).isFalse();
    assertThat(savedDevice().getApprovalPublicKey()).isNull();
  }

  @Test
  void aSmartSignInDecisionVerifiesOnlyAgainstTheApprovalKey() throws Exception {
    java.security.KeyPair approval = p256();
    java.security.KeyPair other = p256();
    DeviceEntity phone = personalDevice(Instant.now().minus(Duration.ofDays(2)));
    phone.setApprovalPublicKey("p256:" + java.util.Base64.getEncoder()
        .encodeToString(approval.getPublic().getEncoded()));
    String text = "jizza-smart-sign-in:v1:abc:approve";

    assertThat(registry.hasApprovalKey(phone.getId())).isTrue();
    assertThat(registry.verifyApproval(phone.getId(), text, sign(approval.getPrivate(), text)))
        .isTrue();
    assertThat(registry.verifyApproval(phone.getId(), text, sign(other.getPrivate(), text)))
        .isFalse();
    assertThat(registry.verifyApproval(phone.getId(), "jizza-smart-sign-in:v1:abc:deny",
        sign(approval.getPrivate(), text))).isFalse();
  }

  @Test
  void aDeviceWithoutAnApprovalKeyNeverPassesTheApprovalCheck() throws Exception {
    java.security.KeyPair approval = p256();
    DeviceEntity phone = personalDevice(Instant.now().minus(Duration.ofDays(2)));
    String text = "jizza-smart-sign-in:v1:abc:approve";

    assertThat(registry.hasApprovalKey(phone.getId())).isFalse();
    assertThat(registry.verifyApproval(phone.getId(), text, sign(approval.getPrivate(), text)))
        .isFalse();
  }
}
