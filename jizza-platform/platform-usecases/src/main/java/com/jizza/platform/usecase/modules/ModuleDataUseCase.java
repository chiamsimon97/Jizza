package com.jizza.platform.usecase.modules;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.authz.PermissionEvaluator;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.autonomy.AutonomyGate;
import com.jizza.engine.api.autonomy.Decision;
import com.jizza.engine.api.autonomy.GuardrailContext;
import com.jizza.engine.api.connector.IdempotencyKey;
import com.jizza.engine.api.dto.AgentDto;
import com.jizza.engine.api.dto.RunDto;
import com.jizza.engine.api.dto.WorkflowDto;
import com.jizza.engine.api.enums.ActionType;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.StepUpRequiredException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.mcp.McpServerDto;
import com.jizza.engine.api.mcp.McpServers;
import com.jizza.engine.api.mcp.McpToolDto;
import com.jizza.engine.api.modules.ModuleStore;
import com.jizza.engine.api.modules.ModuleStore.Module;
import com.jizza.engine.api.modules.ModuleStore.Page;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.service.ServiceDefinitions;
import com.jizza.engine.api.service.ServiceModel;
import com.jizza.engine.api.service.ServiceRunner;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.util.Hashing;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workflow.WorkflowEngine;
import com.jizza.engine.api.workflow.WorkflowRegistry;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * What a page shows and what its buttons do (Module Builder, M4).
 *
 * <p>Showing data only ever calls tools that read: an MCP tool the person marked as reading, or an
 * API action that changes nothing. A page always runs with the viewer's own connections (or an
 * organization's connection the viewer may use), never the builder's, and only the fields the page
 * shows leave the server. A button runs one fixed target with inputs filled from the row or form,
 * through the person's guardrails; anything that changes something outside Jizza needs the
 * viewer's confirmation, and moving money also a fresh password check.
 */
@Service
public class ModuleDataUseCase {

  public record ToolOption(String name, String label, String description, String actionType, boolean reads,
                           boolean hasOutputShape, JsonNode inputSchema) {}

  public record McpSource(UUID serverId, String name, String slug, boolean ready, List<ToolOption> tools) {}

  public record ApiSource(UUID serviceId, String name, List<ApiAction> actions) {}

  public record ApiAction(UUID actionId, String name, String label, String description, boolean reads) {}

  public record RecordTypeRef(UUID id, String name, boolean storesRows, int rows) {}

  public record WorkflowRef(UUID id, String name) {}

  public record Sources(List<McpSource> mcp, List<ApiSource> api, List<RecordTypeRef> recordTypes,
                        List<WorkflowRef> workflows) {}

  public record Preview(List<ObjectNode> rows, List<RecordShapes.FieldGuess> fields,
                        List<RecordShapes.ListPath> lists, String path, Instant fetchedAt, boolean truncated) {}

  public record Data(String componentId, List<ObjectNode> rows, Instant fetchedAt, boolean cached, String error) {}

  public record DataRequest(String componentId, Boolean draft, JsonNode filters, Boolean fresh) {}

  public record ActionRequest(String componentId, String actionId, JsonNode row, JsonNode form,
                              JsonNode rows, JsonNode filters, Boolean draft, Boolean confirmed) {}

  /**
   * What happened. {@code status}: {@code done}; {@code confirm} (the person must confirm first,
   * with {@code summary} saying what will be sent); {@code blocked} (guardrails said no).
   */
  public record ActionResult(String status, String message, String risk, JsonNode sent, JsonNode output,
                             UUID runId) {}

  private record Cached(List<ObjectNode> rows, Instant at) {}

  private final ModuleStore store;
  private final ModuleUseCase modules;
  private final RecordRows records;
  private final AgentDirectory agents;
  private final WorkspaceDirectory workspaces;
  private final AutonomyGate gate;
  private final AuditLog audit;
  private final ObjectProvider<McpServers> mcp;
  private final ObjectProvider<ServiceDefinitions> services;
  private final ObjectProvider<ServiceRunner> runner;
  private final ObjectProvider<WorkflowRegistry> workflows;
  private final ObjectProvider<WorkflowEngine> engine;
  private final ObjectProvider<PermissionEvaluator> permissions;
  private final Map<String, Cached> cache = new ConcurrentHashMap<>();

