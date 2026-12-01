package com.jizza.engine.api.organization;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;

/** The rows of an organization's tree, as the store returns them (spec 4.1). */
public final class OrgRecords {

  private OrgRecords() {}

  /** Labels for display and templates; behaviour is the same for all of them (spec 2.2). */
  public enum UnitKind {
    COMPANY, HOUSEHOLD, DIVISION, DEPARTMENT, TEAM, SQUAD, FUNCTION, GUILD;

    public boolean isRoot() { return this == COMPANY || this == HOUSEHOLD; }

    public String db() { return name().toLowerCase(Locale.ROOT); }

    public static UnitKind of(String db) { return valueOf(db.toUpperCase(Locale.ROOT)); }
  }

  /** Where in the tree a position or grant applies (spec 2.5). */
  public enum GrantScope {
    ORG, SUBTREE, UNIT, SEAT;

    public String db() { return name().toLowerCase(Locale.ROOT); }

    public static GrantScope of(String db) { return valueOf(db.toUpperCase(Locale.ROOT)); }
  }

  public record Settings(UUID workspaceId, Instant enabledAt, JsonNode calendar,
                         boolean agentsMayRead, boolean agentsMayRemember, JsonNode escalation,
                         String jobPrefix, Instant updatedAt, long version) {}

  public record UnitNote(UUID id, UUID workspaceId, UUID unitId, String body, UUID authorUserId, String authorName,
                         Instant createdAt) {}

  public record Holiday(UUID id, UUID workspaceId, LocalDate day, String name) {}

  public record Level(UUID id, UUID workspaceId, int rank, String name, GrantScope startingScope) {}

  public record Unit(UUID id, UUID workspaceId, UUID parentId, UnitKind kind, String name,
                     UUID headSeatId, int sort, String path, String status, String templateOrigin,
                     long version) {
    public boolean active() { return "active".equals(status); }
  }

  public record Position(UUID id, UUID workspaceId, String name, UUID levelId, GrantScope scope,
                         JsonNode grants, String status, String templateOrigin, long version) {
    public boolean active() { return "active".equals(status); }
  }

  /**
   * A seat. {@code holderName} is only set while there is a holder; {@code invited} is true while a
   * request to join for this seat is pending.
   */
  public record Seat(UUID id, UUID workspaceId, UUID unitId, UUID positionId, String title,
                     UUID reportsToSeatId, UUID holderUserId, String holderName,
                     String plannedHolderName, String plannedHolderEmail, int sort, String status,
                     boolean invited, long version) {
    public boolean active() { return "active".equals(status); }

    public boolean vacant() { return holderUserId == null; }
  }

  public record Profile(UUID workspaceId, UUID userId, String displayName, String displayTitle,
                        LocalDate awayFrom, LocalDate awayTo, UUID standInUserId) {}

  public record AwayFlags(boolean move, boolean moved) {}

  public record Change(UUID id, UUID workspaceId, Instant at, UUID actorUserId, String actorName,
                       String kind, String target, JsonNode before, JsonNode after) {}
}
