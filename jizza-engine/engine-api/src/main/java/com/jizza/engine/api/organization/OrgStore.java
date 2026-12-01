package com.jizza.engine.api.organization;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage for an organization's settings, tree, seats, positions and levels, and its change log.
 * Policy-free: who may do what is decided by the callers. Every call names the account, and a row
 * that belongs to another account reads as missing.
 */
public interface OrgStore {

  /** Serializes structural changes to one account until the transaction ends. */
  void lock(UUID workspaceId);

  // ── Settings ──────────────────────────────────────────────────────────────

  Optional<OrgRecords.Settings> settings(UUID workspaceId);

  /** Creates the account's settings with Jizza's defaults and the given calendar and prefix. */
  OrgRecords.Settings enable(UUID workspaceId, JsonNode calendar, String jobPrefix);

  OrgRecords.Settings updateSettings(UUID workspaceId, JsonNode calendar, boolean agentsMayRead,
                                     boolean agentsMayRemember, JsonNode escalation, String jobPrefix);

  // ── Unit notes (spec 2.12) ────────────────────────────────────────────────

  /** Newest first. */
  List<OrgRecords.UnitNote> unitNotes(UUID workspaceId, UUID unitId);

  OrgRecords.UnitNote addUnitNote(UUID workspaceId, UUID unitId, String body, UUID authorUserId, String authorName);

  Optional<OrgRecords.UnitNote> unitNote(UUID workspaceId, UUID noteId);

  boolean deleteUnitNote(UUID workspaceId, UUID noteId);

  int countUnitNotes(UUID workspaceId, UUID unitId);

  // ── Holidays (spec 2.9) ───────────────────────────────────────────────────

  List<OrgRecords.Holiday> holidays(UUID workspaceId);

  /** Adds the day, or renames it when it is already a holiday. */
  OrgRecords.Holiday saveHoliday(UUID workspaceId, java.time.LocalDate day, String name);

  boolean deleteHoliday(UUID workspaceId, UUID id);

  // ── Levels ────────────────────────────────────────────────────────────────

  List<OrgRecords.Level> levels(UUID workspaceId);

  Optional<OrgRecords.Level> level(UUID workspaceId, UUID id);

  OrgRecords.Level insertLevel(UUID workspaceId, int rank, String name, OrgRecords.GrantScope scope);

  OrgRecords.Level updateLevel(UUID workspaceId, UUID id, int rank, String name,
                               OrgRecords.GrantScope scope);

  int positionsOnLevel(UUID workspaceId, UUID levelId);

  void deleteLevel(UUID workspaceId, UUID id);

  // ── Units ─────────────────────────────────────────────────────────────────

  /** All units of the account, active and archived, in tree order. */
  List<OrgRecords.Unit> units(UUID workspaceId);

  Optional<OrgRecords.Unit> unit(UUID workspaceId, UUID id);

  Optional<OrgRecords.Unit> root(UUID workspaceId);

  /** Inserts a unit; the path is its parent's path plus its own id. */
  OrgRecords.Unit insertUnit(UUID workspaceId, UUID parentId, OrgRecords.UnitKind kind, String name,
                             int sort, String templateOrigin);

  OrgRecords.Unit updateUnit(UUID workspaceId, UUID id, OrgRecords.UnitKind kind, String name,
                             int sort, UUID headSeatId);

  /** Re-parents a unit; every unit below it takes the new path prefix. */
  OrgRecords.Unit moveUnit(UUID workspaceId, UUID id, UUID newParentId, int sort);

  void archiveUnit(UUID workspaceId, UUID id);

  int activeChildren(UUID workspaceId, UUID unitId);

  int activeSeats(UUID workspaceId, UUID unitId);

  // ── Positions ─────────────────────────────────────────────────────────────

  List<OrgRecords.Position> positions(UUID workspaceId);

  Optional<OrgRecords.Position> position(UUID workspaceId, UUID id);

  OrgRecords.Position insertPosition(UUID workspaceId, String name, UUID levelId,
                                     OrgRecords.GrantScope scope, JsonNode grants,
                                     String templateOrigin);

  OrgRecords.Position updatePosition(UUID workspaceId, UUID id, String name, UUID levelId,
                                     OrgRecords.GrantScope scope, JsonNode grants);

  int seatsOnPosition(UUID workspaceId, UUID positionId);

  void archivePosition(UUID workspaceId, UUID id);

  // ── Seats ─────────────────────────────────────────────────────────────────

  List<OrgRecords.Seat> seats(UUID workspaceId);

  Optional<OrgRecords.Seat> seat(UUID workspaceId, UUID id);

  List<OrgRecords.Seat> seatsHeldBy(UUID workspaceId, UUID userId);

  OrgRecords.Seat insertSeat(UUID workspaceId, UUID unitId, UUID positionId, String title,
                             UUID reportsToSeatId, String plannedName, String plannedEmail, int sort,
                             String templateOrigin);

  OrgRecords.Seat updateSeat(UUID workspaceId, UUID id, UUID unitId, UUID positionId, String title,
                             UUID reportsToSeatId, String plannedName, String plannedEmail, int sort);

  /** Puts a person in the seat, or empties it when {@code userId} is null. */
  OrgRecords.Seat setHolder(UUID workspaceId, UUID seatId, UUID userId, String holderName);

  void archiveSeat(UUID workspaceId, UUID id);

  /** Clears a seat's head mark wherever it points. */
  void clearHeadSeat(UUID workspaceId, UUID seatId);

  // ── Member profiles ───────────────────────────────────────────────────────

  Optional<OrgRecords.Profile> profile(UUID workspaceId, UUID userId);

  List<OrgRecords.Profile> profiles(UUID workspaceId);

  void saveProfile(UUID workspaceId, UUID userId, String displayName, String displayTitle);

  void deleteProfile(UUID workspaceId, UUID userId);

  void saveAway(UUID workspaceId, UUID userId, LocalDate from, LocalDate to, UUID standInUserId);

  /** Whether a leave asked to move unstarted stages when it begins, and whether that has been done. */
  void saveAwayMove(UUID workspaceId, UUID userId, boolean move, boolean moved);

  Optional<OrgRecords.AwayFlags> awayFlags(UUID workspaceId, UUID userId);

  /** Profiles with out-of-office dates, in one account or (null) in every account. */
  List<OrgRecords.Profile> awayProfiles(UUID workspaceIdOrNull);

  // ── Seat invitations ──────────────────────────────────────────────────────

  void linkInvitation(UUID invitationId, UUID seatId);

  Optional<UUID> seatOfInvitation(UUID invitationId);

  // ── Change log (append-only) ──────────────────────────────────────────────

  void log(UUID workspaceId, UUID actorUserId, String actorName, String kind, String target,
           JsonNode before, JsonNode after);

  List<OrgRecords.Change> changes(UUID workspaceId, int limit);

  // ── Account facts ─────────────────────────────────────────────────────────

  /** Names of the shared accounts this person owns that have at least one other member. */
  List<String> sharedAccountsWithOthers(UUID ownerUserId);
}
