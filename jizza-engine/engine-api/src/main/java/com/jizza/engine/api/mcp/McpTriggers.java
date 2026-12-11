package com.jizza.engine.api.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * G27: "When something new arrives" for MCP apps. A trigger calls one read-only tool of a
 * connected MCP server on a timer and starts its workflows once per item it has not seen before.
 * The first check only takes note of what is already there.
 */
public interface McpTriggers {

  record Trigger(UUID id, UUID serverId, String serverName, String label, String tool,
                 JsonNode arguments, String itemsPath, String idField, int pollIntervalMinutes,
                 boolean enabled, Instant lastPolledAt, String lastError, int lastFound,
                 List<UUID> workflowIds) {}

  /** Null fields keep what is there when updating. */
  record Settings(String label, String tool, JsonNode arguments, String itemsPath, String idField,
                  Integer pollIntervalMinutes, Boolean enabled) {}

  /** What one check found: how many items, how many new, and the first few new ones. */
  record Check(boolean ok, String error, int items, int fresh, List<JsonNode> sample,
               int runsStarted) {}

  List<Trigger> list(UUID userId);

  Trigger create(UUID userId, UUID serverId, Settings settings);

  Trigger update(UUID userId, UUID triggerId, Settings settings);

  void delete(UUID userId, UUID triggerId);

  /** Calls the tool now and shows what it finds, without starting anything or remembering it. */
  Check test(UUID userId, UUID triggerId);

  /** Checks a trigger for new items and starts its workflows for them. */
  Check check(UUID triggerId);

  /** The trigger that starts this workflow, or none. */
  void setWorkflowTrigger(UUID userId, UUID workflowId, UUID triggerId);
}