  public ModuleDataUseCase(ModuleStore store, ModuleUseCase modules, RecordRows records, AgentDirectory agents,
                           WorkspaceDirectory workspaces, AutonomyGate gate, AuditLog audit,
                           ObjectProvider<McpServers> mcp, ObjectProvider<ServiceDefinitions> services,
                           ObjectProvider<ServiceRunner> runner, ObjectProvider<WorkflowRegistry> workflows,
                           ObjectProvider<WorkflowEngine> engine, ObjectProvider<PermissionEvaluator> permissions) {
    this.store = store;
    this.modules = modules;
    this.records = records;
    this.agents = agents;
    this.workspaces = workspaces;
    this.gate = gate;
    this.audit = audit;
    this.mcp = mcp;
    this.services = services;
    this.runner = runner;
    this.workflows = workflows;
    this.engine = engine;
    this.permissions = permissions;
  }

  // ── What can feed a page ────────────────────────────────────────────────────

  public Sources sources(UUID userId) {
    List<McpSource> mcpOut = new ArrayList<>();
    McpServers servers = mcp.getIfAvailable();
    if (servers != null) {
      for (UUID ws : workspacesOf(userId)) {
        for (McpServerDto s : servers.list(ws)) {
          if (!s.enabled()) continue;
          List<ToolOption> tools = s.tools().stream().filter(McpToolDto::enabled)
              .map(t -> new ToolOption(t.name(), t.title() == null || t.title().isBlank() ? RecordShapes.label(t.name()) : t.title(),
                  t.description(), t.actionType() == null ? null : t.actionType().name(), t.actionType() == ActionType.READ,
                  t.outputSchema() != null, t.inputSchema()))
              .toList();
          mcpOut.add(new McpSource(s.id(), s.name(), s.slug(), s.signedIn() || "none".equalsIgnoreCase(String.valueOf(s.authType())), tools));
        }
      }
    }
    List<ApiSource> apiOut = new ArrayList<>();
    ServiceDefinitions defs = services.getIfAvailable();
    if (defs != null) {
      for (UUID ws : workspacesOf(userId)) {
        for (ServiceModel.Info info : defs.list(ws)) {
          List<ApiAction> actions = defs.actions(info.id()).stream().filter(ServiceModel.Action::enabled)
              .map(a -> new ApiAction(a.id(), a.name(), a.label(), a.description(), !a.sideEffecting())).toList();
          apiOut.add(new ApiSource(info.id(), info.name(), actions));
        }
      }
    }
    List<RecordTypeRef> types = store.recordTypes(userId).stream()
        .map(t -> new RecordTypeRef(t.id(), t.name(), t.storesRows(), t.storesRows() ? store.countRows(t.id()) : 0)).toList();
    WorkflowRegistry reg = workflows.getIfAvailable();
    List<WorkflowRef> wfs = reg == null ? List.of() : reg.list(userId).stream()
        .map(w -> new WorkflowRef(w.id(), w.name())).toList();
    return new Sources(mcpOut, apiOut, types, wfs);
  }

  /** Runs a source for the builder, before it is saved, and guesses its fields. */
  public Preview preview(UUID userId, JsonNode source) {
    ObjectNode s = PageDefinitions.source(source == null ? Json.obj() : source);
    JsonNode output = run(userId, userId, s, Map.of());
    List<RecordShapes.ListPath> lists = RecordShapes.listPaths(output);
    String path = s.path("path").asText("");
    if (path.isBlank() && output != null && !output.isArray() && !lists.isEmpty()) path = lists.get(0).path();
    List<ObjectNode> rows = RecordShapes.rows(output, path);
    boolean truncated = rows.size() > 100;
    List<ObjectNode> shown = truncated ? rows.subList(0, 100) : rows;
    return new Preview(shown, RecordShapes.guess(rows), lists, path, Instant.now(), truncated);
  }

  // ── A page's data ───────────────────────────────────────────────────────────

