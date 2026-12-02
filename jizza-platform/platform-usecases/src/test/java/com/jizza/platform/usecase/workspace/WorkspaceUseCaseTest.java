package com.jizza.platform.usecase.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.enums.MembershipStatus;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.enums.WorkspaceType;
import com.jizza.engine.api.error.JizzaException;
import com.jizza.engine.api.error.OwnershipLimitException;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.PublicListingStore;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

/** One Organization and one Family per person, and the owner staying until they hand over. */
class WorkspaceUseCaseTest {

  private final UUID me = UUID.randomUUID();
  private WorkspaceDirectory directory;
  private WorkspaceUseCase useCase;

  @BeforeEach
  void setUp() {
    directory = mock(WorkspaceDirectory.class);
    useCase = new WorkspaceUseCase(directory, mock(PublicListingStore.class), mock(AuditLog.class),
        mock(ApplicationEventPublisher.class));
    when(directory.createOrganization(any(), anyString())).thenAnswer(inv ->
        new WorkspaceDirectory.Workspace(UUID.randomUUID(), WorkspaceType.ORGANIZATION,
            inv.getArgument(1), me));
    when(directory.createFamily(any(), anyString())).thenAnswer(inv ->
        new WorkspaceDirectory.Workspace(UUID.randomUUID(), WorkspaceType.FAMILY,
            inv.getArgument(1), me));
  }

  private static WorkspaceDirectory.Workspace ws(WorkspaceType type, String name, UUID owner) {
    return new WorkspaceDirectory.Workspace(UUID.randomUUID(), type, name, owner);
  }

  private Membership membership(WorkspaceType type, WorkspaceRole role) {
    UUID id = UUID.randomUUID();
    return new Membership(UUID.randomUUID(), id, type, "Acme", me, "me@acme.test", role,
        MembershipStatus.ACTIVE, Instant.now());
  }

  @Test
  void aFirstOrganizationIsCreated() {
    assertThat(useCase.createOrganization(me, "Tasker").role()).isEqualTo(WorkspaceRole.OWNER);
    verify(directory).createOrganization(me, "Tasker");
  }

  @Test
  void aSecondOwnedOrganizationIsRefused() {
    when(directory.ownedBy(me, WorkspaceType.ORGANIZATION))
        .thenReturn(List.of(ws(WorkspaceType.ORGANIZATION, "Tasker", me)));
    assertThatThrownBy(() -> useCase.createOrganization(me, "Tasker Org"))
        .isInstanceOf(OwnershipLimitException.class)
        .satisfies(e -> {
          JizzaException j = (JizzaException) e;
          assertThat(j.status().value()).isEqualTo(409);
          assertThat(j.type()).isEqualTo("organization-exists");
          assertThat(j.toProblemDetail().getType().toString()).endsWith("/organization-exists");
        });
    verify(directory, never()).createOrganization(any(), anyString());
  }

  @Test
  void beingAMemberOfSomeoneElsesOrganizationDoesNotStopCreatingYourOwn() {
    when(directory.membershipsOf(me))
        .thenReturn(List.of(membership(WorkspaceType.ORGANIZATION, WorkspaceRole.ADMIN)));
    useCase.createOrganization(me, "Mine");
    verify(directory).createOrganization(me, "Mine");
  }

  @Test
  void theNameIsCheckedBeforeTheLimit() {
    when(directory.ownedBy(me, WorkspaceType.ORGANIZATION))
        .thenReturn(List.of(ws(WorkspaceType.ORGANIZATION, "Tasker", me)));
    assertThatThrownBy(() -> useCase.createOrganization(me, "X"))
        .isInstanceOf(com.jizza.engine.api.error.ValidationException.class);
  }

  @Test
  void aSecondFamilyIsRefused() {
    when(directory.ownedBy(me, WorkspaceType.FAMILY))
        .thenReturn(List.of(ws(WorkspaceType.FAMILY, "The Raos", me)));
    assertThatThrownBy(() -> useCase.createFamily(me, "Another"))
        .isInstanceOf(OwnershipLimitException.class)
        .satisfies(e -> assertThat(((JizzaException) e).type()).isEqualTo("family-exists"));
    verify(directory, never()).createFamily(any(), anyString());
  }

  @Test
  void aMemberOfSomeoneElsesFamilyCanStillCreateTheirOwn() {
    when(directory.membershipsOf(me))
        .thenReturn(List.of(membership(WorkspaceType.FAMILY, WorkspaceRole.USER)));
    useCase.createFamily(me, "Ours");
    verify(directory).createFamily(me, "Ours");
  }

  @Test
  void ownersOfAnOrganizationCanStillHaveAFamily() {
    when(directory.ownedBy(me, WorkspaceType.ORGANIZATION))
        .thenReturn(List.of(ws(WorkspaceType.ORGANIZATION, "Tasker", me)));
    useCase.createFamily(me, "Ours");
    verify(directory).createFamily(me, "Ours");
  }

  @Test
  void theOwnerCannotLeaveAndIsToldToTransferFirst() {
    UUID org = UUID.randomUUID();
    when(directory.membership(org, me)).thenReturn(Optional.of(new Membership(UUID.randomUUID(),
        org, WorkspaceType.ORGANIZATION, "Tasker", me, "me@acme.test", WorkspaceRole.OWNER,
        MembershipStatus.ACTIVE, Instant.now())));
    assertThatThrownBy(() -> useCase.leave(me, org))
        .isInstanceOf(JizzaException.class)
        .hasMessageContaining("Transfer ownership")
        .satisfies(e -> assertThat(((JizzaException) e).type()).isEqualTo("owner-cannot-leave"));
    verify(directory, never()).removeMember(any());
  }

  @Test
  void anAdminCanLeave() {
    UUID org = UUID.randomUUID();
    UUID memberId = UUID.randomUUID();
    when(directory.membership(org, me)).thenReturn(Optional.of(new Membership(memberId,
        org, WorkspaceType.ORGANIZATION, "Tasker", me, "me@acme.test", WorkspaceRole.ADMIN,
        MembershipStatus.ACTIVE, Instant.now())));
    UUID personal = UUID.randomUUID();
    when(directory.personalWorkspaceOf(me)).thenReturn(personal);
    assertThat(useCase.leave(me, org)).isEqualTo(personal);
    verify(directory).removeMember(memberId);
  }
}
