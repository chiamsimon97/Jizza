package com.jizza.platform.api.rest;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.mcp.McpTriggers;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.api.util.RequiresPermission;
import com.jizza.engine.security.session.CurrentUser;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * G27: "When something new arrives" triggers for MCP apps. A trigger only ever calls a tool that
 * reads; a workflow picks it under "Starts when".
 */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/mcp-triggers")
public class McpTriggerController {

  public record TriggerInput(UUID serverId, String label, String tool, JsonNode arguments,
                             String itemsPath, String idField, Integer pollIntervalMinutes,
                             Boolean enabled) {
    McpTriggers.Settings settings() {
      return new McpTriggers.Settings(label, tool, arguments, itemsPath, idField,
          pollIntervalMinutes, enabled);
    }
  }

  private final McpTriggers triggers;

  public McpTriggerController(McpTriggers triggers) {
    this.triggers = triggers;
  }

  @RequiresPermission(Permissions.CONNECTOR_VIEW)
  @GetMapping
  public List<McpTriggers.Trigger> list() {
    return triggers.list(CurrentUser.userId());
  }

  @RequiresPermission(Permissions.CONNECTOR_MODIFY)
  @PostMapping
  public McpTriggers.Trigger create(@RequestBody TriggerInput input) {
    return triggers.create(CurrentUser.userId(), input.serverId(), input.settings());
  }

  @RequiresPermission(Permissions.CONNECTOR_MODIFY)
  @PatchMapping("/{id}")
  public McpTriggers.Trigger update(@PathVariable UUID id, @RequestBody TriggerInput input) {
    return triggers.update(CurrentUser.userId(), id, input.settings());
  }

  @RequiresPermission(Permissions.CONNECTOR_MODIFY)
  @DeleteMapping("/{id}")
  public void delete(@PathVariable UUID id) {
    triggers.delete(CurrentUser.userId(), id);
  }

  /** Calls the tool now and shows what is there and what would count as new. Starts nothing. */
  @RequiresPermission(Permissions.CONNECTOR_VIEW)
  @PostMapping("/{id}/test")
  public McpTriggers.Check test(@PathVariable UUID id) {
    return triggers.test(CurrentUser.userId(), id);
  }
}
