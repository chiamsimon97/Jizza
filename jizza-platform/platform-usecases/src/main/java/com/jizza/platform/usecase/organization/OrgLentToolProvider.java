package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.activity.Activity;
import com.jizza.engine.api.activity.ActivityTypes;
import com.jizza.engine.api.autonomy.ActionTypeSource;
import com.jizza.engine.api.blueprint.JobStore;
import com.jizza.engine.api.connector.IdempotencyKey;
import com.jizza.engine.api.dto.AgentDto;
import com.jizza.engine.api.enums.ActionType;
import com.jizza.engine.api.mcp.McpServers;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.reach.AppWay;
import com.jizza.engine.api.reach.ReachMethod;
import com.jizza.engine.api.service.ServiceRunner;
import com.jizza.engine.api.tool.JsonSchemas;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.tool.ToolProvider;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.tool.ToolSpec;
import com.jizza.engine.api.util.Hashing;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * The organization's connections lent to a member (Organization mode, phase 3), offered to that
 * member's own agents. Each call must name the organization's Job it is for, one the member is
 * working on now, and is written on that Job's history; the Capability Registry checks the member's
 * connector_use permission in the organization, and the organization's "ask first" makes every call
 * that changes something wait for the member's approval.
 *
 * <p>The model sees {@code lent_<lend>__<tool>}, so a lent tool is never mistaken for one of the
 * member's own MCP or connector tools.
 */
@Component
public class OrgLentToolProvider implements ToolProvider, ActionTypeSource {

  private static final Logger log = LoggerFactory.getLogger(OrgLentToolProvider.class);

  static final String PREFIX = "lent_";
  static final String JOB_ARG = "orgJobId";
  private static final int MAX_NAME = 64;
  private static final int MAX_DESCRIPTION = 900;

  private final OrgLendUseCase lends;
  private final AgentDirectory agents;
  private final JobStore jobs;
  private final OrgStore store;
  private final ObjectProvider<McpServers> mcp;
  private final ObjectProvider<ServiceRunner> runner;

  public OrgLentToolProvider(OrgLendUseCase lends, AgentDirectory agents, JobStore jobs, OrgStore store,
                             ObjectProvider<McpServers> mcp, ObjectProvider<ServiceRunner> runner) {
    this.lends = lends;
    this.agents = agents;
    this.jobs = jobs;
    this.store = store;
    this.mcp = mcp;
    this.runner = runner;
  }

  record Exposed(String name, OrgLendUseCase.LentTool tool) {}

  @Override
  public List<ToolSpec> toolsFor(UUID agentId) {
    List<ToolSpec> out = new ArrayList<>();
    for (Exposed e : exposed(agentId)) {
      OrgLendUseCase.LentTool t = e.tool();
      out.add(new ToolSpec(e.name(), describe(t), schema(t.inputSchema()), sideEffecting(t), true));
    }
    return out;
  }

  @Override
  public boolean supports(UUID agentId, String toolName) {
    return toolName != null && toolName.startsWith(PREFIX) && find(agentId, toolName).isPresent();
  }

