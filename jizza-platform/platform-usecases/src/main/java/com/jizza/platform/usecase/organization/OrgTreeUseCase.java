package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.organization.OrgRecords;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgRecords.UnitKind;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The org tree: reading it whole, and adding, renaming, moving and archiving units (spec 2.2). */
@Service
public class OrgTreeUseCase {

  public record SeatView(UUID id, UUID unitId, UUID positionId, String title, UUID reportsToSeatId,
                         UUID holderUserId, String holderName, String holderEmail,
                         String plannedHolderName, String plannedHolderEmail, int sort,
                         boolean vacant, boolean invited) {}

  /** A member as the directory shows them: name over email, with the seats they hold. */
  public record MemberView(UUID userId, String email, WorkspaceRole role, String displayName, int seats) {}

  public record TreeView(List<Unit> units, List<SeatView> seats, List<OrgRecords.Level> levels,
                         List<OrgRecords.Position> positions, List<MemberView> members) {}

  private final OrgGuard guard;
  private final OrgStore store;
  private final WorkspaceDirectory directory;
  private final BlueprintUseCase blueprints;

  public OrgTreeUseCase(OrgGuard guard, OrgStore store, WorkspaceDirectory directory, BlueprintUseCase blueprints) {
    this.guard = guard;
    this.store = store;
    this.directory = directory;
    this.blueprints = blueprints;
  }

  @Transactional(readOnly = true)
  public TreeView tree(Access access) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    List<Unit> units = store.units(ws).stream().filter(Unit::active).toList();
    List<Seat> seats = store.seats(ws);
    Map<UUID, Membership> members = new HashMap<>();
    for (Membership m : directory.members(ws)) if (m.active()) members.put(m.userId(), m);
    Map<UUID, String> names = new HashMap<>();
    store.profiles(ws).forEach(p -> names.put(p.userId(), p.displayName()));
    Map<UUID, Integer> held = new HashMap<>();
    for (Seat s : seats) if (s.holderUserId() != null) held.merge(s.holderUserId(), 1, Integer::sum);

    List<SeatView> seatViews = seats.stream().map(s -> new SeatView(s.id(), s.unitId(), s.positionId(),
        s.title(), s.reportsToSeatId(), s.holderUserId(), s.holderName(),
        s.holderUserId() == null || !members.containsKey(s.holderUserId()) ? null
            : members.get(s.holderUserId()).email(),
        s.plannedHolderName(), s.plannedHolderEmail(), s.sort(), s.vacant(), s.invited())).toList();
    List<MemberView> memberViews = members.values().stream()
        .map(m -> new MemberView(m.userId(), m.email(), m.role(), names.getOrDefault(m.userId(), null),
            held.getOrDefault(m.userId(), 0)))
        .sorted((a, b) -> a.email().compareToIgnoreCase(b.email())).toList();
    return new TreeView(units, seatViews, store.levels(ws), store.positions(ws), memberViews);
  }

  @Transactional
  public Unit createUnit(Access access, UUID parentId, UnitKind kind, String name) {
    var ctx = guard.enabled(access);
    store.lock(ctx.workspaceId());
    Unit parent = activeUnit(ctx.workspaceId(), parentId);
    OrgTreeRules.checkKind(kind, false);
    String clean = OrgTreeRules.cleanName(name, "Name");
    int sort = store.activeChildren(ctx.workspaceId(), parent.id());
    Unit unit = store.insertUnit(ctx.workspaceId(), parent.id(), kind, clean, sort, null);
    guard.changed(ctx, "unit_created", clean, null, unit);
    return unit;
  }

  /** A field left null keeps its value; {@code clearHead} empties the head seat. */
  public record UnitUpdate(String name, UnitKind kind, Integer sort, UUID parentId, UUID headSeatId,
                           boolean clearHead) {}

  @Transactional
  public Unit updateUnit(Access access, UUID id, UnitUpdate in) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    Unit before = activeUnit(ws, id);
    String name = in.name() == null ? before.name() : OrgTreeRules.cleanName(in.name(), "Name");
    UnitKind kind = in.kind() == null ? before.kind() : in.kind();
    OrgTreeRules.checkKind(kind, before.parentId() == null);
    UUID head = in.clearHead() ? null : before.headSeatId();
    if (in.headSeatId() != null) {
      Seat seat = store.seat(ws, in.headSeatId()).orElseThrow(() -> new NotFoundException("Seat", in.headSeatId()));
      Unit seatUnit = store.unit(ws, seat.unitId()).orElseThrow();
      OrgTreeRules.checkHeadSeat(before, seat, seatUnit);
      head = seat.id();
    }
    int sort = in.sort() == null ? before.sort() : in.sort();
    Unit after = store.updateUnit(ws, id, kind, name, sort, head);
    if (in.parentId() != null && !in.parentId().equals(before.parentId())) {
      Unit parent = activeUnit(ws, in.parentId());
      OrgTreeRules.checkMove(before, parent);
      after = store.moveUnit(ws, id, parent.id(), sort);
    }
    guard.changed(ctx, "unit_changed", name, before, after);
    return after;
  }

  @Transactional
  public void archiveUnit(Access access, UUID id) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    Unit unit = activeUnit(ws, id);
    OrgTreeRules.checkArchiveUnit(unit, store.activeChildren(ws, id), store.activeSeats(ws, id));
    blueprints.requireUnused(ws, "unit", id, unit.name());
    store.archiveUnit(ws, id);
    guard.changed(ctx, "unit_archived", unit.name(), unit, null);
  }

  private Unit activeUnit(UUID ws, UUID id) {
    return store.unit(ws, id).filter(Unit::active).orElseThrow(() -> new NotFoundException("Unit", id));
  }
}
