package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.PermissionCatalog;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.organization.OrgRecords.GrantScope;
import com.jizza.engine.api.organization.OrgRecords.Level;
import com.jizza.engine.api.organization.OrgRecords.Position;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Levels (the organization's ladder) and positions (reusable titles with grants), spec 2.4 and 2.5.
 * A grant names one of the fourteen Blueprints permissions and, optionally, a scope of its own; it
 * can only ever give what the holder's account role allows, which is checked when it is used, not here.
 */
@Service
public class OrgPositionUseCase {

  private final OrgGuard guard;
  private final OrgStore store;
  private final PermissionCatalog catalog;
  private final BlueprintUseCase blueprints;

  public OrgPositionUseCase(OrgGuard guard, OrgStore store, PermissionCatalog catalog, BlueprintUseCase blueprints) {
    this.blueprints = blueprints;
    this.guard = guard;
    this.store = store;
    this.catalog = catalog;
  }

  @Transactional(readOnly = true)
  public List<Level> levels(Access access) {
    return store.levels(guard.enabled(access).workspaceId());
  }

  @Transactional(readOnly = true)
  public List<Position> positions(Access access) {
    return store.positions(guard.enabled(access).workspaceId());
  }

  @Transactional
  public Level createLevel(Access access, Integer rank, String name, GrantScope startingScope) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    int r = checkRank(ws, rank, null);
    Level level = store.insertLevel(ws, r, OrgTreeRules.cleanName(name, "Name"), scope(startingScope));
    guard.changed(ctx, "level_created", level.name(), null, level);
    return level;
  }

  @Transactional
  public Level updateLevel(Access access, UUID id, Integer rank, String name, GrantScope startingScope) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    Level before = store.level(ws, id).orElseThrow(() -> new NotFoundException("Level", id));
    Level after = store.updateLevel(ws, id, rank == null ? before.rank() : checkRank(ws, rank, id),
        name == null ? before.name() : OrgTreeRules.cleanName(name, "Name"),
        startingScope == null ? before.startingScope() : startingScope);
    guard.changed(ctx, "level_changed", after.name(), before, after);
    return after;
  }

  @Transactional
  public void deleteLevel(Access access, UUID id) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    Level level = store.level(ws, id).orElseThrow(() -> new NotFoundException("Level", id));
    int used = store.positionsOnLevel(ws, id);
    if (used > 0) {
      throw new ConflictException("This level is used by " + used + (used == 1 ? " position" : " positions")
          + ". Move them to another level first.");
    }
    store.deleteLevel(ws, id);
    guard.changed(ctx, "level_removed", level.name(), level, null);
  }

  @Transactional
  public Position createPosition(Access access, String name, UUID levelId, GrantScope scope, JsonNode grants) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    String clean = OrgTreeRules.cleanName(name, "Name");
    checkNameFree(ws, clean, null);
    Level level = store.level(ws, levelId).orElseThrow(() -> new ValidationException("Choose a level."));
    Position position = store.insertPosition(ws, clean, level.id(),
        scope == null ? level.startingScope() : scope, checkGrants(grants), null);
    guard.changed(ctx, "position_created", clean, null, position);
    return position;
  }

  @Transactional
  public Position updatePosition(Access access, UUID id, String name, UUID levelId, GrantScope scope,
                                 JsonNode grants) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    Position before = store.position(ws, id).filter(Position::active)
        .orElseThrow(() -> new NotFoundException("Position", id));
    String clean = name == null ? before.name() : OrgTreeRules.cleanName(name, "Name");
    checkNameFree(ws, clean, id);
    UUID level = levelId == null ? before.levelId()
        : store.level(ws, levelId).orElseThrow(() -> new ValidationException("Choose a level.")).id();
    Position after = store.updatePosition(ws, id, clean, level, scope == null ? before.scope() : scope,
        grants == null ? before.grants() : checkGrants(grants));
    guard.changed(ctx, "position_changed", clean, before, after);
    return after;
  }

  /** Removes a position nobody sits in; one that seats use is refused. */
  @Transactional
  public void deletePosition(Access access, UUID id) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    Position position = store.position(ws, id).filter(Position::active)
        .orElseThrow(() -> new NotFoundException("Position", id));
    int used = store.seatsOnPosition(ws, id);
    if (used > 0) {
      throw new ConflictException("This position is used by " + used + (used == 1 ? " seat" : " seats")
          + ". Give those seats another position first.");
    }
    blueprints.requireUnused(ws, "position", id, position.name());
    store.archivePosition(ws, id);
    guard.changed(ctx, "position_removed", position.name(), position, null);
  }

  private int checkRank(UUID ws, Integer rank, UUID self) {
    if (rank == null || rank < 1 || rank > 20) throw new ValidationException("The rank is a number from 1 to 20.");
    boolean taken = store.levels(ws).stream().anyMatch(l -> l.rank() == rank && !l.id().equals(self));
    if (taken) throw new ConflictException("Another level already has rank " + rank + ".");
    return rank;
  }

  private void checkNameFree(UUID ws, String name, UUID self) {
    boolean taken = store.positions(ws).stream()
        .anyMatch(p -> p.name().equalsIgnoreCase(name) && !p.id().equals(self));
    if (taken) throw new ConflictException("There is already a position called " + name + ".");
  }

  private static GrantScope scope(GrantScope s) {
    if (s == null) throw new ValidationException("Choose a starting scope.");
    return s;
  }

  /**
   * The grants as stored: a list of {permission, scope?} with lower-case scopes. Each permission is
   * one of the Blueprints permissions, none repeats at one scope, and each comes with the
   * permissions it depends on, as the catalogue says (a manager of jobs also sees them).
   */
  private JsonNode checkGrants(JsonNode grants) {
    var out = Json.mapper().createArrayNode();
    if (grants == null || grants.isNull()) return out;
    if (!grants.isArray()) throw new ValidationException("Grants are a list of permissions.");
    Set<String> held = new LinkedHashSet<>();
    Set<String> seen = new HashSet<>();
    for (JsonNode g : grants) {
      String permission = g.path("permission").asText("");
      if (!Permissions.ORG.contains(permission)) {
        throw new ValidationException("'" + permission + "' is not a permission a position can grant.");
      }
      String scope = g.path("scope").isMissingNode() || g.path("scope").isNull() ? null : g.path("scope").asText("");
      GrantScope parsed = null;
      if (scope != null) {
        try {
          parsed = GrantScope.of(scope);
        } catch (IllegalArgumentException e) {
          throw new ValidationException("A scope is one of org, subtree, unit or seat.");
        }
      }
      if (!seen.add(permission + "@" + parsed)) {
        throw new ValidationException("'" + permission + "' is granted twice at the same scope.");
      }
      held.add(permission);
      var node = out.addObject().put("permission", permission);
      if (parsed != null) node.put("scope", parsed.db());
    }
    for (String permission : held) {
      for (String dependency : catalog.find(permission).map(d -> d.dependencies()).orElse(List.of())) {
        if (!held.contains(dependency)) {
          throw new ValidationException("'" + permission + "' needs '" + dependency + "' as well.");
        }
      }
    }
    return out;
  }
}