  public Data data(UUID userId, UUID moduleId, String slug, DataRequest in) {
    Module m = modules.visible(userId, moduleId);
    JsonNode def = definition(userId, m, slug, Boolean.TRUE.equals(in.draft()));
    JsonNode comp = PageDefinitions.component(def, in.componentId() == null ? "" : in.componentId());
    if (comp == null) throw new NotFoundException("Component", in.componentId());
    JsonNode source = comp.path("source");
    if (!source.isObject() || "none".equals(source.path("kind").asText("none"))) {
      return new Data(comp.path("id").asText(), List.of(), Instant.now(), false, null);
    }
    Map<String, JsonNode> scope = new HashMap<>();
    scope.put("filter", in.filters() == null ? Json.obj() : in.filters());
    ObjectNode args = Templating.renderAll(source.path("args"), scope);
    int ttl = source.path("refreshSeconds").asInt(60);
    String key = userId + ":" + Hashing.sha256Hex(Json.write(source) + Json.write(args));
    Cached hit = cache.get(key);
    boolean draft = Boolean.TRUE.equals(in.draft());
    if (!Boolean.TRUE.equals(in.fresh()) && hit != null && ttl > 0 && hit.at().plusSeconds(ttl).isAfter(Instant.now())) {
      return new Data(comp.path("id").asText(), shape(def, comp, hit.rows(), draft), hit.at(), true, null);
    }
    try {
      ObjectNode withArgs = ((ObjectNode) source.deepCopy());
      withArgs.set("args", args);
      JsonNode output = run(userId, m.userId(), withArgs, scope);
      List<ObjectNode> rows = RecordShapes.rows(output, source.path("path").asText(""));
      Instant now = Instant.now();
      if (cache.size() > 5000) cache.clear();
      cache.put(key, new Cached(rows, now));
      return new Data(comp.path("id").asText(), shape(def, comp, rows, draft), now, false, null);
    } catch (ValidationException | NotFoundException e) {
      return new Data(comp.path("id").asText(), List.of(), Instant.now(), false, e.getMessage());
    }
  }

  /** Only the fields the component reads leave the server (the builder's draft sees every field). */
  private static List<ObjectNode> shape(JsonNode def, JsonNode comp, List<ObjectNode> rows, boolean draft) {
    if (draft) return rows;
    Set<String> used = new LinkedHashSet<>(PageDefinitions.pageFields(def, comp));
    used.add(RecordRows.ID);
    return RecordShapes.project(rows, used);
  }

  private JsonNode definition(UUID userId, Module m, String slug, boolean draft) {
    Page p = store.page(m.id(), slug).orElseThrow(() -> new NotFoundException("Page", slug));
    if (draft) {
      if (!m.userId().equals(userId)) throw new NotFoundException("Page", slug);
      return PageDefinitions.check(p.draft(), false);
    }
    if (p.published() == null) {
      if (m.userId().equals(userId)) return PageDefinitions.check(p.draft(), false);
      throw new NotFoundException("Page", slug);
    }
    // Members run the version their organization approved, not a later unreviewed publish.
    ModuleUseCase.Shown shown = modules.shown(userId, m, p);
    if (shown == null) throw new NotFoundException("Page", slug);
    return shown.definition();
  }

