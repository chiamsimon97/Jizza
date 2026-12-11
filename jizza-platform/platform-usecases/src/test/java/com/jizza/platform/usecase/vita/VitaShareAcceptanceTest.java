package com.jizza.platform.usecase.vita;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.finance.FinanceStore.PersonRow;
import com.jizza.engine.api.notification.NotificationBus;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.vita.VitaRecords;
import com.jizza.engine.api.vita.VitaShares;
import com.jizza.engine.api.vita.VitaShares.Share;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import com.jizza.platform.usecase.vita.sharing.VitaScopeResolver;
import com.jizza.platform.usecase.vita.sharing.VitaScopeResolver.PersonScope;
import com.jizza.platform.usecase.vita.sharing.VitaScopeResolver.VitaScope;
import com.jizza.platform.usecase.vita.sharing.VitaSharingUseCase;
import com.jizza.platform.usecase.vita.sharing.VitaSharingUseCase.GrantRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** JZ-34: a health share waits until the member it is for accepts it. */
class VitaShareAcceptanceTest {

  private final UUID manager = UUID.randomUUID();
  private final UUID member = UUID.randomUUID();
  private final UUID family = UUID.randomUUID();
  private final PersonRow amma = new PersonRow(UUID.randomUUID(), manager, "Amma", "parent", "individual",
      LocalDate.of(1950, 3, 1), false, true, "active", 0, null, null);

  private final VitaScopeResolver scopes = mock(VitaScopeResolver.class);
  private final VitaShares shares = mock(VitaShares.class);
  private final WorkspaceDirectory workspaces = mock(WorkspaceDirectory.class);

  @SuppressWarnings("unchecked")
  private VitaSharingUseCase useCase(boolean consent) {
    return new VitaSharingUseCase(scopes, shares, workspaces, mock(VitaRecords.class), mock(NotificationBus.class),
        mock(AuditLog.class), consent, mock(ObjectProvider.class));
  }

  private Share share(boolean asSelf, String section, Instant acceptedAt) {
    return new Share(UUID.randomUUID(), manager, family, amma.id(), member, asSelf, section, "view",
        Instant.now(), null, null, acceptedAt);
  }

  @BeforeEach
  void setUp() {
    when(scopes.person(manager, amma.id())).thenReturn(new PersonScope(new VitaScope(manager, manager, true), amma));
    when(workspaces.sharedFamily(manager, member)).thenReturn(Optional.of(family));
    when(shares.healthConsents(manager, amma.id())).thenReturn(List.of(
        new VitaShares.Consent(UUID.randomUUID(), amma.id(), "view", "in person", Instant.now(), null)));
  }

  private GrantRequest emergencyFor(boolean asSelf) {
    return new GrantRequest(amma.id(), member, asSelf ? "self" : "emergency", null, asSelf);
  }

  @Test
  void aNewShareWaitsForTheMember() {
    useCase(true).grant(manager, emergencyFor(false), false);
    verify(shares).grant(manager, family, amma.id(), member, false, "emergency", "view", false);
  }

  @Test
  void beingLinkedAsThemselfWaitsForTheMemberToo() {
    useCase(true).grant(manager, emergencyFor(true), true);
    verify(shares, never()).grant(any(), any(), any(), any(), anyBoolean(), anyString(), anyString(), eq(true));
  }

  @Test
  void changingTheSectionsOfAnAcceptedLinkNeedsNoSecondYes() {
    when(shares.activeOf(manager, amma.id())).thenReturn(List.of(share(false, "profile", Instant.now())));
    useCase(true).grant(manager, emergencyFor(false), false);
    verify(shares).grant(manager, family, amma.id(), member, false, "emergency", "view", true);
  }

  @Test
  void turnedOffASharesIsLiveAtOnceAsBefore() {
    useCase(false).grant(manager, emergencyFor(false), false);
    verify(shares).grant(manager, family, amma.id(), member, false, "emergency", "view", true);
  }

  @Test
  void theMemberAcceptsOrDeclines() {
    when(shares.pendingFor(member)).thenReturn(List.of(share(false, "emergency", null)));
    VitaSharingUseCase sharing = useCase(true);

    sharing.accept(member, amma.id());
    verify(shares).accept(member, amma.id());

    sharing.decline(member, amma.id());
    verify(shares).decline(member, amma.id());

    assertThatThrownBy(() -> sharing.accept(member, UUID.randomUUID())).isInstanceOf(NotFoundException.class);
  }

  @Test
  void aMemberLinkedAsThemselfElsewhereCannotAcceptASecondSelfLink() {
    when(shares.pendingFor(member)).thenReturn(List.of(share(true, "medicines", null)));
    Share other = new Share(UUID.randomUUID(), manager, family, UUID.randomUUID(), member, true, "medicines", "edit",
        Instant.now(), null, null, Instant.now());
    when(shares.activeFor(member)).thenReturn(List.of(other));
    assertThatThrownBy(() -> useCase(true).accept(member, amma.id())).isInstanceOf(ConflictException.class);
    verify(shares, never()).accept(any(), any());
  }

  @Test
  void invitesListWhatWaits() {
    when(shares.pendingFor(member)).thenReturn(List.of(share(false, "emergency", null), share(false, "labs", null)));
    when(scopes.personName(manager, amma.id())).thenReturn("Amma");
    var invites = useCase(true).invites(member);
    assertThat(invites).singleElement().satisfies(i -> {
      assertThat(i.path("personName").asText()).isEqualTo("Amma");
      assertThat(i.path("sections").size()).isEqualTo(2);
    });
  }
}
