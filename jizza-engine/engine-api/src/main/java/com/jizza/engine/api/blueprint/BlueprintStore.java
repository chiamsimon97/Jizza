package com.jizza.engine.api.blueprint;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage for blueprints and their versions (spec 4.2). A draft is a version row not yet published,
 * at most one per blueprint; a published version never changes, so running jobs keep the one they
 * started on. Every call names the account, and a row of another account reads as missing.
 */
public interface BlueprintStore {

  record Blueprint(UUID id, UUID workspaceId, UUID ownerUnitId, String name, String description, String kind,
                   String status, Integer currentVersion, String numberPrefix, JsonNode startRule,
                   boolean allowConfidential, String templateOrigin, UUID createdByUserId,
                   String createdByName, Instant createdAt, Instant updatedAt, long version) {
    public boolean archived() { return "archived".equals(status); }

    public boolean company() { return "company".equals(kind); }
  }

  record Version(UUID id, UUID workspaceId, UUID blueprintId, int version, JsonNode graph, JsonNode startForm,
                 JsonNode handBack, JsonNode defaults, Instant publishedAt, UUID publishedByUserId,
                 String publishedByName, JsonNode checkReport, Instant updatedAt) {
    public boolean published() { return publishedAt != null; }
  }

  List<Blueprint> blueprints(UUID workspaceId);

  Optional<Blueprint> blueprint(UUID workspaceId, UUID id);

  Blueprint insertBlueprint(UUID workspaceId, UUID ownerUnitId, String name, String description, String kind,
                            String numberPrefix, JsonNode startRule, boolean allowConfidential,
                            String templateOrigin, UUID createdByUserId, String createdByName);

  Blueprint updateBlueprint(UUID workspaceId, UUID id, String name, String description, String numberPrefix,
                            JsonNode startRule, boolean allowConfidential);

  void archiveBlueprint(UUID workspaceId, UUID id);

  // ── Versions ──────────────────────────────────────────────────────────────

  Optional<Version> draft(UUID workspaceId, UUID blueprintId);

  Optional<Version> version(UUID workspaceId, UUID blueprintId, int version);

  /** Published versions, newest first. */
  List<Version> versions(UUID workspaceId, UUID blueprintId);

  /** The current published version of every blueprint that has one and is not archived. */
  List<Version> currentVersions(UUID workspaceId);

  /** Creates the draft (numbered after the newest version) or replaces its content. */
  Version saveDraft(UUID workspaceId, UUID blueprintId, JsonNode graph, JsonNode startForm, JsonNode handBack,
                    JsonNode defaults, JsonNode checkReport);

  void discardDraft(UUID workspaceId, UUID blueprintId);

  /** Freezes the draft as a published version and makes it the blueprint's current one. */
  Version publishDraft(UUID workspaceId, UUID blueprintId, UUID publishedByUserId, String publishedByName,
                       JsonNode checkReport);
}
