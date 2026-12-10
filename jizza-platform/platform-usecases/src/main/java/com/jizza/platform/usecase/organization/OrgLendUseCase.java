package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.autonomy.AutonomyPolicyStore;
import com.jizza.engine.api.dto.AgentDto;
import com.jizza.engine.api.enums.ActionType;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.enums.WorkspaceType;
import com.jizza.engine.api.error.PermissionDeniedException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.mcp.McpServerDto;
import com.jizza.engine.api.mcp.McpServers;
import com.jizza.engine.api.mcp.McpToolDto;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.organization.OrgRecords;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.reach.OrgLendStore;
import com.jizza.engine.api.reach.OrgLendStore.Lend;
import com.jizza.engine.api.reach.ReachMethod;
import com.jizza.engine.api.service.ServiceDefinitions;
import com.jizza.engine.api.service.ServiceModel;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Organization mode, phase 3: the organization lends its own connections (MCP servers and API
 * connectors added in the Organization account) to a position, or to every member. The shared
 * account has no agents of its own (spec 2.12), so this is how its connections get used: by each
 * member's own agents, and only for that organization's Jobs.
 *
 * <p>Only the Owner and Admins lend or take back. Developers may add connections to the account,
 * but lending one is a decision about who may act in the organization's name.
 */
@Service
public class OrgLendUseCase {

  public static final String MCP = "mcp";
  public static final String API = "api";

  /** One tool of a source, as the lend page lists it. */
  public record SourceTool(String name, String label, boolean sideEffecting) {}

  /** A connection of the organization that can be lent. */
  public record Source(String kind, UUID id, String name, String address, boolean ready,
                       List<SourceTool> tools) {}

  /** A lend as the page shows it. */
  public record LendView(UUID id, String kind, UUID sourceId, String sourceName, UUID positionId,
                         String positionName, List<String> tools, boolean askFirst, String lentByName,
                         java.time.Instant createdAt, boolean sourceMissing) {}

  public record PositionRef(UUID id, String name) {}

  public record Overview(boolean canLend, List<LendView> lends, List<Source> sources,
                         List<PositionRef> positions) {}

  public record LendRequest(String kind, UUID sourceId, UUID positionId, List<String> tools,
                            Boolean askFirst) {}

  /**
   * One tool lent to a person, as their agents see it.
   *
   * @param toolName the source's own name for the tool (MCP) or the action's name (API)
   * @param inputSchema what the tool takes, before Jizza adds the Job it is for
   */
  public record LentTool(Lend lend, UUID orgId, String orgName, String sourceName, String address,
                         ReachMethod method, String toolName, String label, String description,
                         JsonNode inputSchema, ActionType actionType, UUID actionId) {}

  /**
   * An app an organization lends the person, for Settings > Ways into apps: who lent it and through
   * which position, which of the person's agents may use it, and the organization's locked rules
   * that bind it whatever the person's own rules say.
   *
   * @param agentIds the person's agents that may use it; with {@code chosen} false, only their Jizza
   * @param orgRules the organization's locks, each a tool or kind of action and its rule
   */
  public record LentToMe(UUID orgId, String orgName, String kind, UUID sourceId, String sourceName,
                         String method, List<String> tools, boolean askFirst, List<String> lentBy,
                         List<String> through, List<UUID> agentIds, boolean chosen, List<OrgRule> orgRules) {}

  /** One of an organization's locked rules, as {@code toolRef} ("*:send", a tool, or "*") and rule. */
  public record OrgRule(String toolRef, String rule) {}

  /** The person's choice of agents for one lent app. */
  public record AgentsRequest(UUID orgId, String kind, UUID sourceId, List<UUID> agentIds) {}

  private final OrgGuard guard;
  private final OrgStore store;
  private final OrgLendStore lends;
  private final WorkspaceDirectory directory;
  private final ObjectProvider<McpServers> mcp;
  private final ObjectProvider<ServiceDefinitions> services;
  private final ObjectProvider<AgentDirectory> agents;
  private final ObjectProvider<AutonomyPolicyStore> policies;
  private final boolean enabled;