  @Override
  public ToolResult invoke(UUID agentId, ToolCall call) {
    Optional<UUID> owner = owner(agentId);
    Optional<Exposed> found = owner.isEmpty() ? Optional.empty() : find(agentId, call.name());
    if (found.isEmpty()) return ToolResult.error("Tool '" + call.name() + "' is not available to this agent");
    OrgLendUseCase.LentTool t = found.get().tool();
    UUID user = owner.get();

    JsonNode args = call.args() == null || call.args().isNull() ? Json.obj() : call.args();
    UUID jobId = uuid(args.path(JOB_ARG).asText(""));
    if (jobId == null) {
      return ToolResult.error(t.orgName() + " lends " + t.sourceName() + " only for its Jobs. Pass " + JOB_ARG
          + ", the id of a Job of " + t.orgName() + " you are working on now.");
    }
    Optional<JobStore.Run> run = openRunOn(t.orgId(), user, jobId);
    if (run.isEmpty()) {
      return ToolResult.error("That is not a Job of " + t.orgName() + " you are working on now, so "
          + t.sourceName() + " cannot be used for it.");
    }
    ObjectNode clean = args.isObject() ? ((ObjectNode) args).deepCopy() : Json.obj();
    clean.remove(JOB_ARG);
    // From here the turn works with the organization's content: hold the rest of it to the
    // organization's rules for memory, as reading the Job itself does (BlueprintToolProvider).
    Activity.emit(ActivityTypes.ORG_CONTENT, agentId, t.sourceName(),
        p -> p.put("workspaceId", t.orgId().toString()));

    ToolResult result;
    try {
      result = switch (t.method()) {
        case MCP -> {
          McpServers servers = mcp.getIfAvailable();
          yield servers == null ? ToolResult.error("MCP servers are not available.")
              : servers.call(t.lend().sourceId(), t.toolName(), clean);
        }
        case API -> {
          ServiceRunner r = runner.getIfAvailable();
          String reference = call.id() != null ? call.id()
              : Hashing.sha256Hex(agentId + "|" + call.name() + "|" + Json.write(args));
          yield r == null ? ToolResult.error("Connectors are not available.")
              : r.runAction(t.lend().sourceId(), t.actionId(), clean, "agent",
                  sideEffecting(t) ? IdempotencyKey.of(user, "org-lend:" + reference) : null);
        }
        case RPA -> ToolResult.error("Recordings are not lent.");
      };
    } catch (RuntimeException e) {
      log.warn("Lent tool {} failed", call.name(), e);
      result = ToolResult.error("The organization's " + t.sourceName() + " could not run that.");
    }
    note(t, user, agentId, jobId, run.get().id(), result);
    return result;
  }

  /** The tool belongs to the organization, so the registry checks the member's access there. */
  @Override
  public Optional<UUID> workspaceOf(UUID agentId, String toolName) {
    if (toolName == null || !toolName.startsWith(PREFIX)) return Optional.empty();
    return find(agentId, toolName).map(e -> e.tool().orgId());
  }

  @Override
  public Optional<AppWay> appWay(UUID agentId, String toolName) {
    if (toolName == null || !toolName.startsWith(PREFIX)) return Optional.empty();
    return find(agentId, toolName).map(e -> AppWay.of(e.tool().address(), e.tool().sourceName(), e.tool().method()));
  }

  @Override
  public java.util.Map<String, AppWay> appWays(UUID agentId, java.util.Collection<String> toolNames) {
    java.util.Map<String, AppWay> out = new java.util.LinkedHashMap<>();
    if (toolNames.stream().noneMatch(n -> n != null && n.startsWith(PREFIX))) return out;
    for (Exposed e : exposed(agentId)) {
      if (!toolNames.contains(e.name())) continue;
      AppWay way = AppWay.of(e.tool().address(), e.tool().sourceName(), e.tool().method());
      if (way != null) out.put(e.name(), way);
    }
    return out;
  }

  /** What the organization's settings say the tool does; an unclassified MCP tool stays unknown. */
  @Override
  public Optional<ActionType> actionTypeOf(UUID agentId, String toolRef) {
    if (toolRef == null || !toolRef.startsWith(PREFIX)) return Optional.empty();
    return find(agentId, toolRef).map(e -> e.tool().actionType());
  }

  /** The organization lends the app, so its locked rules bind the member's agent too. */
  @Override
  public Optional<UUID> organizationOf(UUID agentId, String toolRef) {
    if (toolRef == null || !toolRef.startsWith(PREFIX)) return Optional.empty();
    return find(agentId, toolRef).map(e -> e.tool().orgId());
  }

  /** The organization asked that a call that changes something waits for the member's yes. */
  @Override
  public boolean alwaysAsks(UUID agentId, String toolRef) {
    if (toolRef == null || !toolRef.startsWith(PREFIX)) return false;
    return find(agentId, toolRef).map(e -> e.tool().lend().askFirst() && sideEffecting(e.tool())).orElse(false);
  }

  // ── Helpers ─────────────────────────────────────────────────────────────────

  private List<Exposed> exposed(UUID agentId) {
    if (!lends.enabled() || agentId == null) return List.of();
    Optional<AgentDto> agent = agents.byId(agentId).filter(AgentDto::active);
    if (agent.isEmpty()) return List.of();
    try {
      UUID user = agent.get().userId();
      // A lent app is not for every agent: only the ones the member chose, or until then their Jizza.
      var choices = lends.choices(user);
      return lends.lentTo(user).stream()
          .filter(t -> lends.mayUse(agent.get(), t, choices))
          .map(t -> new Exposed(toolName(t.lend().id(), t.toolName()), t)).toList();
    } catch (RuntimeException e) {
      log.warn("Could not read the connections lent to a member; leaving them out", e);
      return List.of();
    }
  }

