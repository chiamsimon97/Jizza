package com.jizza.engine.security.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.crypto.EncryptionService;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.enums.UserStatus;
import com.jizza.engine.api.error.AuthException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.persistence.entity.SessionEntity;
import com.jizza.engine.persistence.entity.UserEntity;
import com.jizza.engine.persistence.repository.PasswordResetTokenRepository;
import com.jizza.engine.persistence.repository.UserRepository;
import com.jizza.engine.security.config.SecurityProperties;
import com.jizza.engine.security.mfa.TotpService;
import com.jizza.engine.security.password.BreachedPasswordChecker;
import com.jizza.engine.security.password.PasswordPolicy;
import com.jizza.engine.security.session.PendingMfaStore;
import com.jizza.engine.security.session.SessionService;
import com.jizza.engine.security.throttle.LoginThrottle;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DefaultAuthServiceTest {

  private static final String PASSWORD = "Correct-Horse-92";

  @Mock private UserRepository users;
  @Mock private PasswordResetTokenRepository resetTokens;
  @Mock private SessionService sessions;
  @Mock private AuditLog audit;
  @Mock private org.springframework.context.ApplicationEventPublisher events;
  @Mock private com.jizza.engine.persistence.repository.MfaRecoveryCodeRepository codeRepository;
  @Mock private com.jizza.engine.security.alerts.SecurityAlerts alerts;
  @Mock private com.jizza.engine.api.workspace.WorkspaceDirectory workspaces;

  /** What the mocked recovery-code repository holds. */
  private final java.util.List<com.jizza.engine.persistence.entity.MfaRecoveryCodeEntity> storedCodes =
      new java.util.ArrayList<>();

  private DefaultAuthService auth;
  private SecurityProperties props;
  private TotpService totp;
  private UserEntity user;

  /** Runs the callback inline: the unit test has no real transaction to manage. */
  private static org.springframework.transaction.PlatformTransactionManager transactionManager() {
    return new org.springframework.transaction.support.AbstractPlatformTransactionManager() {
      @Override protected Object doGetTransaction() { return new Object(); }
      @Override protected void doBegin(Object transaction,
          org.springframework.transaction.TransactionDefinition definition) { }
      @Override protected void doCommit(
          org.springframework.transaction.support.DefaultTransactionStatus status) { }
      @Override protected void doRollback(
          org.springframework.transaction.support.DefaultTransactionStatus status) { }
    };
  }

  /** Reversible stand-in for Argon2; the real encoder is verified separately and is slow by design. */
  private static final PasswordEncoder ENCODER = new PasswordEncoder() {
    @Override public String encode(CharSequence raw) { return "enc:" + raw; }
    @Override public boolean matches(CharSequence raw, String encoded) {
      return encoded != null && encoded.equals("enc:" + raw);
    }
  };

  /** Identity "encryption" so the MFA secret can be asserted without a key provider. */
  private static final EncryptionService PLAIN = new EncryptionService() {
    @Override public byte[] encrypt(byte[] plain) { return plain; }
    @Override public byte[] decrypt(byte[] ct) { return ct; }
  };

  @BeforeEach
  void setUp() {
    props = new SecurityProperties();
    props.getLockout().setMaxFailedAttempts(3);
    props.getLockout().setLockoutDuration(Duration.ofMinutes(15));
    totp = new TotpService(props);

    auth = new DefaultAuthService(users, resetTokens, ENCODER, new PasswordPolicy(new BreachedPasswordChecker()),
        totp, sessions, new PendingMfaStore(), new LoginThrottle(props), PLAIN, audit, props,
        events, new LoginAttempts(users, audit, props), transactionManager(),
        new com.jizza.engine.security.mfa.RecoveryCodes(codeRepository, props), alerts, workspaces);

    when(codeRepository.save(any())).thenAnswer(inv -> {
      com.jizza.engine.persistence.entity.MfaRecoveryCodeEntity c = inv.getArgument(0);
      if (c.getId() == null) c.setId(UUID.randomUUID());
      storedCodes.add(c);
      return c;
    });
    when(codeRepository.markUsed(any(), any())).thenAnswer(inv -> storedCodes.stream()
        .filter(c -> c.getId().equals(inv.getArgument(0)) && c.getUsedAt() == null)
        .findFirst().map(c -> {
          c.setUsedAt(inv.getArgument(1));
          return 1;
        }).orElse(0));
    // The database's conditional updates: a later step, or an unused token, is accepted.
    when(users.advanceMfaStep(any(), org.mockito.ArgumentMatchers.anyLong())).thenAnswer(inv ->
        user.getMfaLastStep() == null || user.getMfaLastStep() < (long) inv.getArgument(1) ? 1 : 0);
    when(resetTokens.markUsed(any())).thenReturn(1);
    when(codeRepository.deleteAllForUser(any())).thenAnswer(inv -> {
      storedCodes.clear();
      return 0;
    });
    when(codeRepository.findByUserIdAndCodeHashAndUsedAtIsNull(any(), any())).thenAnswer(inv ->
        storedCodes.stream()
            .filter(c -> c.getCodeHash().equals(inv.getArgument(1)) && c.getUsedAt() == null)
            .findFirst());
    when(codeRepository.countByUserIdAndUsedAtIsNull(any())).thenAnswer(inv ->
        storedCodes.stream().filter(c -> c.getUsedAt() == null).count());

    user = new UserEntity();
    user.setId(UUID.randomUUID());
    user.setEmail("owner@jizza.local");
    user.setPasswordHash(ENCODER.encode(PASSWORD));
    user.setStatus(UserStatus.ACTIVE);

    when(users.findByEmailIgnoreCase("owner@jizza.local")).thenReturn(Optional.of(user));
    when(users.findById(user.getId())).thenReturn(Optional.of(user));
    when(users.save(any(UserEntity.class))).thenAnswer(inv -> inv.getArgument(0));
    when(workspaces.personalWorkspaceOf(any())).thenReturn(UUID.randomUUID());
    when(sessions.create(any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean(), any()))
        .thenAnswer(inv -> {
          SessionEntity s = new SessionEntity();
          s.setId(UUID.randomUUID());
          s.setUserId(inv.getArgument(0));
          s.setMfaSatisfied(inv.getArgument(3));
          return new com.jizza.engine.security.session.IssuedSession(s, "token-" + s.getId());
        });
  }

  @Test
  void registeringEnforcesThePasswordPolicy() {
    when(users.existsByEmailIgnoreCase(any())).thenReturn(false);
    assertThatThrownBy(() -> auth.register("new@jizza.local", "short"))
        .isInstanceOf(ValidationException.class);
    verify(users, never()).save(any());
  }

  @Test
  void registrationAnnouncesTheNewUserSoOtherModulesCanProvisionIt() {
    when(users.existsByEmailIgnoreCase(any())).thenReturn(false);
    when(users.save(any(UserEntity.class))).thenAnswer(inv -> {
      UserEntity saved = inv.getArgument(0);
      saved.setId(UUID.randomUUID());
      return saved;
    });

    auth.register("new@jizza.local", "Correct-Horse-92");

    verify(events).publishEvent(org.mockito.ArgumentMatchers
        .any(com.jizza.engine.api.event.UserRegistered.class));
  }

  @Test
  void aNewAccountWaitsForItsEmailToBeConfirmedBeforeInvitationsReachIt() {
    EmailVerificationService verification = org.mockito.Mockito.mock(EmailVerificationService.class);
    auth.setEmailVerification(verification);
    when(users.existsByEmailIgnoreCase(any())).thenReturn(false);
    when(users.save(any(UserEntity.class))).thenAnswer(inv -> {
      UserEntity saved = inv.getArgument(0);
      if (saved.getId() == null) saved.setId(UUID.randomUUID());
      return saved;
    });

    UUID id = auth.register("new@jizza.local", "Correct-Horse-92");

    verify(workspaces, never()).linkPendingInvitations(any(), any());
    verify(verification).onRegistered(id, false);
  }

  @Test
  void signingUpWithATakenAddressLooksLikeSuccessAndTellsTheOwner() {
    props.getRegistration().setAllowAdditionalUsers(true);
    UUID result = auth.register("OWNER@jizza.local".toLowerCase(), "Correct-Horse-92");
    assertThat(result).isNull();
    verify(users, never()).save(any());
    verify(alerts, org.mockito.Mockito.timeout(2000)).alert(eq(user.getId()), eq(user.getEmail()),
        eq("Someone tried to sign up with your address"), any());
  }

  @Test
  void aPasswordHashedWithWeakerArgon2SettingsIsRehashedAtSignIn() {
    var weak = new org.springframework.security.crypto.argon2.Argon2PasswordEncoder(16, 32, 1, 4096, 1);
    var current = org.springframework.security.crypto.argon2.Argon2PasswordEncoder
        .defaultsForSpringSecurity_v5_8();
    String old = weak.encode(PASSWORD);
    assertThat(current.upgradeEncoding(old)).isTrue();
    assertThat(current.upgradeEncoding(current.encode(PASSWORD))).isFalse();

    // The service asks the encoder and stores a fresh hash when it says so.
    PasswordEncoder upgrading = org.mockito.Mockito.spy(ENCODER);
    org.mockito.Mockito.doReturn(true).when(upgrading).upgradeEncoding(any());
    org.springframework.test.util.ReflectionTestUtils.setField(auth, "passwordEncoder", upgrading);
    user.setPasswordHash("enc:" + PASSWORD + "");
    auth.login(user.getEmail(), PASSWORD, "test", null, "k");
    verify(upgrading).encode(PASSWORD);
  }

  @Test
  void anOrderPasswordUnlocksNothingElse() {
    UUID sessionId = UUID.randomUUID();
    auth.confirmPassword(user.getId(), sessionId, PASSWORD);
    verify(sessions, never()).markStepUp(any());
    verify(sessions, never()).markStepUp(any(), any());
    assertThatThrownBy(() -> auth.confirmPassword(user.getId(), sessionId, "wrong"))
        .isInstanceOf(AuthException.class);
    verify(sessions).recordStepUpFailure(sessionId);
  }

  @Test
  void logsInWithoutMfaAndIssuesASession() {
    var result = auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");
    assertThat(result.mfaRequired()).isFalse();
    assertThat(result.sessionId()).isNotNull();
    verify(audit).record(eq(user.getId()), eq(ActorType.USER), any(), eq("auth.login.success"),
        any(), any());
  }

  @Test
  void withMfaEnabledLoginStopsShortOfASession() {
    enableMfa();
    var result = auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");
    assertThat(result.mfaRequired()).isTrue();
    assertThat(result.sessionId()).isNull();
    assertThat(result.mfaToken()).isNotBlank();
    verify(sessions, never()).create(any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean());
  }

  @Test
  void aValidTotpCodeCompletesTheSecondFactor() {
    String secret = enableMfa();
    var pending = auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");

    String code = totp.code(secret, Instant.now().getEpochSecond());
    var result = auth.verifyMfa(pending.mfaToken(), code, "Firefox", null, "1.2.3.4");

    assertThat(result.sessionId()).isNotNull();
    verify(audit).record(eq(user.getId()), eq(ActorType.USER), any(), eq("auth.mfa.verified"),
        any(), any());
  }

  @Test
  void aWrongTotpCodeIsRejectedAndTheTokenIsBurned() {
    enableMfa();
    var pending = auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");

    assertThatThrownBy(() -> auth.verifyMfa(pending.mfaToken(), "000000", "Firefox", null, "1.2.3.4"))
        .isInstanceOf(AuthException.class);
    assertThatThrownBy(() -> auth.verifyMfa(pending.mfaToken(), "000000", "Firefox", null, "1.2.3.4"))
        .hasMessageContaining("expired");
  }

  @Test
  void wrongCodesLockTheAccountEvenWhenEachFollowsTheCorrectPassword() {
    String secret = enableMfa();
    for (int attempt = 0; attempt < 3; attempt++) {
      var pending = auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");
      assertThatThrownBy(() -> auth.verifyMfa(pending.mfaToken(), "000000", "Firefox", null, "1.2.3.4"))
          .isInstanceOf(AuthException.class);
    }
    assertThat(user.getStatus()).isEqualTo(UserStatus.LOCKED);
    assertThatThrownBy(() -> auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4"))
        .isInstanceOf(AuthException.class);
    assertThat(secret).isNotBlank();
  }

  @Test
  void aCorrectCodeClearsTheFailuresTheCorrectPasswordLeftInPlace() {
    String secret = enableMfa();
    var first = auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");
    assertThatThrownBy(() -> auth.verifyMfa(first.mfaToken(), "000000", "Firefox", null, "1.2.3.4"))
        .isInstanceOf(AuthException.class);
    assertThat(user.getFailedLogins()).isEqualTo(1);

    var second = auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");
    assertThat(user.getFailedLogins()).isEqualTo(1);
    auth.verifyMfa(second.mfaToken(), totp.code(secret, Instant.now().getEpochSecond()),
        "Firefox", null, "1.2.3.4");
    assertThat(user.getFailedLogins()).isZero();
  }

  @Test
  void repeatedFailuresLockTheAccountAndThenRefuseEvenTheCorrectPassword() {
    for (int attempt = 0; attempt < 3; attempt++) {
      assertThatThrownBy(() -> auth.login("owner@jizza.local", "wrong-password", null, null, "1.2.3.4"))
          .isInstanceOf(AuthException.class);
    }
    assertThat(user.getStatus()).isEqualTo(UserStatus.LOCKED);
    assertThat(user.getLockedUntil()).isAfter(Instant.now());

    assertThatThrownBy(() -> auth.login("owner@jizza.local", PASSWORD, null, null, "1.2.3.4"))
        .isInstanceOf(AuthException.class)
        .hasMessage(DefaultAuthService.SIGN_IN_REFUSED);
    verify(audit).record(eq(user.getId()), eq(ActorType.SYSTEM), any(), eq("auth.lockout"), any(), any());
  }

  @Test
  void aLockoutLapsesOnceItsWindowPasses() {
    user.setStatus(UserStatus.LOCKED);
    user.setLockedUntil(Instant.now().minusSeconds(1));
    var result = auth.login("owner@jizza.local", PASSWORD, null, null, "1.2.3.4");
    assertThat(result.sessionId()).isNotNull();
    assertThat(user.getStatus()).isEqualTo(UserStatus.ACTIVE);
  }

  @Test
  void anUnknownAccountFailsWithTheSameMessageAsAWrongPassword() {
    when(users.findByEmailIgnoreCase("ghost@jizza.local")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> auth.login("ghost@jizza.local", PASSWORD, null, null, "1.2.3.4"))
        .isInstanceOf(AuthException.class)
        .hasMessage(DefaultAuthService.SIGN_IN_REFUSED);
  }

  @Test
  void lockedDisabledAndUnknownAccountsAllGetTheSameAnswer() {
    when(users.findByEmailIgnoreCase("ghost@jizza.local")).thenReturn(Optional.empty());
    String unknown = catchMessage(() -> auth.login("ghost@jizza.local", "x", null, null, "1.2.3.4"));

    user.setStatus(UserStatus.DISABLED);
    String disabled = catchMessage(() -> auth.login("owner@jizza.local", PASSWORD, null, null, "1.2.3.5"));

    user.setStatus(UserStatus.LOCKED);
    user.setLockedUntil(Instant.now().plusSeconds(600));
    String locked = catchMessage(() -> auth.login("owner@jizza.local", PASSWORD, null, null, "1.2.3.6"));

    assertThat(java.util.List.of(unknown, disabled, locked))
        .containsOnly(DefaultAuthService.SIGN_IN_REFUSED);
  }

  private static String catchMessage(Runnable call) {
    try {
      call.run();
    } catch (AuthException e) {
      return e.getMessage();
    }
    return null;
  }

  @Test
  void aNewerResetAndAPasswordChangeRetireEarlierResetLinks() {
    when(resetTokens.save(any())).thenAnswer(inv -> inv.getArgument(0));
    auth.requestPasswordReset("owner@jizza.local", "1.2.3.4");
    verify(resetTokens).invalidateAllForUser(user.getId());

    auth.changePassword(user.getId(), UUID.randomUUID(), PASSWORD, "Another-Strong-1");
    verify(resetTokens, org.mockito.Mockito.times(2)).invalidateAllForUser(user.getId());
  }

  @Test
  void aResetLinkSpentByAnotherRequestAtTheSameMomentIsRefused() {
    var entity = new com.jizza.engine.persistence.entity.PasswordResetTokenEntity();
    entity.setId(UUID.randomUUID());
    entity.setUserId(user.getId());
    entity.setTokenHash(com.jizza.engine.api.util.Hashing.sha256Hex("raced"));
    entity.setExpiresAt(Instant.now().plusSeconds(600));
    when(resetTokens.findByTokenHash(entity.getTokenHash())).thenReturn(Optional.of(entity));
    when(resetTokens.markUsed(entity.getId())).thenReturn(0);
    String before = user.getPasswordHash();

    assertThatThrownBy(() -> auth.resetPassword("raced", "Another-Strong-1"))
        .isInstanceOf(AuthException.class);
    assertThat(user.getPasswordHash()).isEqualTo(before);
  }

  @Test
  void aTotpStepSpentByAnotherRequestAtTheSameMomentIsRefused() {
    String secret = enableMfa();
    var pending = auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");
    // The database says a concurrent request already used this step.
    when(users.advanceMfaStep(any(), org.mockito.ArgumentMatchers.anyLong())).thenReturn(0);
    assertThatThrownBy(() -> auth.verifyMfa(pending.mfaToken(),
        totp.code(secret, Instant.now().getEpochSecond()), "Firefox", null, "1.2.3.4"))
        .isInstanceOf(AuthException.class);
  }

  @Test
  void stepUpRequiresTheCurrentPasswordAndMarksTheSession() {
    UUID sessionId = UUID.randomUUID();
    assertThatThrownBy(() -> auth.stepUp(user.getId(), sessionId, "wrong"))
        .isInstanceOf(AuthException.class);
    verify(sessions, never()).markStepUp(any());

    auth.stepUp(user.getId(), sessionId, PASSWORD);
    verify(sessions).markStepUp(sessionId);
  }

  @Test
  void stepUpAsksForThePasswordOnlyEvenWhenMfaIsOn() {
    enableMfa();
    UUID sessionId = UUID.randomUUID();

    assertThatThrownBy(() -> auth.stepUp(user.getId(), sessionId, "wrong"))
        .isInstanceOf(AuthException.class);
    verify(sessions, never()).markStepUp(any());
    auth.stepUp(user.getId(), sessionId, PASSWORD);
    verify(sessions).markStepUp(sessionId);
  }

  @Test
  void mfaSetupStoresTheSecretEncryptedAndOnlyEnablesAfterAProvenCode() {
    var setup = auth.setupMfa(user.getId(), null);
    assertThat(user.isMfaEnabled()).isFalse();
    assertThat(setup.provisioningUri()).contains("otpauth://totp/");

    UUID sessionId = UUID.randomUUID();
    assertThatThrownBy(() -> auth.confirmMfa(user.getId(), sessionId, "000000"))
        .isInstanceOf(AuthException.class);
    assertThat(user.isMfaEnabled()).isFalse();

    var codes = auth.confirmMfa(user.getId(), sessionId,
        totp.code(setup.secret(), Instant.now().getEpochSecond()));
    assertThat(user.isMfaEnabled()).isTrue();
    assertThat(codes).hasSize(8).allMatch(c -> c.matches("[a-z2-7]{4}-[a-z2-7]{4}-[a-z2-7]{4}"));
    // The session that proved the code keeps going; every other one is signed out.
    verify(sessions).markMfaSatisfied(sessionId);
    verify(sessions).revokeAllExcept(user.getId(), sessionId);
  }

  @Test
  void startingSetupAgainKeepsTheCurrentAuthenticatorUntilTheNewOneIsProven() {
    String original = enableMfa();
    auth.setupMfa(user.getId(), totp.code(original, Instant.now().getEpochSecond()));

    assertThat(user.isMfaEnabled()).isTrue();
    assertThat(new String(user.getMfaSecret(), StandardCharsets.UTF_8)).isEqualTo(original);
    var pending = auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");
    assertThat(pending.mfaRequired()).as("still protected mid-setup").isTrue();
  }

  @Test
  void replacingTheAuthenticatorNeedsACodeFromTheCurrentOne() {
    enableMfa();
    assertThatThrownBy(() -> auth.setupMfa(user.getId(), null))
        .isInstanceOf(AuthException.class).hasMessageContaining("current authenticator");
    assertThatThrownBy(() -> auth.setupMfa(user.getId(), "000000"))
        .isInstanceOf(AuthException.class);
    assertThat(user.getMfaPendingSecret()).isNull();
  }

  @Test
  void codeChecksFromTheSettingsScreensAreLimitedPerPerson() {
    enableMfa();
    props.getMfa().setRequired(false);
    props.getMfa().setMaxCodeChecks(3);
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> auth.disableMfa(user.getId(), "000000"))
          .isInstanceOf(AuthException.class);
    }
    assertThatThrownBy(() -> auth.regenerateRecoveryCodes(user.getId(), "000000"))
        .isInstanceOf(com.jizza.engine.api.error.RateLimitedException.class);
  }

  @Test
  void aTotpCodeOnlyWorksOnce() {
    String secret = enableMfa();
    String code = totp.code(secret, Instant.now().getEpochSecond());

    var first = auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");
    assertThat(auth.verifyMfa(first.mfaToken(), code, "Firefox", null, "1.2.3.4").sessionToken())
        .isNotNull();

    var second = auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");
    assertThatThrownBy(() -> auth.verifyMfa(second.mfaToken(), code, "Firefox", null, "1.2.3.4"))
        .as("replaying the code someone just used").isInstanceOf(AuthException.class);
  }

  @Test
  void aRecoveryCodeSignsInOnceAndThenIsSpent() {
    var setup = auth.setupMfa(user.getId(), null);
    var codes = auth.confirmMfa(user.getId(), UUID.randomUUID(),
        totp.code(setup.secret(), Instant.now().getEpochSecond()));
    String recovery = codes.get(0).toUpperCase(java.util.Locale.ROOT);

    var first = auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");
    var signedIn = auth.verifyMfa(first.mfaToken(), recovery, "Firefox", null, "1.2.3.4");
    assertThat(signedIn.sessionToken()).isNotNull();
    verify(alerts).alert(eq(user.getId()), any(), eq("A Jizza recovery code was used"), any());
    assertThat(storedCodes.stream().filter(c -> c.getUsedAt() == null)).hasSize(7);

    var second = auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");
    assertThatThrownBy(() -> auth.verifyMfa(second.mfaToken(), recovery, "Firefox", null, "1.2.3.4"))
        .isInstanceOf(AuthException.class);
  }

  @Test
  void recoveryCodesAreStoredOnlyAsHashes() {
    var setup = auth.setupMfa(user.getId(), null);
    var codes = auth.confirmMfa(user.getId(), UUID.randomUUID(),
        totp.code(setup.secret(), Instant.now().getEpochSecond()));
    assertThat(storedCodes).hasSize(8);
    assertThat(storedCodes).noneMatch(c -> codes.stream().anyMatch(c.getCodeHash()::contains));
  }

  @Test
  void twoStepCannotBeTurnedOffWhenItIsRequired() {
    String secret = enableMfa();
    props.getMfa().setRequired(true);
    assertThatThrownBy(() -> auth.disableMfa(user.getId(),
        totp.code(secret, Instant.now().getEpochSecond())))
        .hasMessageContaining("requires two-step");
    assertThat(user.isMfaEnabled()).isTrue();

    props.getMfa().setRequired(false);
    auth.disableMfa(user.getId(), totp.code(secret, Instant.now().getEpochSecond()));
    assertThat(user.isMfaEnabled()).isFalse();
    assertThat(user.getMfaSecret()).isNull();
  }

  @Test
  void registrationClosesOnceTheOwnerExists() {
    when(users.count()).thenReturn(1L);
    assertThatThrownBy(() -> auth.register("intruder@jizza.local", "Correct-Horse-92"))
        .isInstanceOf(com.jizza.engine.api.error.JizzaException.class)
        .hasMessageContaining("already has its owner");
    verify(users, never()).save(any());

    props.getRegistration().setAllowAdditionalUsers(true);
    when(users.existsByEmailIgnoreCase(any())).thenReturn(false);
    when(users.save(any(UserEntity.class))).thenAnswer(inv -> {
      UserEntity saved = inv.getArgument(0);
      saved.setId(UUID.randomUUID());
      return saved;
    });
    assertThat(auth.register("second@jizza.local", "Correct-Horse-92")).isNotNull();
  }

  @Test
  void aStepUpFailureIsCountedAgainstTheSession() {
    UUID sessionId = UUID.randomUUID();
    when(sessions.recordStepUpFailure(sessionId)).thenReturn(true);
    assertThatThrownBy(() -> auth.stepUp(user.getId(), sessionId, "wrong"))
        .isInstanceOf(AuthException.class);
    verify(sessions).recordStepUpFailure(sessionId);
    verify(alerts).alert(eq(user.getId()), any(), eq("A Jizza session was signed out"), any());
  }

  @Test
  void changingThePasswordSignsOutEveryOtherSession() {
    UUID sessionId = UUID.randomUUID();
    auth.changePassword(user.getId(), sessionId, PASSWORD, "Another-Strong-1");
    verify(sessions).revokeAllExcept(user.getId(), sessionId);
  }

  @Test
  void signingInTellsTheDeviceTrackerAboutIt() {
    auth.login("owner@jizza.local", PASSWORD, "Firefox", null, "1.2.3.4");
    verify(alerts).signedIn(user.getId(), "owner@jizza.local", "Firefox", null);
  }

  @Test
  void resettingAPasswordBurnsTheTokenAndRevokesEverySession() {
    when(resetTokens.save(any())).thenAnswer(inv -> inv.getArgument(0));
    var token = auth.requestPasswordReset("owner@jizza.local", "1.2.3.4")
        .map(com.jizza.engine.api.security.AuthService.ResetIssued::token);
    assertThat(token).isPresent();

    var entity = new com.jizza.engine.persistence.entity.PasswordResetTokenEntity();
    entity.setUserId(user.getId());
    entity.setTokenHash(com.jizza.engine.api.util.Hashing.sha256Hex(token.get()));
    entity.setExpiresAt(Instant.now().plusSeconds(600));
    when(resetTokens.findByTokenHash(entity.getTokenHash())).thenReturn(Optional.of(entity));

    auth.resetPassword(token.get(), "Another-Strong-1");
    assertThat(entity.isUsed()).isTrue();
    assertThat(user.getPasswordHash()).isEqualTo(ENCODER.encode("Another-Strong-1"));
    verify(sessions).revokeAll(user.getId());
  }

  @Test
  void resetMailGoesToTheStoredAddressNotTheTypedOne() {
    // A look-alike (dotless i) that the database folds onto the real account must not get the token.
    when(users.findByEmailIgnoreCase("owner@jızza.local")).thenReturn(Optional.of(user));
    when(resetTokens.save(any())).thenAnswer(inv -> inv.getArgument(0));
    var issued = auth.requestPasswordReset("owner@jızza.local", "1.2.3.4");
    assertThat(issued).isPresent();
    assertThat(issued.get().sendTo()).isEqualTo("owner@jizza.local");
  }

  @Test
  void resetForAnUnknownAddressRevealsNothing() {
    when(users.findByEmailIgnoreCase("ghost@jizza.local")).thenReturn(Optional.empty());
    assertThat(auth.requestPasswordReset("ghost@jizza.local", "1.2.3.4")).isEmpty();
    verify(resetTokens, never()).save(any());
  }

  @Test
  void everyAuthOutcomeReachesTheAuditLog() {
    auth.login("owner@jizza.local", PASSWORD, null, null, "1.2.3.4");
    assertThatThrownBy(() -> auth.login("owner@jizza.local", "nope", null, null, "9.9.9.9"))
        .isInstanceOf(AuthException.class);
    verify(audit, atLeastOnce()).record(any(), any(), any(), eq("auth.login.success"), any(), any());
    verify(audit, atLeastOnce()).record(any(), any(), any(), eq("auth.login.failure"), any(), any());
  }

  private String enableMfa() {
    String secret = totp.newSecret();
    user.setMfaEnabled(true);
    user.setMfaSecret(secret.getBytes(StandardCharsets.UTF_8));
    return secret;
  }
}