  public OrgLendUseCase(OrgGuard guard, OrgStore store, OrgLendStore lends, WorkspaceDirectory directory,
                        ObjectProvider<McpServers> mcp, ObjectProvider<ServiceDefinitions> services,
                        ObjectProvider<AgentDirectory> agents, ObjectProvider<AutonomyPolicyStore> policies,
                        @Value("${jizza.org-mode.enabled:false}") boolean enabled) {
    this.guard = guard;
    this.store = store;
    this.lends = lends;
    this.directory = directory;
    this.mcp = mcp;
    this.services = services;
    this.agents = agents;
    this.policies = policies;
    this.enabled = enabled;
  }

  public boolean enabled() {
    return enabled;
  }

  static boolean mayLend(WorkspaceRole role) {
    return role == WorkspaceRole.OWNER || role == WorkspaceRole.ADMIN;
  }

  // ── The organization's page ─────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public Overview overview(Access access) {
    OrgGuard.Ctx ctx = ctx(access);
    UUID ws = ctx.workspaceId();
    List<Source> sources = sources(ws);
    Map<UUID, String> names = new HashMap<>();
    sources.forEach(s -> names.put(s.id(), s.name()));
    Map<UUID, String> positions = new HashMap<>();
    List<PositionRef> refs = new ArrayList<>();
    for (OrgRecords.Position p : store.positions(ws)) {
      positions.put(p.id(), p.name());
      if (p.active()) refs.add(new PositionRef(p.id(), p.name()));
    }
    List<LendView> views = lends.list(ws).stream().map(l -> view(ws, l, names, positions)).toList();
    return new Overview(mayLend(ctx.role()), views, mayLend(ctx.role()) ? sources : List.of(), refs);
  }

  @Transactional
  public LendView lend(Access access, LendRequest request) {
    OrgGuard.Ctx ctx = lender(access);
    UUID ws = ctx.workspaceId();
    if (request == null || request.sourceId() == null) throw new ValidationException("Choose a connection to lend.");
    String kind = request.kind() == null ? "" : request.kind().strip().toLowerCase(java.util.Locale.ROOT);
    if (!MCP.equals(kind) && !API.equals(kind)) throw new ValidationException("Choose an MCP server or an API connector.");
    Source source = sources(ws).stream()
        .filter(s -> s.kind().equals(kind) && s.id().equals(request.sourceId())).findFirst()
        .orElseThrow(() -> new ValidationException("That connection is not one of this organization's."));
    if (request.positionId() != null) {
      store.position(ws, request.positionId()).filter(OrgRecords.Position::active)
          .orElseThrow(() -> new ValidationException("That position is not in this organization."));
    }
    Set<String> known = new HashSet<>();
    source.tools().forEach(t -> known.add(t.name()));
    List<String> tools = new ArrayList<>(new LinkedHashSet<>(request.tools() == null ? List.of() : request.tools()));
    tools.removeIf(t -> t == null || t.isBlank());
    for (String t : tools) {
      if (!known.contains(t)) throw new ValidationException("\"" + t + "\" is not a switched-on tool of " + source.name() + ".");
    }
    boolean askFirst = request.askFirst() == null || request.askFirst();
    Lend lend = lends.insert(ws, kind, source.id(), request.positionId(), tools, askFirst, ctx.userId());
    guard.changed(ctx, "connection_lent", source.name(), null, lend);
    return view(ws, lend, Map.of(source.id(), source.name()), positionNames(ws));
  }

  @Transactional
  public void revoke(Access access, UUID id) {
    OrgGuard.Ctx ctx = lender(access);
    Lend lend = lends.find(ctx.workspaceId(), id).orElseThrow(() -> new NotFoundException("Lend", id));
    lends.delete(ctx.workspaceId(), id);
    guard.changed(ctx, "connection_taken_back", lend.sourceId().toString(), lend, null);
  }

  private OrgGuard.Ctx ctx(Access access) {
    if (!enabled) throw new NotFoundException("Account", access.workspaceId());
    OrgGuard.Ctx ctx = guard.member(access);
    if (ctx.member().workspaceType() != WorkspaceType.ORGANIZATION) {
      throw new NotFoundException("Account", access.workspaceId());
    }
    return ctx;
  }

  private OrgGuard.Ctx lender(Access access) {
    OrgGuard.Ctx ctx = ctx(access);
    if (!mayLend(ctx.role())) {
      throw new PermissionDeniedException("org_connections_lend", "organization connections");
    }
    return ctx;
  }

  private Map<UUID, String> positionNames(UUID ws) {
    Map<UUID, String> out = new HashMap<>();
    store.positions(ws).forEach(p -> out.put(p.id(), p.name()));
    return out;
  }

  private LendView view(UUID ws, Lend l, Map<UUID, String> sourceNames, Map<UUID, String> positions) {
    String lentBy = l.lentBy() == null ? null : store.profile(ws, l.lentBy()).map(OrgRecords.Profile::displayName)
        .orElseGet(() -> directory.membership(ws, l.lentBy()).map(Membership::email).orElse(null));
    String sourceName = sourceNames.get(l.sourceId());
    return new LendView(l.id(), l.kind(), l.sourceId(), sourceName == null ? "Removed connection" : sourceName,
        l.positionId(), l.positionId() == null ? "Everyone" : positions.getOrDefault(l.positionId(), "Removed position"),
        l.tools(), l.askFirst(), lentBy, l.createdAt(), sourceName == null);
  }

  /** The organization's own connections: its MCP servers and its live API connectors. */
  List<Source> sources(UUID ws) {
    List<Source> out = new ArrayList<>();
    McpServers servers = mcp.getIfAvailable();
    if (servers != null) {
      for (McpServerDto s : servers.list(ws)) {
        if (!ws.equals(s.workspaceId())) continue;
        List<SourceTool> tools = new ArrayList<>();
        if (s.tools() != null) {
          for (McpToolDto t : s.tools()) {
            if (!t.enabled()) continue;
            tools.add(new SourceTool(t.name(), t.title() == null || t.title().isBlank() ? t.name() : t.title(),
                t.actionType() == null || t.actionType().sideEffecting()));
          }
        }
        out.add(new Source(MCP, s.id(), s.name(), s.url(), s.enabled() && "connected".equalsIgnoreCase(s.status()), tools));
      }
    }
    ServiceDefinitions defs = services.getIfAvailable();
    if (defs != null) {
      for (ServiceModel.Info info : defs.list(ws)) {
        if (!ServiceModel.LIVE.equals(info.versionStatus())) continue;
        List<SourceTool> tools = new ArrayList<>();
        for (ServiceModel.Action a : defs.actions(info.id())) {
          if (a.enabled()) tools.add(new SourceTool(a.name(), a.label() == null || a.label().isBlank() ? a.name() : a.label(), a.sideEffecting()));
        }
        out.add(new Source(API, info.id(), info.name(), info.baseUrl(),
            info.connectionStatus() == com.jizza.engine.api.enums.ConnectionStatus.CONNECTED, tools));
      }
    }
    return out;
  }

  // ── What a member's agents may use ───────────────────────────────────────────

  /**
   * Every tool lent to this person: by each organization they are an active member of, through a
   * lend to everyone or to a position they hold a seat on. Empty when Organization mode is off.
   */
  @Transactional(readOnly = true)
  public List<LentTool> lentTo(UUID userId) {
    if (!enabled || userId == null) return List.of();
    List<LentTool> out = new ArrayList<>();
    for (Membership m : directory.membershipsOf(userId)) {
      if (!m.active() || m.workspaceType() != WorkspaceType.ORGANIZATION) continue;
      UUID org = m.workspaceId();
      List<Lend> all = lends.list(org);
      if (all.isEmpty()) continue;
      Set<UUID> held = new HashSet<>();
      for (OrgRecords.Seat seat : store.seatsHeldBy(org, userId)) {
        if (seat.active() && seat.positionId() != null) held.add(seat.positionId());
      }
      Set<String> seen = new HashSet<>();
      for (Lend lend : all) {
        if (lend.positionId() != null && !held.contains(lend.positionId())) continue;
        for (LentTool t : toolsOf(org, m.workspaceName(), lend)) {
          // Two lends of the same tool: the first one wins, so the tool is offered once.
          if (seen.add(lend.kind() + ":" + lend.sourceId() + ":" + t.toolName())) out.add(t);
        }
      }
    }
    return out;
  }

  /** {@link #lentTo} grouped by app for the person's Ways into apps page. */
  @Transactional(readOnly = true)
  public List<LentToMe> lentToMe(UUID userId) {
    Map<String, List<LentTool>> grouped = new java.util.LinkedHashMap<>();
    for (LentTool t : lentTo(userId)) {
      grouped.computeIfAbsent(appKey(t.orgId(), t.lend().kind(), t.lend().sourceId()), k -> new ArrayList<>()).add(t);
    }
    Map<String, List<UUID>> choices = choices(userId);
    UUID jizza = jizzaOf(userId);
    Map<UUID, Map<UUID, String>> positionNames = new HashMap<>();
    Map<UUID, List<OrgRule>> rules = new HashMap<>();
    List<LentToMe> out = new ArrayList<>();
    for (var entry : grouped.entrySet()) {
      List<LentTool> tools = entry.getValue();
      LentTool first = tools.get(0);
      UUID org = first.orgId();
      Map<UUID, String> positions = positionNames.computeIfAbsent(org, o -> {
        Map<UUID, String> m = new HashMap<>();
        store.positions(o).forEach(p -> m.put(p.id(), p.name()));
        return m;
      });
      Set<String> lentBy = new LinkedHashSet<>();
      Set<String> through = new LinkedHashSet<>();
      boolean askFirst = false;
      for (LentTool t : tools) {
        askFirst |= t.lend().askFirst();
        Lend l = t.lend();
        through.add(l.positionId() == null ? "Everyone" : positions.getOrDefault(l.positionId(), "a position"));
        if (l.lentBy() != null) {
          store.profile(org, l.lentBy()).map(OrgRecords.Profile::displayName)
              .or(() -> directory.membership(org, l.lentBy()).map(Membership::email)).ifPresent(lentBy::add);
        }
      }
      List<UUID> chosen = choices.get(entry.getKey());
      out.add(new LentToMe(org, first.orgName(), first.lend().kind(), first.lend().sourceId(), first.sourceName(),
          first.method().label(), tools.stream().map(LentTool::label).distinct().toList(), askFirst,
          List.copyOf(lentBy), List.copyOf(through),
          chosen != null ? chosen : jizza == null ? List.of() : List.of(jizza), chosen != null,
          rules.computeIfAbsent(org, this::orgRules)));
    }
    return out;
  }

  /**
   * Saves which of the person's own agents may use an app lent to them. The app must be lent to them
   * now and every agent must be one of their own.
   */
  @Transactional
  public LentToMe chooseAgents(UUID userId, AgentsRequest request) {
    if (!enabled) throw new NotFoundException("Account", request == null ? null : request.orgId());
    if (request == null || request.orgId() == null || request.sourceId() == null || request.kind() == null) {
      throw new ValidationException("Choose an app lent to you.");
    }
    String key = appKey(request.orgId(), request.kind(), request.sourceId());
    boolean lent = lentTo(userId).stream()
        .anyMatch(t -> appKey(t.orgId(), t.lend().kind(), t.lend().sourceId()).equals(key));
    if (!lent) throw new NotFoundException("Lent app", request.sourceId());
    Set<UUID> own = new HashSet<>();
    AgentDirectory directoryOfAgents = agents.getIfAvailable();
    if (directoryOfAgents != null) directoryOfAgents.list(userId).forEach(a -> own.add(a.id()));
    List<UUID> ids = request.agentIds() == null ? List.of() : List.copyOf(new LinkedHashSet<>(request.agentIds()));
    for (UUID id : ids) {
      if (!own.contains(id)) throw new ValidationException("Choose only your own agents.");
    }
    lends.chooseAgents(userId, request.orgId(), request.kind(), request.sourceId(), ids);
    return lentToMe(userId).stream()
        .filter(l -> appKey(l.orgId(), l.kind(), l.sourceId()).equals(key)).findFirst()
        .orElseThrow(() -> new NotFoundException("Lent app", request.sourceId()));
  }

  /**
   * Whether this agent of the person may use this lent tool: one the person chose for the app, or,
   * until they choose, their Jizza only.
   */
  public boolean mayUse(AgentDto agent, LentTool tool, Map<String, List<UUID>> choices) {
    List<UUID> chosen = choices.get(appKey(tool.orgId(), tool.lend().kind(), tool.lend().sourceId()));
    return chosen == null ? agent.orchestrator() : chosen.contains(agent.id());
  }

  /** The person's saved choices, by app. */
  public Map<String, List<UUID>> choices(UUID userId) {
    Map<String, List<UUID>> out = new HashMap<>();
    for (OrgLendStore.AgentChoice c : lends.agentChoices(userId)) {
      out.put(appKey(c.workspaceId(), c.kind(), c.sourceId()), c.agentIds());
    }
    return out;
  }

  private List<OrgRule> orgRules(UUID org) {
    AutonomyPolicyStore rulesStore = policies.getIfAvailable();
    if (rulesStore == null) return List.of();
    return rulesStore.listForWorkspace(org).stream()
        .map(r -> new OrgRule(r.toolRef() == null ? "*" : r.toolRef(), r.rule().name().toLowerCase(java.util.Locale.ROOT)))
        .toList();
  }

  private UUID jizzaOf(UUID userId) {
    AgentDirectory directoryOfAgents = agents.getIfAvailable();
    if (directoryOfAgents == null) return null;
    try {
      return directoryOfAgents.orchestrator(userId).id();
    } catch (RuntimeException e) {
      return null;
    }
  }

  static String appKey(UUID org, String kind, UUID sourceId) {
    return org + ":" + kind + ":" + sourceId;
  }

  private List<LentTool> toolsOf(UUID org, String orgName, Lend lend) {
    Set<String> only = new HashSet<>(lend.tools());
    List<LentTool> out = new ArrayList<>();
    if (MCP.equals(lend.kind())) {
      McpServers servers = mcp.getIfAvailable();
      if (servers == null) return out;
      Optional<McpServerDto> found = servers.find(lend.sourceId());
      if (found.isEmpty() || !org.equals(found.get().workspaceId()) || !found.get().enabled()) return out;
      McpServerDto s = found.get();
      if (s.tools() == null) return out;
      for (McpToolDto t : s.tools()) {
        if (!t.enabled() || (!only.isEmpty() && !only.contains(t.name()))) continue;
        out.add(new LentTool(lend, org, orgName, s.name(), s.url(), ReachMethod.MCP, t.name(),
            t.title() == null || t.title().isBlank() ? t.name() : t.title(), t.description(), t.inputSchema(),
            t.actionType(), null));
      }
    } else if (API.equals(lend.kind())) {
      ServiceDefinitions defs = services.getIfAvailable();
      if (defs == null) return out;
      Optional<ServiceModel.Info> info = defs.find(lend.sourceId());
      if (info.isEmpty() || !ServiceModel.LIVE.equals(info.get().versionStatus())) return out;
      // The connector must be one of the organization's own, not a member's.
      if (defs.list(org).stream().noneMatch(i -> i.id().equals(lend.sourceId()))) return out;
      Map<UUID, ServiceModel.Api> apis = new HashMap<>();
      defs.apis(lend.sourceId()).forEach(a -> apis.put(a.id(), a));
      for (ServiceModel.Action a : defs.actions(lend.sourceId())) {
        if (!a.enabled() || (!only.isEmpty() && !only.contains(a.name()))) continue;
        ServiceModel.Api api = apis.get(a.apiId());
        if (api == null || !api.enabled()) continue;
        ActionType type = api.sideEffecting() ? ActionType.fromHttpMethod(api.httpMethod()) : ActionType.READ;
        if (api.sideEffecting() && !type.sideEffecting()) type = ActionType.UPDATE;
        out.add(new LentTool(lend, org, orgName, info.get().name(), info.get().baseUrl(), ReachMethod.API,
            a.name(), a.label() == null || a.label().isBlank() ? a.name() : a.label(),
            a.description() == null || a.description().isBlank() ? api.description() : a.description(),
            api.inputSchema(), type, a.id()));
      }
    }
    return out;
  }
}
