package com.jizza.engine.api.reach;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * An organization's connections lent to its members' own agents (Organization mode, phase 3): which
 * MCP server or API connector, to which position (or everyone), which of its tools, and whether a
 * call that changes something must be approved by the member first.
 */
public interface OrgLendStore {

  /**
   * One lend.
   *
   * @param kind       {@code mcp} or {@code api}
   * @param positionId null for every member
   * @param tools      tool (MCP) or action (API) names; empty lends every switched-on one
   */
  record Lend(UUID id, UUID workspaceId, String kind, UUID sourceId, UUID positionId,
              List<String> tools, boolean askFirst, UUID lentBy, Instant createdAt) {}

  List<Lend> list(UUID workspaceId);

  Optional<Lend> find(UUID workspaceId, UUID id);

  Lend insert(UUID workspaceId, String kind, UUID sourceId, UUID positionId, List<String> tools,
              boolean askFirst, UUID lentBy);

  boolean delete(UUID workspaceId, UUID id);

  /** For a JSON list of names. */
  static List<String> names(JsonNode node) {
    if (node == null || !node.isArray()) return List.of();
    List<String> out = new java.util.ArrayList<>();
    node.forEach(n -> { if (n.isTextual() && !n.asText().isBlank()) out.add(n.asText()); });
    return out;
  }
}
