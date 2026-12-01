package com.jizza.engine.api.organization;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The template packs that ship with the code (spec 2.11, 5.9): reviewed JSON files, never edited at runtime.
 * A pack belongs to one plan ({@code organization} or {@code family}); the installer copies it into an
 * account's own tables.
 */
public interface TemplateCatalog {

  /** A pack as shipped. {@code content} is the whole file; the installer reads units, positions and blueprints from it. */
  record Pack(String key, int version, String plan, String name, String description, JsonNode content) {}

  List<Pack> packs();

  Optional<Pack> pack(String key);

  /** The pack-defined key of {@code origin} ({@code <pack>@<version>#<item>}) is the part after the hash. */
  static String origin(String packKey, int version, String item) {
    return packKey + "@" + version + "#" + item;
  }

  /** A record of one install, kept for the post-install checklist. */
  record Install(UUID id, UUID workspaceId, String packKey, int packVersion, String mode, UUID installedByUserId,
                 Instant installedAt, JsonNode report) {}

  /** What the installer needs besides the tree and the blueprints: the install log and the repeats. */
  interface Store {

    Install record(UUID workspaceId, String packKey, int packVersion, String mode, UUID installedBy, JsonNode report);

    List<Install> installs(UUID workspaceId);

    // ── Repeats (spec 2.6) ─────────────────────────────────────────────────

    record Repeat(UUID id, UUID workspaceId, UUID blueprintId, String title, JsonNode startValues, UUID fromSeatId,
                  JsonNode schedule, Instant nextAt, boolean on, Instant lastPostedAt, String templateOrigin,
                  UUID createdByUserId, Instant createdAt, Instant updatedAt, long version) {}

    List<Repeat> repeats(UUID workspaceId, UUID blueprintId);

    Optional<Repeat> repeat(UUID workspaceId, UUID id);

    Repeat insertRepeat(UUID workspaceId, UUID blueprintId, String title, JsonNode startValues, UUID fromSeatId,
                        JsonNode schedule, Instant nextAt, boolean on, String templateOrigin, UUID createdBy);

    Repeat updateRepeat(UUID workspaceId, UUID id, String title, JsonNode startValues, UUID fromSeatId,
                        JsonNode schedule, Instant nextAt, boolean on);

    boolean deleteRepeat(UUID workspaceId, UUID id);

    /** Repeats that are on and due, oldest first; {@code onlyWorkspace} may be null for every account. */
    List<Repeat> dueRepeats(UUID onlyWorkspace, Instant now, int limit);

    /** Moves a repeat on after it was posted or skipped. */
    void advanceRepeat(UUID workspaceId, UUID id, Instant nextAt, Instant lastPostedAt);
  }
}
