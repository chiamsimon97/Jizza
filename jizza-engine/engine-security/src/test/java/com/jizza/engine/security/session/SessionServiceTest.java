package com.jizza.engine.security.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.jizza.engine.persistence.entity.SessionEntity;
import com.jizza.engine.persistence.repository.SessionRepository;
import com.jizza.engine.security.config.SecurityProperties;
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

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SessionServiceTest {

  @Mock private SessionRepository repository;

  private SessionService service;
  private SecurityProperties props;

  @BeforeEach
  void setUp() {
    props = new SecurityProperties();
    props.getSession().setIdleTimeout(Duration.ofMinutes(30));
    props.getSession().setAbsoluteTimeout(Duration.ofHours(12));
    props.getStepUp().setFreshness(Duration.ofMinutes(5));
    service = new SessionService(repository, props);
    when(repository.save(any(SessionEntity.class))).thenAnswer(inv -> inv.getArgument(0));
    // The column updates behave like the database: they change the stored row and nothing else.
    when(repository.markStepUp(any(), any(), any())).thenAnswer(inv -> row(inv.getArgument(0))
        .map(r -> {
          r.setStepUpAt(inv.getArgument(1));
          r.setStepUpUntil(inv.getArgument(2));
          r.setStepUpFailures(0);
          return 1;
        }).orElse(0));
    when(repository.addStepUpFailure(any())).thenAnswer(inv -> row(inv.getArgument(0))
        .map(r -> {
          r.setStepUpFailures(r.getStepUpFailures() + 1);
          return 1;
        }).orElse(0));
    when(repository.stepUpFailures(any())).thenAnswer(inv -> row(inv.getArgument(0))
        .map(SessionEntity::getStepUpFailures).orElse(null));
    when(repository.revokeOne(any())).thenAnswer(inv -> row(inv.getArgument(0))
        .map(r -> {
          r.setRevoked(true);
          return 1;
        }).orElse(0));
  }

  private Optional<SessionEntity> row(UUID id) {
    Optional<SessionEntity> found = repository.findById(id);
    return found == null ? Optional.empty() : found;
  }

  private static final String TOKEN = "a-cookie-token";

  private SessionEntity live() {
    SessionEntity s = new SessionEntity();
    s.setTokenHash(com.jizza.engine.api.util.Hashing.sha256Hex(TOKEN));
    s.setId(UUID.randomUUID());
    s.setUserId(UUID.randomUUID());
    s.setIssuedAt(Instant.now());
    s.setIdleExpiresAt(Instant.now().plus(Duration.ofMinutes(30)));
    s.setAbsoluteExpiresAt(Instant.now().plus(Duration.ofHours(12)));
    return s;
  }

  @Test
  void createsASessionWithBothClocksSet() {
    UUID userId = UUID.randomUUID();
    var issued = service.create(userId, "Firefox", null, false);
    SessionEntity created = issued.session();
    assertThat(created.getUserId()).isEqualTo(userId);
    assertThat(created.getIdleExpiresAt()).isAfter(Instant.now());
    assertThat(created.getAbsoluteExpiresAt()).isAfter(created.getIdleExpiresAt());
    assertThat(created.isRevoked()).isFalse();
    assertThat(created.isMfaSatisfied()).isFalse();
  }

  @Test
  void aHandedOnSessionNeverOutlivesTheOneItCameFrom() {
    SessionEntity old = live();
    old.setAbsoluteExpiresAt(Instant.now().plus(Duration.ofMinutes(3)));
    when(repository.findById(old.getId())).thenReturn(Optional.of(old));

    var switched = service.switchWorkspace(old.getId(), UUID.randomUUID());
    assertThat(switched.session().getAbsoluteExpiresAt()).isEqualTo(old.getAbsoluteExpiresAt());

    Instant cap = Instant.now().plus(Duration.ofMinutes(1));
    var capped = service.create(UUID.randomUUID(), "Firefox", null, true, null, cap);
    assertThat(capped.session().getAbsoluteExpiresAt()).isEqualTo(cap);
  }

  @Test
  void theCookieTokenIsRandomAndOnlyItsHashIsStored() {
    var first = service.create(UUID.randomUUID(), "Firefox", null, true);
    var second = service.create(UUID.randomUUID(), "Firefox", null, true);

    assertThat(first.token()).hasSizeGreaterThanOrEqualTo(43).isNotEqualTo(second.token());
    assertThat(first.session().getTokenHash())
        .isEqualTo(com.jizza.engine.api.util.Hashing.sha256Hex(first.token()))
        .doesNotContain(first.token());
    assertThat(first.session().isMfaSatisfied()).isTrue();
  }

  @Test
  void anUnknownTokenMatchesNothing() {
    when(repository.findByTokenHash(any())).thenReturn(Optional.empty());
    assertThat(service.validateAndTouch("guessed")).isEmpty();
    assertThat(service.validateAndTouch("")).isEmpty();
    assertThat(service.validateAndTouch(null)).isEmpty();
  }

  @Test
  void tooManyWrongStepUpsRevokeTheSession() {
    props.getStepUp().setMaxFailures(3);
    SessionEntity session = live();
    when(repository.findById(session.getId())).thenReturn(Optional.of(session));

    assertThat(service.recordStepUpFailure(session.getId())).isFalse();
    assertThat(service.recordStepUpFailure(session.getId())).isFalse();
    assertThat(service.recordStepUpFailure(session.getId())).isTrue();
    assertThat(session.isRevoked()).isTrue();
  }

  @Test
  void aStepUpNeverRewritesTheWholeSession() {
    // A whole-row save from a step-up could bring back a session revoked a moment earlier.
    SessionEntity session = live();
    when(repository.findById(session.getId())).thenReturn(Optional.of(session));
    service.markStepUp(session.getId());
    service.recordStepUpFailure(session.getId());
    org.mockito.Mockito.verify(repository, org.mockito.Mockito.never()).save(any());
  }

  @Test
  void aSuccessfulStepUpClearsTheFailureCount() {
    SessionEntity session = live();
    session.setStepUpFailures(4);
    when(repository.findById(session.getId())).thenReturn(Optional.of(session));
    service.markStepUp(session.getId());
    assertThat(session.getStepUpFailures()).isZero();
  }

  @Test
  void anAutoApproveWindowOutlastsTheDefaultFreshness() {
    SessionEntity session = live();
    when(repository.findById(session.getId())).thenReturn(Optional.of(session));
    service.markStepUp(session.getId(), Duration.ofHours(1));
    // Confirmed 30 minutes ago with a one-hour window: still fresh, though past the 15-minute default.
    session.setStepUpAt(Instant.now().minus(Duration.ofMinutes(30)));
    session.setStepUpUntil(Instant.now().plus(Duration.ofMinutes(30)));
    assertThat(service.stepUpFresh(session.getId())).isTrue();
    session.setStepUpUntil(Instant.now().minusSeconds(1));
    assertThat(service.stepUpFresh(session.getId())).isFalse();
  }

  @Test
  void aShortWindowEndsBeforeTheDefaultFreshness() {
    SessionEntity session = live();
    when(repository.findById(session.getId())).thenReturn(Optional.of(session));
    service.markStepUp(session.getId(), Duration.ofMinutes(2));
    assertThat(service.stepUpFresh(session.getId())).isTrue();
    session.setStepUpUntil(Instant.now().minusSeconds(1));
    assertThat(service.stepUpFresh(session.getId())).isFalse();
  }

  @Test
  void withoutAWindowTheConfiguredFreshnessApplies() {
    SessionEntity session = live();
    when(repository.findById(session.getId())).thenReturn(Optional.of(session));
    service.markStepUp(session.getId());
    assertThat(session.getStepUpUntil()).isNull();
    assertThat(service.stepUpFresh(session.getId())).isTrue();
    session.setStepUpAt(Instant.now().minus(Duration.ofHours(1)));
    assertThat(service.stepUpFresh(session.getId())).isFalse();
  }

  @Test
  void revokingChecksTheSessionBelongsToTheCaller() {
    SessionEntity session = live();
    when(repository.findById(session.getId())).thenReturn(Optional.of(session));

    assertThat(service.revoke(UUID.randomUUID(), session.getId())).isFalse();
    assertThat(session.isRevoked()).isFalse();
    assertThat(service.revoke(session.getUserId(), session.getId())).isTrue();
    assertThat(session.isRevoked()).isTrue();
  }

  @Test
  void slidesTheIdleWindowOnUse() {
    SessionEntity session = live();
    session.setIdleExpiresAt(Instant.now().plus(Duration.ofMinutes(1)));
    when(repository.findByTokenHash(session.getTokenHash())).thenReturn(Optional.of(session));

    var refreshed = service.validateAndTouch(TOKEN);
    assertThat(refreshed).isPresent();
    var idle = org.mockito.ArgumentCaptor.forClass(Instant.class);
    org.mockito.Mockito.verify(repository).touch(org.mockito.ArgumentMatchers.eq(session.getId()),
        any(Instant.class), idle.capture());
    assertThat(idle.getValue()).isAfter(Instant.now().plus(Duration.ofMinutes(25)));
    org.mockito.Mockito.verify(repository, org.mockito.Mockito.never()).save(session);
  }

  @Test
  void rejectsAnIdleExpiredSession() {
    SessionEntity session = live();
    session.setIdleExpiresAt(Instant.now().minusSeconds(1));
    when(repository.findByTokenHash(session.getTokenHash())).thenReturn(Optional.of(session));
    assertThat(service.validateAndTouch(TOKEN)).isEmpty();
  }

  @Test
  void rejectsASessionPastItsAbsoluteLifetimeEvenIfRecentlyUsed() {
    SessionEntity session = live();
    session.setAbsoluteExpiresAt(Instant.now().minusSeconds(1));
    when(repository.findByTokenHash(session.getTokenHash())).thenReturn(Optional.of(session));
    assertThat(service.validateAndTouch(TOKEN)).isEmpty();
  }

  @Test
  void rejectsARevokedSession() {
    SessionEntity session = live();
    session.setRevoked(true);
    when(repository.findByTokenHash(session.getTokenHash())).thenReturn(Optional.of(session));
    assertThat(service.validateAndTouch(TOKEN)).isEmpty();
  }

  @Test
  void stepUpFreshnessExpires() {
    SessionEntity session = live();
    when(repository.findById(session.getId())).thenReturn(Optional.of(session));

    assertThat(service.stepUpFresh(session.getId())).isFalse();

    session.setStepUpAt(Instant.now());
    assertThat(service.stepUpFresh(session.getId())).isTrue();

    session.setStepUpAt(Instant.now().minus(Duration.ofMinutes(10)));
    assertThat(service.stepUpFresh(session.getId())).isFalse();
  }
}
