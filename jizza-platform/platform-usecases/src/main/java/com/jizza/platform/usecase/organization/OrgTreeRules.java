package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgRecords.UnitKind;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The rules of the org tree and of seats (spec 2.2, 2.3), as pure functions over rows already read,
 * so the Acme Soft tree can test them without a database.
 */
public final class OrgTreeRules {

  public static final int NAME_MAX = 100;
  public static final int NOTE_MAX = 500;

  private OrgTreeRules() {}

  /** A unit's materialised path: its parent's path plus its own id, each followed by a slash. */
  public static String pathOf(String parentPath, UUID id) {
    return (parentPath == null ? "/" : parentPath) + id + "/";
  }

  /** True when the path is the ancestor's own or lies below it. Ids end in a slash, so no false match. */
  public static boolean inSubtree(String path, String ancestorPath) {
    return path != null && ancestorPath != null && path.startsWith(ancestorPath);
  }

  /** What a unit's path becomes when its subtree moves from one prefix to another. */
  public static String rebase(String path, String oldPrefix, String newPrefix) {
    if (!inSubtree(path, oldPrefix)) throw new IllegalArgumentException("not in the moved subtree");
    return newPrefix + path.substring(oldPrefix.length());
  }

  public static void checkMove(Unit unit, Unit newParent) {
    if (unit.parentId() == null) {
      throw new ValidationException("The top of the tree can't be moved.");
    }
    if (!newParent.active()) throw new ValidationException("Choose a unit that is not archived.");
    if (inSubtree(newParent.path(), unit.path())) {
      throw new ValidationException("A unit can't move under itself or a unit below it.");
    }
  }

  public static void checkKind(UnitKind kind, boolean root) {
    if (kind == null) throw new ValidationException("Choose what kind of unit this is.");
    if (root && !kind.isRoot()) {
      throw new ValidationException("The top of the tree is a company or a household.");
    }
    if (!root && kind.isRoot()) {
      throw new ValidationException("Only the top of the tree is a company or a household.");
    }
  }

  /** The head seat is a seat of the unit or of a unit below it (spec 2.2). */
  public static void checkHeadSeat(Unit unit, Seat seat, Unit seatUnit) {
    if (!seat.active()) throw new ValidationException("That seat is archived.");
    if (!inSubtree(seatUnit.path(), unit.path())) {
      throw new ValidationException("The head seat must be a seat of this unit or of a unit below it.");
    }
  }

  public static void checkArchiveUnit(Unit unit, int activeChildren, int activeSeats) {
    if (unit.parentId() == null) {
      throw new ConflictException("The top of the tree can't be archived.");
    }
    if (activeChildren > 0) {
      throw new ConflictException("This unit still has " + activeChildren + " units below it. "
          + "Move or archive them first.");
    }
    if (activeSeats > 0) {
      throw new ConflictException("This unit still has " + activeSeats + (activeSeats == 1
          ? " seat" : " seats") + ". Move or archive them first.");
    }
  }

  /**
   * Whom a seat reports to when none is chosen: the unit's head seat, or for the head itself the
   * nearest head seat above (spec 2.3). Null at the top.
   */
  public static UUID defaultReportsTo(Seat seat, Map<UUID, Unit> units) {
    Unit unit = units.get(seat.unitId());
    while (unit != null) {
      if (unit.headSeatId() != null && !unit.headSeatId().equals(seat.id())) return unit.headSeatId();
      unit = unit.parentId() == null ? null : units.get(unit.parentId());
    }
    return null;
  }

  public static List<Seat> heldBy(Collection<Seat> seats, UUID userId) {
    return seats.stream().filter(s -> userId != null && userId.equals(s.holderUserId())).toList();
  }

  public static void checkHandOver(Seat seat, UUID newHolder, String note) {
    if (seat.vacant()) throw new ValidationException("This seat is vacant; seat a person instead.");
    if (seat.holderUserId().equals(newHolder)) {
      throw new ValidationException("That person already holds this seat.");
    }
    if (note == null || note.isBlank()) throw new ValidationException("Write a short hand-over note.");
    if (note.length() > NOTE_MAX) {
      throw new ValidationException("The hand-over note is limited to " + NOTE_MAX + " characters.");
    }
  }

  /** A required, trimmed, bounded name or title. */
  public static String cleanName(String raw, String what) {
    String name = raw == null ? "" : raw.trim();
    if (name.isEmpty()) throw new ValidationException(what + " is required.");
    if (name.length() > NAME_MAX) {
      throw new ValidationException(what + " is limited to " + NAME_MAX + " characters.");
    }
    return name;
  }
}
