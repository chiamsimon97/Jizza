package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.organization.OrgRecords.GrantScope;
import com.jizza.engine.api.organization.OrgRecords.Position;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * Who may do what, as pure functions (spec 2.5). A person may do something when the permission is
 * allowed by their account role (the ceiling, read from the catalogue) and granted by one of their
 * positions, within that grant's scope. Two exceptions, because a new organization has no seats:
 * the Owner holds every org permission at scope org, and an Admin holds the structure permissions at
 * scope org. Everything about jobs comes from positions, for an Admin too.
 */
public final class OrgGrants {

  private OrgGrants() {}

  public enum Source { OWNER, ADMIN, POSITION }

  /** One permission a person holds, where it applies and what gave it. */
  public record Grant(String permission, GrantScope scope, Source source, UUID seatId, UUID unitId,
                      String seatTitle, String positionName) {}

  /** A grant a position makes that the account role does not allow, so it has no effect. */
  public record Blocked(String permission, GrantScope scope, UUID seatId, String seatTitle,
                        String positionName, WorkspaceRole role, String reason) {}

  public record Effective(UUID userId, WorkspaceRole role, List<Grant> grants, List<Blocked> blocked) {
    public static Effective none(UUID userId) {
      return new Effective(userId, null, List.of(), List.of());
    }

    public boolean member() { return role != null; }

    public List<Grant> of(String permission) {
      return grants.stream().filter(g -> g.permission().equals(permission)).toList();
    }

    public Set<String> permissions() {
      Set<String> out = new LinkedHashSet<>();
      for (Grant g : grants) out.add(g.permission());
      return out;
    }

    /** Whether the person holds the permission anywhere in the tree. */
    public boolean holds(String permission) {
      return grants.stream().anyMatch(g -> g.permission().equals(permission));
    }

    /** Whether some grant of the permission covers the unit (scope seat covers no unit). */
    public boolean coversUnit(String permission, OrgSnapshot snapshot, UUID unitId) {
      for (Grant g : grants) {
        if (!g.permission().equals(permission)) continue;
        if (OrgGrants.covers(g, snapshot, unitId)) return true;
      }
      return false;
    }
  }

  /** A grant in a position's list, with the scope it names or null for the position's own. */
  public record PositionGrant(String permission, GrantScope scope) {}

  public static List<PositionGrant> grantsOf(Position position) {
    return parse(position.grants());
  }

  public static List<PositionGrant> parse(JsonNode grants) {
    List<PositionGrant> out = new ArrayList<>();
    if (grants == null || !grants.isArray()) return out;
    for (JsonNode g : grants) {
      String permission = g.path("permission").asText(null);
      if (permission == null) continue;
      String scope = g.path("scope").asText(null);
      out.add(new PositionGrant(permission, scope == null || scope.isBlank() ? null : GrantScope.of(scope)));
    }
    return out;
  }

  /**
   * The person's effective grants. {@code ceiling} answers whether an account role allows a
   * permission in this account's plan; it is the catalogue's word and is never widened here.
   */
  public static Effective effective(OrgSnapshot snapshot, UUID userId,
                                    BiPredicate<WorkspaceRole, String> ceiling) {
    WorkspaceRole role = snapshot.roleOf(userId);
    if (role == null) return Effective.none(userId);
    List<Grant> grants = new ArrayList<>();
    List<Blocked> blocked = new ArrayList<>();

    if (role == WorkspaceRole.OWNER) {
      for (String p : Permissions.ORG) {
        if (ceiling.test(role, p)) grants.add(new Grant(p, GrantScope.ORG, Source.OWNER, null, null, null, "Owner"));
      }
    } else if (role == WorkspaceRole.ADMIN) {
      for (String p : Permissions.ORG_ADMIN_STRUCTURE) {
        if (ceiling.test(role, p)) grants.add(new Grant(p, GrantScope.ORG, Source.ADMIN, null, null, null, "Admin"));
      }
    }

    for (Seat seat : snapshot.seatsHeldBy(userId)) {
      Position position = snapshot.positions().get(seat.positionId());
      if (position == null || !position.active()) continue;
      for (PositionGrant g : grantsOf(position)) {
        if (!Permissions.ORG.contains(g.permission())) continue;
        GrantScope scope = g.scope() != null ? g.scope() : position.scope();
        if (ceiling.test(role, g.permission())) {
          Grant grant = new Grant(g.permission(), scope, Source.POSITION, seat.id(), seat.unitId(),
              seat.title(), position.name());
          if (!grants.contains(grant)) grants.add(grant);
        } else {
          blocked.add(new Blocked(g.permission(), scope, seat.id(), seat.title(), position.name(), role,
              "The account role " + role.name().toLowerCase(java.util.Locale.ROOT)
                  + " does not allow this permission, so the position cannot give it."));
        }
      }
    }
    return new Effective(userId, role, List.copyOf(grants), List.copyOf(blocked));
  }

  /** Whether one grant reaches the unit: org everywhere, subtree below the seat's unit, unit only there. */
  public static boolean covers(Grant grant, OrgSnapshot snapshot, UUID unitId) {
    return switch (grant.scope()) {
      case ORG -> true;
      case SUBTREE -> grant.unitId() != null && snapshot.unitInSubtreeOf(unitId, grant.unitId());
      case UNIT -> grant.unitId() != null && grant.unitId().equals(unitId);
      case SEAT -> false;
    };
  }
}