  /**
   * Runs one source for {@code viewer}. {@code ownerId} is the module's owner, whose record types a
   * records source reads.
   */
  JsonNode run(UUID viewer, UUID ownerId, JsonNode source, Map<String, JsonNode> scope) {
    String kind = source.path("kind").asText("none");
    switch (kind) {
      case "sample": return source.path("rows");
      case "records": {
        UUID typeId = uuid(source.path("recordTypeId").asText(""), "record type");
        return records.listAsJson(ownerId, typeId);
      }
      case "mcp": {
        McpServers servers = mcp.getIfAvailable();
        if (servers == null) throw new ValidationException("MCP connectors are not available on this server");
        Resolved r = resolveMcp(viewer, uuid(source.path("serverId").asText(""), "server"), source.path("tool").asText(""));
        if (r.tool().actionType() != ActionType.READ) {
          throw new ValidationException("A page only shows data from tools that read. Mark '" + r.tool().name()
              + "' as Read in Connectors if it only reads.");
        }
        JsonNode args = source.path("args").isObject() ? source.path("args") : Json.obj();
        ToolResult res = servers.call(r.server().id(), r.tool().name(), args);
        if (!res.ok()) throw new ValidationException(r.server().name() + ": " + res.error());
        if (r.tool().outputSchema() == null) servers.learnOutput(r.server().id(), r.tool().name(), res.output());
        return res.output();
      }
      case "api": {
        ServiceDefinitions defs = services.getIfAvailable();
        ServiceRunner run = runner.getIfAvailable();
        if (defs == null || run == null) throw new ValidationException("API connectors are not available on this server");
        UUID actionId = uuid(source.path("actionId").asText(""), "action");
        ServiceModel.Action a = defs.action(actionId).orElseThrow(() -> new NotFoundException("Action", actionId));
        checkService(viewer, a.serviceId());
        if (a.sideEffecting()) throw new ValidationException("A page only shows data from actions that change nothing. '"
            + a.label() + "' changes something.");
        ToolResult res = run.runAction(a.serviceId(), a.id(), source.path("args").isObject() ? source.path("args") : Json.obj(),
            "module", null);
        if (!res.ok()) throw new ValidationException(a.label() + ": " + res.error());
        return res.output();
      }
      default:
        return Json.mapper().createArrayNode();
    }
  }

  private record Resolved(McpServerDto server, McpToolDto tool) {}

  /**
   * The server to call for this viewer: the one named when the viewer may use it, else the
   * viewer's own server with the same address name (a page shared in an organization runs with
   * each member's own connection).
   */
  private Resolved resolveMcp(UUID viewer, UUID serverId, String toolName) {
    McpServers servers = mcp.getIfAvailable();
    McpServerDto named = servers.find(serverId).orElseThrow(() -> new ValidationException("The connector this page uses was removed"));
    McpServerDto use = null;
    if (mayUse(viewer, named.workspaceId())) use = named;
    else {
      for (UUID ws : workspacesOf(viewer)) {
        for (McpServerDto s : servers.list(ws)) if (s.slug() != null && s.slug().equals(named.slug())) use = s;
        if (use != null) break;
      }
    }
    if (use == null) throw new ValidationException("Connect " + named.name() + " in Connectors to see this");
    if (!use.enabled()) throw new ValidationException(use.name() + " is turned off");
    McpToolDto tool = use.tools().stream().filter(t -> t.name().equals(toolName)).findFirst()
        .orElseThrow(() -> new ValidationException(named.name() + " no longer offers '" + toolName + "'"));
    if (!tool.enabled()) throw new ValidationException("The tool '" + toolName + "' is turned off");
    return new Resolved(use, tool);
  }

  private void checkService(UUID viewer, UUID serviceId) {
    ServiceDefinitions defs = services.getIfAvailable();
    for (UUID ws : workspacesOf(viewer)) {
      if (defs.list(ws).stream().anyMatch(i -> i.id().equals(serviceId))) return;
    }
    throw new ValidationException("You don't have access to that API connector");
  }

  private boolean mayUse(UUID userId, UUID workspaceId) {
    if (workspaceId == null) return false;
    if (workspaceId.equals(workspaces.personalWorkspaceOf(userId))) return true;
    PermissionEvaluator p = permissions.getIfAvailable();
    return p != null && p.isAllowed(userId, workspaceId, Permissions.CONNECTOR_USE);
  }

  private List<UUID> workspacesOf(UUID userId) {
    List<UUID> out = new ArrayList<>();
    out.add(workspaces.personalWorkspaceOf(userId));
    for (Membership ms : workspaces.membershipsOf(userId)) {
      if (ms.active() && !out.contains(ms.workspaceId()) && mayUse(userId, ms.workspaceId())) out.add(ms.workspaceId());
    }
    return out;
  }

  // ── Buttons ─────────────────────────────────────────────────────────────────

