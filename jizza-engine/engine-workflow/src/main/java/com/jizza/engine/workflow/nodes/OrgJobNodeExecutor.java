package com.jizza.engine.workflow.nodes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.autonomy.AutonomyGate;
import com.jizza.engine.api.autonomy.Decision;
import com.jizza.engine.api.autonomy.GuardrailContext;
import com.jizza.engine.api.autonomy.GuardrailScope;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.enums.NodeType;
import com.jizza.engine.api.error.SandboxViolationException;
import com.jizza.engine.api.memory.OrgContentScope;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.tool.ToolProvider;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.persistence.entity.AgentEntity;
import com.jizza.engine.persistence.repository.AgentRepository;
import com.jizza.engine.workflow.engine.NodeExecutor;
import com.jizza.engine.workflow.sandbox.JexlSandbox;
import com.jizza.engine.workflow.sandbox.Templates;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Does one thing to a job that reached the person in an organization: {@code action} is one of
 * {@code read}, {@code fill}, {@code start}, {@code hand_back} or {@code send_back}. The job, run
 * and organization default to the ones the trigger named; {@code arguments} (text values are
 * templates) carry the rest, such as the {@code returns} to fill or the {@code reason} to send back.
 *
 * <p>It is judged exactly as the person's agent would be: their guardrails decide, and a step that
 * asks waits for them. What the step reads is the organization's content, so memory is searched
 * without health and financial facts and nothing is learned from the run unless the organization
 * allows it.
 */
@Component
public class OrgJobNodeExecutor implements NodeExecutor {

  /** The step's action and the tool that does it. */
  public static final Map<String, String> TOOLS = Map.of(
      "read", "org_job_read",
      "fill", "org_stage_fill",
      "start", "org_stage_start",
      "hand_back", "org_stage_hand_back",
      "send_back", "org_stage_send_back");

  private final ObjectProvider<ToolProvider> providers;
  private final AutonomyGate autonomyGate;
  private final JexlSandbox sandbox;
  private final AgentRepository agents;
  private final AuditLog audit;

  public OrgJobNodeExecutor(ObjectProvider<ToolProvider> providers, AutonomyGate autonomyGate,
                            JexlSandbox sandbox, AgentRepository agents, AuditLog audit) {
    this.providers = providers;
    this.autonomyGate = autonomyGate;
    this.sandbox = sandbox;
    this.agents = agents;
    this.audit = audit;
  }

  @Override
  public NodeType type() { return NodeType.ORG_JOB; }

  @Override
  public Outcome execute(Execution execution) {
    JsonNode config = execution.node().config();
    String tool = config == null ? null : TOOLS.get(config.path("action").asText(""));
    if (tool == null) return Outcome.permanentFailure("This step does not say what to do with the job");

    UUID actor = execution.owningAgentId() != null ? execution.owningAgentId()
        : agents.findByUserIdAndIsOrchestratorTrue(execution.userId()).map(AgentEntity::getId).orElse(null);
    if (actor == null) return Outcome.permanentFailure("No agent is available to run this step under your guardrails");

    ObjectNode args;
    try {
      args = arguments(config.path("arguments"), execution);
    } catch (SandboxViolationException | IllegalArgumentException e) {
      return Outcome.permanentFailure("The step's arguments could not be prepared: " + e.getMessage());
    }

    ToolProvider provider = providers.stream().filter(p -> p.supports(actor, tool)).findFirst().orElse(null);
    if (provider == null) return Outcome.permanentFailure("Organization jobs are not available to you");

    GuardrailContext guardrail = GuardrailContext.inWorkflow(actor, tool, args, execution.workflowId(),
        execution.workflowVersion(), execution.node().id(), null);
    boolean approved = execution.context().approved(execution.node().id());
    Decision decision = approved ? autonomyGate.evaluate(guardrail) : autonomyGate.decide(guardrail);
    if (decision.denied()) return Outcome.permanentFailure("Blocked by your guardrails: " + decision.reason());
    if (!approved && (decision.needsPermission() || decision.needsJizza())) {
      return Outcome.awaitPermission("This step needs your approval before it does '"
          + config.path("action").asText() + "' on the job. " + decision.reason() + ".");
    }

    UUID workspace = Optional.ofNullable(args.path("organizationId").asText(null))
        .map(OrgJobNodeExecutor::uuidOrNull).orElse(null);
    audit.record(execution.userId(), ActorType.AGENT, actor, "tool.call", tool,
        Json.obj().put("decision", approved ? "APPROVED" : decision.rule().name()).put("workflow", true)
            .set("args", Json.obj().put("redacted", true)));
    ToolResult result;
    try (GuardrailScope.Handle ignored = GuardrailScope.open(execution.workflowId(),
        execution.workflowVersion(), execution.node().id());
         OrgContentScope.Handle scope = workspace == null ? () -> { } : OrgContentScope.open(workspace)) {
      result = provider.invoke(actor, new ToolCall(tool, args));
    } catch (RuntimeException e) {
      return Outcome.retryable(String.valueOf(e.getMessage()));
    }
    if (result.ok()) return Outcome.completed(result.output());
    return Outcome.permanentFailure(result.error());
  }

  /** The trigger's job, run and organization, overridden by what the step says. */
  private ObjectNode arguments(JsonNode configured, Execution execution) {
    ObjectNode args = Json.obj();
    JsonNode trigger = execution.context().input().path("_trigger");
    for (String key : new String[] {"organizationId", "jobId", "runId"}) {
      if (trigger.hasNonNull(key)) args.set(key, trigger.get(key));
    }
    if (configured != null && configured.isObject()) {
      configured.properties().forEach(e -> {
        JsonNode rendered = render(e.getValue(), execution.context().variables());
        if (!rendered.isNull() && !(rendered.isTextual() && rendered.asText().isEmpty())) {
          args.set(e.getKey(), rendered);
        }
      });
    }
    return args;
  }

  private JsonNode render(JsonNode value, Map<String, Object> variables) {
    if (value == null || value.isNull() || value.isMissingNode()) return Json.mapper().nullNode();
    if (value.isTextual()) return Templates.renderValue(value.asText(), sandbox, variables);
    if (value.isObject()) {
      ObjectNode out = Json.obj();
      value.properties().forEach(e -> out.set(e.getKey(), render(e.getValue(), variables)));
      return out;
    }
    if (value.isArray()) {
      var out = Json.mapper().createArrayNode();
      value.forEach(v -> out.add(render(v, variables)));
      return out;
    }
    return value;
  }

  private static UUID uuidOrNull(String s) {
    try {
      return UUID.fromString(s);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
