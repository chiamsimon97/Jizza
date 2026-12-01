package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.PermissionCatalog;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.enums.WorkspaceType;
import com.jizza.engine.api.organization.OrgRecords.Position;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import com.jizza.platform.usecase.organization.OrgGrants.Effective;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The scope resolver (spec 5.1): the one service that answers what a person may do in an
 * organization and which jobs they see. Every controller and tool calls it; no org table is read
 * without it.
 *
 * <p>It needs an <em>active membership</em> of the account named in the call and asks the permission
 * catalogue only for the account-role ceiling. The Super Admin override of the permission evaluator
 * never applies here, and a Super Admin is never "the Owner": someone who is not a member has no
 * grants. The rules themselves are the pure functions of {@link OrgGrants} and {@link OrgVisibility}.
 */
@Service
public class OrgAccess {

  private final OrgStore store;
  private final WorkspaceDirectory directory;
  private final PermissionCatalog catalog;

  public OrgAccess(OrgStore store, WorkspaceDirectory directory, PermissionCatalog catalog) {
    this.store = store;
    this.directory = directory;
    this.catalog = catalog;
  }

  /** The organization as the rules read it: active members with their roles, units, seats, positions. */
  @Transactional(readOnly = true)
  public OrgSnapshot snapshot(UUID workspaceId) {
    Map<UUID, WorkspaceRole> roles = new HashMap<>();
    for (Membership m : directory.members(workspaceId)) if (m.active()) roles.put(m.userId(), m.role());
    List<Position> positions = store.positions(workspaceId);
    return OrgSnapshot.of(roles, store.units(workspaceId), store.seats(workspaceId), positions);
  }

  /** Everything the person may do in the account, from one snapshot. */
  @Transactional(readOnly = true)
  public Effective effective(Access access) {
    return effective(snapshot(access.workspaceId()), access.workspaceId(), access.userId());
  }

  @Transactional(readOnly = true)
  public Effective effectiveOf(UUID workspaceId, UUID userId) {
    return effective(snapshot(workspaceId), workspaceId, userId);
  }

  public Effective effective(OrgSnapshot snapshot, UUID workspaceId, UUID userId) {
    WorkspaceType type = directory.workspace(workspaceId).map(w -> w.type()).orElse(null);
    if (type == null) return Effective.none(userId);
    return OrgGrants.effective(snapshot, userId, ceiling(type));
  }

  /** Whether the person holds the permission anywhere in the tree. */
  @Transactional(readOnly = true)
  public boolean can(Access access, String permission) {
    return effective(access).holds(permission);
  }

  /** Whether the person holds the permission over the unit (a seat-scoped grant covers no unit). */
  @Transactional(readOnly = true)
  public boolean canAt(Access access, String permission, UUID unitId) {
    OrgSnapshot snapshot = snapshot(access.workspaceId());
    return effective(snapshot, access.workspaceId(), access.userId()).coversUnit(permission, snapshot, unitId);
  }

  /** The person's view of one job; the job services give the facts of the job, its parent and its children. */
  @Transactional(readOnly = true)
  public ViewLevel viewLevel(Access access, JobFacts job, JobFacts parent, List<JobFacts> children) {
    OrgSnapshot snapshot = snapshot(access.workspaceId());
    Effective who = effective(snapshot, access.workspaceId(), access.userId());
    return OrgVisibility.viewLevel(snapshot, who, job, parent, children);
  }

  /** The jobs the person sees in lists, as a SQL predicate over {@code alias} (an {@code org_job} row). */
  @Transactional(readOnly = true)
  public JobVisibilitySql.Predicate visibleJobs(Access access, String alias) {
    OrgSnapshot snapshot = snapshot(access.workspaceId());
    Effective who = effective(snapshot, access.workspaceId(), access.userId());
    return JobVisibilitySql.listed(JobVisibilitySql.scope(snapshot, who, access.workspaceId()), alias);
  }

  /** The catalogue's word on what an account role may hold in an account of this plan. */
  BiPredicate<WorkspaceRole, String> ceiling(WorkspaceType type) {
    return (role, permission) -> catalog.granted(role, type).contains(permission);
  }

  /** Seats the person holds, for views that name them. */
  @Transactional(readOnly = true)
  public List<Seat> seatsOf(UUID workspaceId, UUID userId) {
    return store.seatsHeldBy(workspaceId, userId);
  }
}
