package com.jizza.engine.workflow.nodes;

import com.jizza.engine.api.autonomy.GuardrailScope;
import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.agent.Agent;
import com.jizza.engine.api.agent.AgentRequest;
import com.jizza.engine.api.agent.AgentResult;
import com.jizza.engine.api.agent.TeamTrail;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.enums.ModelTier;
import com.jizza.engine.api.enums.NodeType;
import com.jizza.engine.api.error.AutonomyDeniedException;
import com.jizza.engine.api.error.BudgetExceededException;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.workflow.engine.NodeExecutor;
import com.jizza.engine.workflow.sandbox.JexlSandbox;
import com.jizza.engine.api.autonomy.AgentStepScope;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Runs a named agent as one step of a workflow. The step is autonomous by definition -- no one is
 * watching a scheduled run -- so the kill switch and the per-agent toggle apply inside the agent
 * runtime as usual.
 *
 * <p>The run's data may have been written by a stranger (a webhook body, a form answer), so the
 * step is held to what it was built for (JZ-09): {@code allowedTools} lists the tools its agent may
 * call (a step that lists none keeps its agent's own tools, as before), and opening or fetching a
 * site asks first unless the site is in {@code allowedSites} or already used by the workflow.
 */
@Component
public class AgentStepNodeExecutor implements NodeExecutor {

  private final Agent baseAgent;
  private final JexlSandbox sandbox;

  public AgentStepNodeExecutor(Agent baseAgent, JexlSandbox sandbox) {
    this.baseAgent = baseAgent;
    this.sandbox = sandbox;
  }

  @Override
  public NodeType type() { return NodeType.AGENT_STEP; }

  @Override
  public Outcome execute(Execution execution) {
    JsonNode config = execution.node().config();
    if (config == null || !config.hasNonNull("agentId")) {
      return Outcome.permanentFailure("This node does not say which agent should run");
    }
    UUID agentId;
    try {
      agentId = UUID.fromString(config.path("agentId").asText());
    } catch (IllegalArgumentException e) {
      return Outcome.permanentFailure("'agentId' is not an agent id");
    }

    String instruction;
    try {
      instruction = config.hasNonNull("instructionExpr")
          ? sandbox.evaluate(config.path("instructionExpr").asText(),
              execution.context().variables()).asText()
          : config.path("instruction").asText("");
    } catch (RuntimeException e) {
      return Outcome.permanentFailure("The step's instruction could not be prepared: "
          + e.getMessage());
    }
    if (instruction.isBlank()) {
      return Outcome.permanentFailure("This node has no instruction for the agent");
    }

    ModelTier tier = config.hasNonNull("tier")
        ? ModelTier.valueOf(config.path("tier").asText().toUpperCase(java.util.Locale.ROOT))
        : ModelTier.STANDARD;

    // Tool calls the agent makes during this step are judged by this workflow's guardrails.
    // A run a job started handles the organization's content: memory is held back accordingly.
    JsonNode trigger = execution.context().input().path("_trigger");
    UUID orgWorkspace = "org_job_reaches_me".equals(trigger.path("kind").asText())
        ? uuidOrNull(trigger.path("organizationId").asText(null)) : null;
    try (GuardrailScope.Handle ignored = execution.workflowId() == null ? () -> { }
        : GuardrailScope.open(execution.workflowId(), execution.workflowVersion(),
            execution.node().id());
         GuardrailScope.Handle limits = AgentStepScope.open(frameFor(execution));
         com.jizza.engine.api.memory.OrgContentScope.Handle orgScope = orgWorkspace == null ? () -> { }
        : com.jizza.engine.api.memory.OrgContentScope.open(orgWorkspace)) {
      // A manager hands parts of the step to its reports; the trail says who did what.
      TeamTrail.Recorded<AgentResult> recorded = TeamTrail.record(() -> baseAgent.run(
          new AgentRequest(execution.userId(), agentId, instruction, execution.context().input(),
              List.of(), tier, true, execution.runId().toString())));
      AgentResult result = recorded.value();
      if (!result.ok()) return Outcome.retryable(result.error());
      ObjectNode output = Json.obj()
          .put("agent", result.agentName())
          .put("text", result.text())
          .put("truncated", result.truncatedByBudget());
      if (!recorded.steps().isEmpty()) {
        ArrayNode team = output.putArray("team");
        for (TeamTrail.Step step : recorded.steps()) {
          team.addObject().put("from", step.fromName()).put("to", step.toName())
              .put("toAgentId", String.valueOf(step.toAgentId())).put("depth", step.depth())
              .put("task", step.task()).put("answer", step.answer()).put("failed", step.failed())
              .put("tokens", step.tokens());
        }
      }
      return Outcome.completed(output);
    } catch (AutonomyDeniedException | BudgetExceededException e) {
      // Neither is a transport hiccup: retrying would hit the same wall.
      return Outcome.permanentFailure(e.getMessage());
    } catch (RuntimeException e) {
      return Outcome.retryable(String.valueOf(e.getMessage()));
    }
  }

  /** Matches the host of every web address written into a workflow's steps. */
  private static final Pattern ADDRESS = Pattern.compile("https?://[^\\s\"'<>/?#]+",
      Pattern.CASE_INSENSITIVE);

  /** The tools and sites this step keeps to; see the class comment. */
  static AgentStepScope.Frame frameFor(Execution execution) {
    JsonNode config = execution.node().config();
    List<String> tools = null;
    if (config != null && config.path("allowedTools").isArray()) {
      tools = new ArrayList<>();
      for (JsonNode t : config.get("allowedTools")) {
        if (t.isTextual() && !t.asText().isBlank()) tools.add(t.asText().strip());
      }
    }
    Set<String> sites = new LinkedHashSet<>();
    if (config != null && config.path("allowedSites").isArray()) {
      for (JsonNode s : config.get("allowedSites")) {
        String host = s.isTextual() ? s.asText().strip().toLowerCase(Locale.ROOT) : "";
        String parsed = AgentStepScope.host(host);
        if (parsed != null) host = parsed;
        if (!host.isEmpty()) sites.add(host.startsWith("*.") ? host.substring(2) : host);
      }
    }
    // The sites the workflow is already built around count as the step's own.
    String written = execution.graph() != null ? Json.write(execution.graph().toJson())
        : config == null ? "" : Json.write(config);
    Matcher m = ADDRESS.matcher(written);
    while (m.find()) {
      String host = AgentStepScope.host(m.group());
      if (host != null) sites.add(host);
    }
    return new AgentStepScope.Frame(tools, sites);
  }

  private static UUID uuidOrNull(String s) {
    try {
      return s == null ? null : UUID.fromString(s);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
