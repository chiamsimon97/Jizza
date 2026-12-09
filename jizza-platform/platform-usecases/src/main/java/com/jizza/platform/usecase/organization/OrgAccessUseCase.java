package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.PermissionCatalog;
import com.jizza.engine.api.authz.PermissionDefinition;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.organization.OrgRecords.GrantScope;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import com.jizza.platform.usecase.organization.OrgGrants.Effective;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "What can this person do here, and why": every grant with the position that gave it, and every
 * grant the account role blocks, with the reason (spec 5.12, Phase 1). The client builds its menus
 * from {@code access/me}, never from the session's permission list, which holds ceilings.
 */
@Service
public class OrgAccessUseCase {

  public record GrantView(String permission, String label, GrantScope scope, OrgGrants.Source source,
                          String positionName, UUID seatId, String seatTitle, UUID unitId, String unitName) {}

  public record BlockedView(String permission, String label, GrantScope scope, String positionName,
                            String seatTitle, WorkspaceRole role, String reason) {}

  public record SeatRef(UUID id, String title, UUID unitId, String unitName, String positionName) {}

  public record AccessView(UUID userId, String email, String displayName, WorkspaceRole role,
                           List<String> permissions, List<GrantView> grants, List<BlockedView> blocked,
                           List<SeatRef> seats, boolean orgMode) {}

  private final OrgGuard guard;
  private final OrgAccess access;
  private final OrgStore store;
  private final WorkspaceDirectory directory;
  private final PermissionCatalog catalog;

  /** Organization mode's switch, so the app shows its screens (Apps for job titles) only when it is on. */
  private final boolean orgMode;

  public OrgAccessUseCase(OrgGuard guard, OrgAccess access, OrgStore store, WorkspaceDirectory directory,
                          PermissionCatalog catalog,
                          @org.springframework.beans.factory.annotation.Value("${jizza.org-mode.enabled:false}") boolean orgMode) {
    this.orgMode = orgMode;
    this.guard = guard;
    this.access = access;
    this.store = store;
    this.directory = directory;
    this.catalog = catalog;
  }

  @Transactional(readOnly = true)
  public AccessView me(Access who) {
    var ctx = guard.enabled(who);
    return view(ctx.workspaceId(), ctx.userId());
  }

  /** Someone else's access, for the "Check a person" screen; they must be an active member here. */
  @Transactional(readOnly = true)
  public AccessView of(Access who, UUID userId) {
    var ctx = guard.enabled(who);
    return view(ctx.workspaceId(), userId);
  }

  private AccessView view(UUID ws, UUID userId) {
    Membership member = directory.membership(ws, userId).filter(Membership::active)
        .orElseThrow(() -> new NotFoundException("Member", userId));
    OrgSnapshot snapshot = access.snapshot(ws);
    Effective effective = access.effective(snapshot, ws, userId);
    var units = snapshot.units();
    List<GrantView> grants = effective.grants().stream().map(g -> new GrantView(g.permission(), label(g.permission()),
        g.scope(), g.source(), g.positionName(), g.seatId(), g.seatTitle(), g.unitId(),
        g.unitId() == null ? null : name(units.get(g.unitId())))).toList();
    List<BlockedView> blocked = effective.blocked().stream().map(b -> new BlockedView(b.permission(),
        label(b.permission()), b.scope(), b.positionName(), b.seatTitle(), b.role(), b.reason())).toList();
    List<SeatRef> seats = snapshot.seatsHeldBy(userId).stream().map(s -> seatRef(snapshot, s)).toList();
    String name = store.profile(ws, userId).map(p -> p.displayName()).orElse(null);
    return new AccessView(userId, member.email(), name, member.role(),
        effective.permissions().stream().toList(), grants, blocked, seats, orgMode);
  }

  private SeatRef seatRef(OrgSnapshot snapshot, Seat s) {
    var position = snapshot.positions().get(s.positionId());
    return new SeatRef(s.id(), s.title(), s.unitId(), name(snapshot.units().get(s.unitId())),
        position == null ? null : position.name());
  }

  private String label(String permission) {
    return catalog.find(permission).map(PermissionDefinition::label).orElse(permission);
  }

  private static String name(Unit unit) {
    return unit == null ? null : unit.name();
  }
}
