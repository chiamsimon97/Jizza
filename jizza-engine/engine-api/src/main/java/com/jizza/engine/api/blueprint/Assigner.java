package com.jizza.engine.api.blueprint;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Assignment (spec 2.8, 5.4) as pure functions over a snapshot of the organization, so the fixtures
 * test it without a database: seat holder, head of unit, team queue, round robin and least busy,
 * the "not the person who held stage X" rule, the vacant-seat and away rules, and the rule that
 * nobody decides a gate on their own job. It never uses a model.
 */
public interface Assigner {

  record Seat(UUID id, UUID unitId, UUID positionId, int sort, String title, UUID reportsToSeatId,
              UUID holderUserId, String holderName, String plannedName) {
    public boolean vacant() { return holderUserId == null; }
  }

  record Unit(UUID id, UUID parentId, UUID headSeatId, String name, String path) {}

  /** A member who is away today, and who stands in for them (null when nobody does). */
  record Away(UUID standInUserId) {}

  /**
   * @param away members away today
   * @param openStages each person's open stages in this organization
   * @param lastAssigned when a seat was last given a stage
   * @param lastRoundRobinSeat the seat that last got this stage of this blueprint, or null
   */
  record Snapshot(Map<UUID, Seat> seats, Map<UUID, Unit> units, Map<UUID, Away> away,
                  Map<UUID, Integer> openStages, Map<UUID, Instant> lastAssigned, UUID lastRoundRobinSeat,
                  UUID ownerUserId, Map<UUID, String> names) {}

  /**
   * @param posterSeatId the seat the job was posted from, or null
   * @param subjectUserIds people the job is about (a person field marked subject)
   * @param excludedUserIds people who held a stage this one must keep away from
   */
  record Request(BlueprintCodec.StageSpec spec, boolean gate, UUID posterUserId, UUID posterSeatId,
                 Set<UUID> subjectUserIds, Set<UUID> excludedUserIds, JsonNode startValues, JsonNode record) {}

  enum Kind { PERSON, QUEUE, NONE }

  /**
   * The outcome. A person comes with the seat and the unit; a queue with who may claim; NONE means a
   * gate had no independent approver ("recorded and continues"). {@code explanation} goes into the
   * stage's "entered" event, and {@code badge} ("vacant seat", "acting for …") onto the card.
   */
  record Assignment(Kind kind, UUID unitId, UUID seatId, UUID userId, String userName, UUID actingForUserId,
                    boolean includeBelow, List<UUID> positionIds, String badge, String explanation) {}

  Assignment assign(Snapshot snapshot, Request request);

  /** Who may claim a queued stage: members with a seat in the unit (and below) with one of the positions. */
  List<Seat> claimants(Snapshot snapshot, UUID unitId, boolean includeBelow, List<UUID> positionIds);
}