  public ActionResult act(UUID userId, UUID moduleId, String slug, ActionRequest in, BooleanSupplier stepUpFresh) {
    Module m = modules.visible(userId, moduleId);
    JsonNode def = definition(userId, m, slug, Boolean.TRUE.equals(in.draft()));
    JsonNode comp = PageDefinitions.component(def, in.componentId() == null ? "" : in.componentId());
    if (comp == null) throw new NotFoundException("Component", in.componentId());
    JsonNode action = null;
    for (JsonNode a : comp.path("actions")) if (a.path("id").asText().equals(in.actionId())) action = a;
    if (action == null) throw new NotFoundException("Action", in.actionId());

    Map<String, JsonNode> scope = new HashMap<>();
    scope.put("row", in.row() == null ? Json.obj() : in.row());
    scope.put("form", in.form() == null ? Json.obj() : in.form());
    scope.put("filter", in.filters() == null ? Json.obj() : in.filters());
    ObjectNode sent = Templating.renderAll(action.path("inputs"), scope);
    JsonNode target = action.path("target");
    String kind = target.path("kind").asText("none");
    boolean confirmed = Boolean.TRUE.equals(in.confirmed());
    String label = action.path("label").asText("Run");

    // The agent whose guardrails judge the call: the module's own agent for its owner, else the
    // viewer's Jizza.
    UUID actor = m.userId().equals(userId) ? m.agentId() : Optional.ofNullable(agents.orchestrator(userId)).map(AgentDto::id).orElse(null);

    switch (kind) {
      case "none":
        return new ActionResult("done", said(action, "Done", scope), "READ", sent, null, null);
      case "record": {
        UUID typeId = uuid(target.path("recordTypeId").asText(""), "record type");
        String op = target.path("op").asText("create");
        if (!confirmed && ("delete".equals(op) || action.path("confirm").asBoolean(true))) {
          return new ActionResult("confirm", confirmText(action, label, scope), "DRAFT", sent, null, null);
        }
        JsonNode out = records.apply(userId, m, typeId, op, sent, in.row());
        audit.record(userId, ActorType.USER, userId, "module.action", moduleId + "/" + slug + "/" + in.actionId(),
            Json.obj().put("target", "record").put("op", op));
        return new ActionResult("done", said(action, done(op), scope), "DRAFT", sent, out, null);
      }
      case "workflow": {
        WorkflowRegistry reg = workflows.getIfAvailable();
        WorkflowEngine eng = engine.getIfAvailable();
        if (reg == null || eng == null) throw new ValidationException("Workflows are not available on this server");
        UUID wfId = uuid(target.path("workflowId").asText(""), "workflow");
        WorkflowDto wf = reg.find(wfId).filter(w -> w.userId().equals(userId))
            .orElseThrow(() -> new ValidationException("Only the workflow's owner can start it from this page"));
        if (!wf.enabled()) throw new ValidationException("The workflow '" + wf.name() + "' is switched off or not approved");
        if (!confirmed && action.path("confirm").asBoolean(true)) {
          return new ActionResult("confirm", confirmText(action, "Start the workflow '" + wf.name() + "'", scope), "CREATE", sent, null, null);
        }
        RunDto run = eng.start(wf.id(), wf.version(), sent, "module:" + moduleId);
        audit.record(userId, ActorType.USER, userId, "module.action", moduleId + "/" + slug + "/" + in.actionId(),
            Json.obj().put("target", "workflow").put("workflowId", wf.id().toString()));
        return new ActionResult("done", said(action, "Started " + wf.name(), scope), "CREATE", sent, null,
            run == null ? null : run.id());
      }
      case "mcp": {
        McpServers servers = mcp.getIfAvailable();
        if (servers == null) throw new ValidationException("MCP connectors are not available on this server");
        Resolved r = resolveMcp(userId, uuid(target.path("serverId").asText(""), "server"), target.path("tool").asText(""));
        ActionType type = r.tool().actionType() == null ? ActionType.MONEY : r.tool().actionType();
        ActionResult gateResult = judge(actor, r.tool().toolName(), sent, type, action, label, confirmed, stepUpFresh, scope);
        if (gateResult != null) return gateResult;
        ToolResult res = servers.call(r.server().id(), r.tool().name(), sent);
        audit.record(userId, ActorType.USER, userId, "module.action", moduleId + "/" + slug + "/" + in.actionId(),
            Json.obj().put("target", "mcp").put("tool", r.tool().toolName()).put("ok", res.ok()));
        if (!res.ok()) throw new ValidationException(r.server().name() + ": " + res.error());
        return new ActionResult("done", said(action, label + ": done", scope), type.name(), sent, res.output(), null);
      }
      case "api": {
        ServiceDefinitions defs = services.getIfAvailable();
        ServiceRunner run = runner.getIfAvailable();
        if (defs == null || run == null) throw new ValidationException("API connectors are not available on this server");
        UUID actionId = uuid(target.path("actionId").asText(""), "action");
        ServiceModel.Action a = defs.action(actionId).orElseThrow(() -> new NotFoundException("Action", actionId));
        checkService(userId, a.serviceId());
        ActionType type = a.sideEffecting() ? ActionType.UPDATE : ActionType.READ;
        ActionResult gateResult = judge(actor, a.toolName(), sent, type, action, label, confirmed, stepUpFresh, scope);
        if (gateResult != null) return gateResult;
        ToolResult res = run.runAction(a.serviceId(), a.id(), sent, "module",
            IdempotencyKey.of(userId, "module:" + moduleId + ":" + in.actionId() + ":" + Hashing.sha256Hex(Json.write(sent) + Instant.now().getEpochSecond() / 5)));
        audit.record(userId, ActorType.USER, userId, "module.action", moduleId + "/" + slug + "/" + in.actionId(),
            Json.obj().put("target", "api").put("action", a.name()).put("ok", res.ok()));
        if (!res.ok()) throw new ValidationException(a.label() + ": " + res.error());
        return new ActionResult("done", said(action, label + ": done", scope), type.name(), sent, res.output(), null);
      }
      default:
        throw new ValidationException("This action does nothing yet");
    }
  }

