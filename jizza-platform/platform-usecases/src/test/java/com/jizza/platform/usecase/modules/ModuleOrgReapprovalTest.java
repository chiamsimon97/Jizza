package com.jizza.platform.usecase.modules;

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
import com.jizza.engine.api.enums.MembershipStatus;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.enums.WorkspaceType;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.modules.ModuleStore;
import com.jizza.engine.api.modules.ModuleStore.Module;
import com.jizza.engine.api.modules.ModuleStore.Page;
import com.jizza.engine.api.modules.ModuleStore.PageVersion;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * JZ-30: an organization approves a module's pages as they are. A later publish waits for an Owner
 * or Admin again, and members keep the version approved before it.
 */
class ModuleOrgReapprovalTest {

  private final UUID org = UUID.randomUUID();
  private final UUID builder = UUID.randomUUID();
  private final UUID member = UUID.randomUUID();
  private final UUID admin = UUID.randomUUID();
  private final UUID moduleId = UUID.randomUUID();
  private final UUID pageId = UUID.randomUUID();

  private final ModuleStore store = mock(ModuleStore.class);
  private final WorkspaceDirectory workspaces = mock(WorkspaceDirectory.class);

  private Module module(String status) {
    return new Module(moduleId, builder, UUID.randomUUID(), "Sales", null, Json.obj(), 0, org, status,
        null, Instant.now(), null, null, "user", Instant.now(), Instant.now());
  }

  private Membership membership(UUID userId, WorkspaceRole role) {
    return new Membership(UUID.randomUUID(), org, WorkspaceType.ORGANIZATION, "Acme", userId,
        userId + "@acme.test", role, MembershipStatus.ACTIVE, Instant.now());
  }

  private ModuleUseCase useCase(boolean reapproval) {
    return new ModuleUseCase(store, mock(AgentDirectory.class), workspaces, mock(AuditLog.class), reapproval);
  }

  @BeforeEach
  void setUp() {
    when(workspaces.membership(org, builder)).thenReturn(Optional.of(membership(builder, WorkspaceRole.USER)));
    when(workspaces.membership(org, member)).thenReturn(Optional.of(membership(member, WorkspaceRole.USER)));
    when(workspaces.membership(org, admin)).thenReturn(Optional.of(membership(admin, WorkspaceRole.ADMIN)));
    // Version 1 was approved; the builder has since published version 2.
    Page page = new Page(pageId, moduleId, "home", "Home", 0, Json.obj(), Json.obj().put("v", 2), 2,
        Instant.now(), Instant.now(), 1);
    when(store.pages(moduleId)).thenReturn(List.of(page));
    when(store.page(moduleId, "home")).thenReturn(Optional.of(page));
    when(store.versions(pageId)).thenReturn(List.of(
        new PageVersion(UUID.randomUUID(), pageId, 2, Json.obj().put("v", 2), builder, Instant.now()),
        new PageVersion(UUID.randomUUID(), pageId, 1, Json.obj().put("v", 1), builder, Instant.now())));
  }

  @Test
  void membersKeepTheApprovedVersionWhileAnUpdateWaits() {
    when(store.module(moduleId)).thenReturn(Optional.of(module("pending")));
    ModuleUseCase modules = useCase(true);

    ModuleUseCase.PageView seen = modules.page(member, moduleId, "home");
    assertThat(seen.published().path("v").asInt()).isEqualTo(1);
    assertThat(seen.publishedVersion()).isEqualTo(1);
    assertThat(seen.module().orgStatus()).isEqualTo("approved");

    // The admin reviewing it and the builder see the newest publish.
    assertThat(modules.page(admin, moduleId, "home").published().path("v").asInt()).isEqualTo(2);
    assertThat(modules.page(builder, moduleId, "home").published().path("v").asInt()).isEqualTo(2);
  }

  @Test
  void aPageNeverApprovedIsNotShownToMembers() {
    Page fresh = new Page(pageId, moduleId, "home", "Home", 0, Json.obj(), Json.obj().put("v", 2), 2,
        Instant.now(), Instant.now(), null);
    when(store.pages(moduleId)).thenReturn(List.of(fresh));
    when(store.page(moduleId, "home")).thenReturn(Optional.of(fresh));
    when(store.module(moduleId)).thenReturn(Optional.of(module("approved")));

    assertThatThrownBy(() -> useCase(true).page(member, moduleId, "home"))
        .isInstanceOf(NotFoundException.class);
  }

  @Test
  void aMembersPublishToAnApprovedModuleWaitsForApprovalAgain() {
    when(store.module(moduleId)).thenReturn(Optional.of(module("approved")));
    useCase(true).publish(builder, moduleId, "home");
    verify(store).setOrg(eq(moduleId), eq(org), eq("pending"), anyString(), any());
    verify(store, never()).approvePages(moduleId, true);
  }

  @Test
  void anAdminsOwnPublishIsApprovedAsItIsMade() {
    when(workspaces.membership(org, builder)).thenReturn(Optional.of(membership(builder, WorkspaceRole.ADMIN)));
    when(store.module(moduleId)).thenReturn(Optional.of(module("approved")));
    useCase(true).publish(builder, moduleId, "home");
    verify(store).approvePages(moduleId, true);
    verify(store, never()).setOrg(any(), any(), eq("pending"), any(), any());
  }

  @Test
  void approvingMarksThePagesApprovedAndTurningDownAnUpdateKeepsTheModule() {
    when(store.module(moduleId)).thenReturn(Optional.of(module("pending")));
    when(store.setOrg(any(), any(), anyString(), any(), any())).thenReturn(module("approved"));
    ModuleUseCase modules = useCase(true);

    modules.review(admin, moduleId, new ModuleUseCase.OrgDecision(false, "not yet"));
    verify(store).setOrg(eq(moduleId), eq(org), eq("approved"), eq("not yet"), eq(admin));
    verify(store, never()).approvePages(eq(moduleId), anyBoolean());

    modules.review(admin, moduleId, new ModuleUseCase.OrgDecision(true, null));
    verify(store).approvePages(moduleId, true);
  }

  @Test
  void aModuleStopsReachingMembersOnceItsBuilderLeaves() {
    when(store.module(moduleId)).thenReturn(Optional.of(module("approved")));
    when(workspaces.membership(org, builder)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> useCase(true).page(member, moduleId, "home"))
        .isInstanceOf(NotFoundException.class);
  }

  @Test
  void turnedOffMembersSeeTheNewestPublishAsBefore() {
    when(store.module(moduleId)).thenReturn(Optional.of(module("approved")));
    assertThat(useCase(false).page(member, moduleId, "home").published().path("v").asInt()).isEqualTo(2);
  }
}
