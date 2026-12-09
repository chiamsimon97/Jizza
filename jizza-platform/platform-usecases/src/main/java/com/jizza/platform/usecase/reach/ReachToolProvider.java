package com.jizza.platform.usecase.reach;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.dto.AgentDto;
import com.jizza.engine.api.enums.ActionType;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.autonomy.ActionTypeSource;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.tool.ToolProvider;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.tool.ToolSpec;
import com.jizza.engine.api.util.Json;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Lets an agent ask how to reach an app before it works in it: which ways exist (MCP server, API
 * connector, a recording an RPA agent replays), which one to try first, and what to do when the app
 * has no way in yet. Read-only, so it is offered to every active agent.
 */
@Component
public class ReachToolProvider implements ToolProvider, ActionTypeSource {

  public static final String WAYS_IN = "apps_ways_in";

  private final AppReachUseCase reach;
  private final AgentDirectory agents;
  private final boolean enabled;

  public ReachToolProvider(AppReachUseCase reach, AgentDirectory agents,
                           @Value("${jizza.reach.ladder.enabled:true}") boolean enabled) {
    this.reach = reach;
    this.agents = agents;
    this.enabled = enabled;
  }

  @Override
  public List<ToolSpec> toolsFor(UUID agentId) {
    if (!enabled || owner(agentId).isEmpty()) return List.of();
    ObjectNode schema = Json.mapper().createObjectNode();
    schema.put("type", "object");
    ObjectNode props = schema.putObject("properties");
    props.putObject("app").put("type", "string")
        .put("description", "The app's name or web address, such as \"Zoho CRM\" or \"irctc.co.in\".");
    schema.putArray("required").add("app");
    return List.of(new ToolSpec(WAYS_IN,
        "Before working in an outside app, ask how Jizza reaches it. Returns the ways in, in the order "
            + "to try them: MCP server tools first, then API connector actions, then a saved recording an "
            + "RPA agent replays (run its workflow). Says what to suggest when the app has no way in yet.",
        schema, false));
  }

  @Override
  public boolean supports(UUID agentId, String toolName) {
    return enabled && WAYS_IN.equals(toolName);
  }

  @Override
  public ToolResult invoke(UUID agentId, ToolCall call) {
    Optional<UUID> user = owner(agentId);
    if (user.isEmpty()) return ToolResult.error("This agent has no owner.");
    String query = call.args() == null ? "" : call.args().path("app").asText("");
    if (query.isBlank()) return ToolResult.error("Say which app.");
    List<AppReachUseCase.App> found = reach.find(user.get(), query);
    ObjectNode out = Json.mapper().createObjectNode();
    out.put("asked", query);
    if (found.isEmpty()) {
      out.put("found", false);
      out.put("next", "Jizza has no way into " + query + " yet. Offer to connect it (Settings > "
          + "Connectors, an MCP server or an API connector) or to record it with an RPA agent. "
          + AppReachUseCase.teachHint(reach.list(user.get()).rpaAgents()));
      return ToolResult.ok(out);
    }
    out.put("found", true);
    ArrayNode apps = out.putArray("apps");
    for (AppReachUseCase.App app : found.subList(0, Math.min(3, found.size()))) {
      ObjectNode a = apps.addObject();
      a.put("app", app.name());
      a.put("key", app.key());
      if (app.chosen() == null) {
        a.put("next", "None of its ways is ready (signed out or switched off). Ask the person to "
            + "reconnect it in Settings > Connectors.");
      } else {
        a.put("tryFirst", app.chosen().label());
        a.put("next", guidance(app));
      }
      ArrayNode order = a.putArray("order");
      app.order().forEach(m -> order.add(m.label()));
      ArrayNode ways = a.putArray("ways");
      for (AppReachUseCase.Way w : app.ways()) {
        ObjectNode way = ways.addObject();
        way.put("method", w.method().label());
        way.put("name", w.name());
        way.put("ready", w.ready());
        if (w.runRef() != null) way.put("workflowId", w.runRef());
      }
      if (app.pin() != null) {
        a.put("pinnedByPerson", app.pin().method().label() + (app.pin().only() ? " only" : " first"));
      }
    }
    return ToolResult.ok(out);
  }

  private static String guidance(AppReachUseCase.App app) {
    return switch (app.chosen()) {
      case MCP -> "Use the " + app.name() + " MCP tools (names start with mcp_). Use a later way only "
          + "for a job they cannot do.";
      case API -> "Use the " + app.name() + " connector actions. Use a later way only for a job they "
          + "cannot do.";
      case RPA -> "Run the saved recording's workflow (workflowId) for the job it was recorded for; "
          + "for anything else, ask the person to record it.";
    };
  }

  @Override
  public Optional<ActionType> actionTypeOf(UUID agentId, String toolRef) {
    return WAYS_IN.equals(toolRef) ? Optional.of(ActionType.READ) : Optional.empty();
  }

  private Optional<UUID> owner(UUID agentId) {
    return agents.byId(agentId).filter(AgentDto::active).map(AgentDto::userId);
  }
}
