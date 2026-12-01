package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.organization.OrgRecords.Position;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Everything the access rules read about one organization: who is an active member with which
 * account role, the units, the seats in use and the positions. Built in memory by tests and from the
 * store by {@link OrgAccess}, so the rules of section 2.5 are one set of pure functions.
 */
public record OrgSnapshot(Map<UUID, WorkspaceRole> roles, Map<UUID, Unit> units, Map<UUID, Seat> seats,
                          Map<UUID, Position> positions) {

  public static OrgSnapshot of(Map<UUID, WorkspaceRole> roles, Collection<Unit> units,
                               Collection<Seat> seats, Collection<Position> positions) {
    return new OrgSnapshot(Map.copyOf(roles), index(units, Unit::id), index(seats, Seat::id),
        index(positions, Position::id));
  }

  private static <T> Map<UUID, T> index(Collection<T> rows, java.util.function.Function<T, UUID> id) {
    Map<UUID, T> out = new java.util.LinkedHashMap<>();
    for (T row : rows) out.put(id.apply(row), row);
    return out;
  }

  public WorkspaceRole roleOf(UUID userId) {
    return userId == null ? null : roles.get(userId);
  }

  public List<Seat> seatsHeldBy(UUID userId) {
    return seats.values().stream().filter(s -> s.active() && userId != null && userId.equals(s.holderUserId()))
        .toList();
  }

  /** Whether {@code unitId} is the unit of the seat or lies below it. */
  public boolean unitInSubtreeOf(UUID unitId, UUID ancestorUnitId) {
    Unit unit = units.get(unitId);
    Unit ancestor = units.get(ancestorUnitId);
    return unit != null && ancestor != null && OrgTreeRules.inSubtree(unit.path(), ancestor.path());
  }
}
