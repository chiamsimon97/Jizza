package com.jizza.engine.chat.background;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.background.BackgroundTasks;
import com.jizza.engine.api.tool.JsonSchemas;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.tool.ToolProvider;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.tool.ToolSpec;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.persistence.entity.AgentEntity;
import com.jizza.engine.persistence.repository.AgentRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * {@code start_background_task} (G18): Jizza proposes background work. It never starts by itself:
 * the person gets an approval with the parts, an estimate and the limits, and only then it runs.
 */
@Component
public class BackgroundTaskToolProvider implements ToolProvider {

  public static final String START = "start_background_task";

  private final AgentRepository agents;
  private final BackgroundTasks tasks;
  private final ToolSpec spec;

  public BackgroundTaskToolProvider(AgentRepository agents, @Lazy BackgroundTasks tasks) {
    this.agents = agents;
    this.tasks = tasks;
    this.spec = new ToolSpec(START,
        "Propose working on a big request in the background, when it needs many steps or would take "
            + "longer than one reply (\"research ten companies\", \"go through all my invoices\"). "
            + "Split it into 2 to 20 parts that can each be done in one go. The user is asked to "
            + "approve before anything starts, sees a checklist under Tasks, and is told when it's "
            + "done or stuck. Don't use it for something you can answer now.",
        JsonSchemas.object(new LinkedHashMap<>(Map.of(
            "title", JsonSchemas.string("A short title, e.g. 'Research ten CRM vendors'"),
            "ask", JsonSchemas.string("The whole request in the user's words, with any details they gave"),
            "parts", Json.obj().put("type", "array").put("description", "The parts, in order, each one line")
                .set("items", Json.obj().put("type", "string")))),
            List.of("title", "ask", "parts")));
  }

  @Override
  public List<ToolSpec> toolsFor(UUID agentId) {
    return orchestrator(agentId).isPresent() ? List.of(spec) : List.of();
  }

  @Override
  public boolean supports(UUID agentId, String toolName) {
    return START.equals(toolName) && orchestrator(agentId).isPresent();
  }

  @Override
  public ToolResult invoke(UUID agentId, ToolCall call) {
    Optional<AgentEntity> jizza = orchestrator(agentId);
    if (jizza.isEmpty()) return ToolResult.error("Only Jizza can start background work");
    JsonNode args = call.args() == null ? Json.obj() : call.args();
    List<String> parts = new ArrayList<>();
    args.path("parts").forEach(p -> parts.add(p.asText()));
    try {
      var task = tasks.create(jizza.get().getUserId(), args.path("title").asText(""),
          args.path("ask").asText(""), parts, null, null, null, false);
      return ToolResult.ok(Json.obj().put("taskId", task.id().toString()).put("status", "waiting for approval")
          .put("note", "The user was asked to approve it, with the parts, an estimate and the limits. "
              + "Tell them it starts once they approve, and that progress shows under Tasks."));
    } catch (RuntimeException e) {
      return ToolResult.error(e.getMessage());
    }
  }

  private Optional<AgentEntity> orchestrator(UUID agentId) {
    return agentId == null ? Optional.empty()
        : agents.findById(agentId).filter(AgentEntity::isOrchestrator);
  }
}