  /**
   * The guardrails' say on one call. Returns null when it may run now; otherwise what the page
   * should show. Anything that changes something outside Jizza needs the person's confirmation;
   * moving money also needs a password check in the last few minutes.
   */
  private ActionResult judge(UUID actor, String toolRef, JsonNode sent, ActionType type, JsonNode action,
                             String label, boolean confirmed, BooleanSupplier stepUpFresh, Map<String, JsonNode> scope) {
    if (actor != null) {
      Decision d = gate.decide(new GuardrailContext(actor, toolRef, sent, null, null, null, false, type));
      if (d.denied()) return new ActionResult("blocked", "Your guardrails don't allow this: " + d.reason(), type.name(), sent, null, null);
      boolean asks = d.needsPermission() || d.needsJizza();
      if (asks && !confirmed) return new ActionResult("confirm", confirmText(action, label, scope), type.name(), sent, null, null);
    }
    boolean changes = type.sideEffecting();
    if (changes && !confirmed && (action.path("confirm").asBoolean(true) || type == ActionType.MONEY)) {
      return new ActionResult("confirm", confirmText(action, label, scope), type.name(), sent, null, null);
    }
    if (type == ActionType.MONEY && !stepUpFresh.getAsBoolean()) throw new StepUpRequiredException();
    return null;
  }

  private static String confirmText(JsonNode action, String label, Map<String, JsonNode> scope) {
    String t = action.path("confirmText").asText("");
    if (t.isBlank()) return label + "?";
    JsonNode out = Templating.render(t, scope);
    return out.isValueNode() ? out.asText() : Json.write(out);
  }

  private static String said(JsonNode action, String fallback, Map<String, JsonNode> scope) {
    String t = action.path("successMessage").asText("");
    if (t.isBlank()) return fallback;
    JsonNode out = Templating.render(t, scope);
    return out.isValueNode() ? out.asText() : Json.write(out);
  }

  private static String done(String op) {
    return switch (op) {
      case "update" -> "Saved";
      case "delete" -> "Deleted";
      default -> "Added";
    };
  }

  static UUID uuid(String s, String what) {
    try {
      return UUID.fromString(s);
    } catch (IllegalArgumentException e) {
      throw new ValidationException("Choose a " + what + " first");
    }
  }

  /** For tests and the builder tools: the rows a records source holds now. */
  public ArrayNode rowsOf(UUID userId, UUID typeId) {
    return records.listAsJson(userId, typeId);
  }
}