  private Optional<Exposed> find(UUID agentId, String toolName) {
    return exposed(agentId).stream().filter(e -> e.name().equals(toolName)).findFirst();
  }

  private Optional<UUID> owner(UUID agentId) {
    if (!lends.enabled() || agentId == null) return Optional.empty();
    return agents.byId(agentId).filter(AgentDto::active).map(AgentDto::userId);
  }

  private Optional<JobStore.Run> openRunOn(UUID org, UUID user, UUID jobId) {
    List<JobStore.Run> runs = new ArrayList<>(jobs.openRunsOf(org, user));
    runs.addAll(jobs.openRunsActingFor(org, user));
    return runs.stream().filter(r -> jobId.equals(r.jobId())).findFirst();
  }

  private void note(OrgLendUseCase.LentTool t, UUID user, UUID agentId, UUID jobId, UUID runId, ToolResult result) {
    try {
      String name = store.profile(t.orgId(), user).map(p -> p.displayName()).orElse("A member");
      String agentName = agents.byId(agentId).map(AgentDto::name).orElse("agent");
      ObjectNode payload = Json.obj();
      payload.put("app", t.sourceName());
      payload.put("method", t.method().label());
      payload.put("tool", t.label());
      payload.put("agent", agentName);
      payload.put("ok", result.ok());
      jobs.addEvent(t.orgId(), jobId, user, name + "'s " + agentName, "app_used", runId, payload);
    } catch (RuntimeException e) {
      log.warn("Could not note a lent tool's use on the Job", e);
    }
  }

  static boolean sideEffecting(OrgLendUseCase.LentTool t) {
    return t.actionType() == null || t.actionType().sideEffecting();
  }

  private static String describe(OrgLendUseCase.LentTool t) {
    String own = t.description() == null ? "" : t.description().strip();
    if (own.length() > MAX_DESCRIPTION) own = own.substring(0, MAX_DESCRIPTION) + "…";
    String method = t.method() == ReachMethod.MCP ? "MCP" : "API";
    return "[" + t.sourceName() + " via " + method + ", lent by " + t.orgName() + "] " + own
        + (own.isEmpty() ? "" : " ") + "Only for a Job of " + t.orgName() + " you are working on: pass its id as "
        + JOB_ARG + ".";
  }

  /** The tool's own schema, with the Job it is for added and required. */
  static JsonNode schema(JsonNode own) {
    ObjectNode schema = own != null && own.isObject() && own.has("type")
        ? ((ObjectNode) own).deepCopy() : (ObjectNode) JsonSchemas.emptyObject().deepCopy();
    ObjectNode props = schema.has("properties") && schema.get("properties").isObject()
        ? (ObjectNode) schema.get("properties") : schema.putObject("properties");
    props.putObject(JOB_ARG).put("type", "string")
        .put("description", "The id of the organization's Job this is for, one you are working on now.");
    ArrayNode required = schema.has("required") && schema.get("required").isArray()
        ? (ArrayNode) schema.get("required") : schema.putArray("required");
    boolean has = false;
    for (JsonNode r : required) if (JOB_ARG.equals(r.asText())) has = true;
    if (!has) required.add(JOB_ARG);
    return schema;
  }

  /** {@code lent_<first 8 of the lend id>__<tool>}, within the provider's name rules and length. */
  static String toolName(UUID lendId, String tool) {
    String name = PREFIX + lendId.toString().replace("-", "").substring(0, 8) + "__"
        + tool.replaceAll("[^A-Za-z0-9_-]", "_");
    if (name.length() <= MAX_NAME) return name;
    String hash = Hashing.sha256Hex(lendId + "/" + tool).substring(0, 8);
    return name.substring(0, MAX_NAME - 9) + "_" + hash;
  }

  private static UUID uuid(String text) {
    try {
      return text == null || text.isBlank() ? null : UUID.fromString(text.strip());
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
