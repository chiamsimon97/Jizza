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

  /**
   * Which of a member's own agents may use one lent app (an organization's MCP server or API
   * connector). A connected app is not a grant to every agent: with no choice saved, only the
   * member's Jizza may use it; a saved empty list means none.
   */
  record AgentChoice(UUID workspaceId, String kind, UUID sourceId, List<UUID> agentIds) {}

  /** Every choice the member has saved. */
  List<AgentChoice> agentChoices(UUID userId);

  /** Saves the member's choice for one lent app, replacing any earlier one. */
  void chooseAgents(UUID userId, UUID workspaceId, String kind, UUID sourceId, List<UUID> agentIds);

  /** For a JSON list of names. */
  static List<String> names(JsonNode node) {
    if (node == null || !node.isArray()) return List.of();
    List<String> out = new java.util.ArrayList<>();
    node.forEach(n -> { if (n.isTextual() && !n.asText().isBlank()) out.add(n.asText()); });
    return out;
  }
}
