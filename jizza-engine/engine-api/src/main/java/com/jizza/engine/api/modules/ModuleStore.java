package com.jizza.engine.api.modules;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The Module Builder's tables (V123): modules under an agent, their pages and published versions,
 * record types, and the rows Jizza keeps for record types that come from no tool.
 */
public interface ModuleStore {

  record Module(UUID id, UUID userId, UUID agentId, String name, String icon, JsonNode theme,
                int position, UUID orgId, String orgStatus, String orgNote, Instant orgRequestedAt,
                UUID orgReviewedBy, Instant orgReviewedAt, String builtBy, Instant createdAt,
                Instant updatedAt) {}

  /**
   * @param approvedVersion the published version an organization last approved, which its members
   *                        see; null when none has been approved
   */
  record Page(UUID id, UUID moduleId, String slug, String title, int position, JsonNode draft,
              JsonNode published, int publishedVersion, Instant publishedAt, Instant updatedAt,
              Integer approvedVersion) {

    public Page(UUID id, UUID moduleId, String slug, String title, int position, JsonNode draft,
                JsonNode published, int publishedVersion, Instant publishedAt, Instant updatedAt) {
      this(id, moduleId, slug, title, position, draft, published, publishedVersion, publishedAt,
          updatedAt, null);
    }
  }

  record PageVersion(UUID id, UUID pageId, int version, JsonNode definition, UUID publishedBy,
                     Instant publishedAt) {}

  record RecordType(UUID id, UUID userId, UUID agentId, String name, String description,
                    JsonNode fields, JsonNode keyFields, JsonNode tags, String classification,
                    JsonNode source, boolean storesRows, Instant createdAt, Instant updatedAt) {}

  record Row(UUID id, UUID recordTypeId, UUID userId, JsonNode data, String keyHash,
             Instant createdAt, Instant updatedAt) {}

  // ── Modules ─────────────────────────────────────────────────────────────────

  List<Module> modules(UUID userId);

  List<Module> orgModules(UUID orgId, String status);

  Optional<Module> module(UUID id);

  Module insertModule(UUID userId, UUID agentId, String name, String icon, JsonNode theme,
                      String builtBy);

  Module updateModule(UUID id, String name, String icon, JsonNode theme, Integer position);

  Module setOrg(UUID id, UUID orgId, String status, String note, UUID reviewedBy);

  void deleteModule(UUID id);

  // ── Pages ───────────────────────────────────────────────────────────────────

  List<Page> pages(UUID moduleId);

  Optional<Page> page(UUID moduleId, String slug);

  Page insertPage(UUID moduleId, String slug, String title, int position, JsonNode draft);

  Page updatePage(UUID pageId, String title, Integer position, JsonNode draft);

  Page publish(UUID pageId, JsonNode definition, UUID by);

  List<PageVersion> versions(UUID pageId);

  /**
   * Marks every page's current published version as the one the organization approved, or, with
   * {@code approve} false, clears the approval (the module left or moved organization).
   */
  void approvePages(UUID moduleId, boolean approve);

  void deletePage(UUID pageId);

  // ── Record types and rows ───────────────────────────────────────────────────

  List<RecordType> recordTypes(UUID userId);

  Optional<RecordType> recordType(UUID id);

  RecordType saveRecordType(UUID id, UUID userId, UUID agentId, String name, String description,
                            JsonNode fields, JsonNode keyFields, JsonNode tags,
                            String classification, JsonNode source, boolean storesRows);

  void deleteRecordType(UUID id);

  List<Row> rows(UUID recordTypeId, int limit);

  Optional<Row> row(UUID recordTypeId, UUID rowId);

  Optional<Row> rowByKey(UUID recordTypeId, String keyHash);

  Row insertRow(UUID recordTypeId, UUID userId, JsonNode data, String keyHash);

  Row updateRow(UUID rowId, JsonNode data, String keyHash);

  boolean deleteRow(UUID recordTypeId, UUID rowId);

  int countRows(UUID recordTypeId);
}
