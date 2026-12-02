package com.jizza.engine.api.workspace;

import com.jizza.engine.api.enums.PlatformRole;
import com.jizza.engine.api.enums.WorkspaceRole;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What the client needs to shape itself: the active account, the caller's role and granted
 * permission names in it, the accounts they can switch to, and how many requests await them.
 * {@code publicWorkspaceIds} names which of those accounts are listed publicly on Discover.
 * {@code canCreateOrganization} and {@code canCreateFamily} say whether the account menu may offer
 * to create one: a person owns at most one Organization and at most one Family.
 */
public record AuthorizationSnapshot(UUID userId, String email, PlatformRole platformRole,
                                    WorkspaceSummary activeWorkspace, WorkspaceRole role,
                                    Set<String> permissions, Set<WorkspaceRole> assignableRoles,
                                    List<WorkspaceSummary> workspaces, long pendingInvitationCount,
                                    String permissionsVersion, List<UUID> publicWorkspaceIds,
                                    boolean canCreateOrganization, boolean canCreateFamily) {}
