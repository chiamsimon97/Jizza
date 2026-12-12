package com.jizza.platform.usecase.modules;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.dto.AgentDto;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.modules.ModuleStore;
import com.jizza.engine.api.modules.ModuleStore.Module;
import com.jizza.engine.api.modules.ModuleStore.Page;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Modules and their pages (Module Builder, M4). A module belongs to one person and one of their
 * agents; its pages are drafts the builder edits and published versions people see.
 *
 * <p>Pages are built in the person's own account. Putting one into an organization, so its members
 * see it too, waits for that organization's Owner or an Admin to approve (Chiam, 10 Dec 2026).
 * Members see an approved page with their own connections, never the builder's.
 */
@Service
public class ModuleUseCase {

  public record PageSummary(String slug, String title, int position, boolean published,
                            int publishedVersion, Instant publishedAt, boolean draftChanged) {}

  public record ModuleView(UUID id, UUID agentId, String agentName, String agentKey, String name,
                           String icon, JsonNode theme, UUID orgId, String orgName, String orgStatus,
                           String orgNote, String builtBy, boolean mine, String ownerName,
                           List<PageSummary> pages, Instant updatedAt) {}

  public record Modules(List<ModuleView> mine, List<ModuleView> shared) {}

  public record PageView(UUID moduleId, String slug, String title, boolean canEdit,
                         JsonNode draft, JsonNode published, int publishedVersion,
                         Instant publishedAt, Instant updatedAt, ModuleView module) {}

  public record VersionView(int version, Instant publishedAt, boolean current) {}

  public record OrgReview(ModuleView module, String requestedBy, Instant requestedAt, String note) {}

  public record CreateModule(UUID agentId, String name, String icon, JsonNode theme, String firstPage,
                             JsonNode definition) {}

  public record UpdateModule(String name, String icon, JsonNode theme, Integer position) {}

  public record SavePage(String title, Integer position, JsonNode draft) {}

  public record OrgRequest(UUID orgId, String note) {}

  public record OrgDecision(boolean approve, String note) {}

  private final ModuleStore store;
  private final AgentDirectory agents;
  private final WorkspaceDirectory workspaces;
  private final AuditLog audit;
  /** A later publish to an approved module waits for an Owner or Admin again (JZ-30). */
  private final boolean reapproval;

  public ModuleUseCase(ModuleStore store, AgentDirectory agents, WorkspaceDirectory workspaces, AuditLog audit,
                       @Value("${jizza.modules.org-reapproval:true}") boolean reapproval) {
    this.store = store;
    this.agents = agents;
    this.workspaces = workspaces;
    this.audit = audit;
    this.reapproval = reapproval;
  }

  // ── Reading ─────────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  /** One place a page uses a tool: a part that reads from it, or a button that sends to it. */
  public record ToolUse(String kind, String serverId, String tool, String target, UUID moduleId, String moduleName,
                        String slug, String pageTitle, String componentId, String componentTitle, String role,
                        String actionLabel, List<String> fields) {}

  /** Where the person's own pages (their drafts, which are the newest) use each tool, list and workflow. */
  @Transactional(readOnly = true)
  public List<ToolUse> toolUses(UUID userId) {
    List<ToolUse> out = new ArrayList<>();
    for (Module m : store.modules(userId)) {
      for (Page p : store.pages(m.id())) {
        JsonNode def = p.draft() == null ? p.published() : p.draft();
        if (def == null) continue;
        for (JsonNode c : def.path("components")) {
          String cid = c.path("id").asText();
          String ctitle = c.path("title").asText(cid);
          JsonNode src = c.path("source");
          String sk = src.path("kind").asText("none");
          if (!"none".equals(sk) && !"sample".equals(sk)) {
            out.add(new ToolUse(sk, src.path("serverId").asText(null), src.path("tool").asText(null),
                firstText(src, "recordTypeId", "actionId"), m.id(), m.name(), p.slug(), p.title(), cid, ctitle,
                "reads", null, List.copyOf(PageDefinitions.usedFields(c))));
          }
          for (JsonNode a : c.path("actions")) {
            JsonNode t = a.path("target");
            String tk = t.path("kind").asText("none");
            if ("none".equals(tk)) continue;
            List<String> inputs = new ArrayList<>();
            a.path("inputs").fieldNames().forEachRemaining(inputs::add);
            out.add(new ToolUse(tk, t.path("serverId").asText(null), t.path("tool").asText(null),
                firstText(t, "recordTypeId", "workflowId", "actionId"), m.id(), m.name(), p.slug(), p.title(), cid, ctitle,
                "sends", a.path("label").asText("Run"), inputs));
          }
        }
      }
    }
    return out;
  }

  private static String firstText(JsonNode n, String... keys) {
    for (String k : keys) if (n.hasNonNull(k) && !n.path(k).asText().isBlank()) return n.path(k).asText();
    return null;
  }

  public Modules list(UUID userId, UUID agentId) {
    List<ModuleView> mine = store.modules(userId).stream()
        .filter(m -> agentId == null || agentId.equals(m.agentId()))
        .map(m -> view(m, userId)).toList();
    List<ModuleView> shared = new ArrayList<>();
    for (Membership ms : workspaces.membershipsOf(userId)) {
      if (!ms.active()) continue;
      List<Module> taken = new ArrayList<>(store.orgModules(ms.workspaceId(), "approved"));
      // An update waiting for approval: members keep the version approved before it.
      if (reapproval) taken.addAll(store.orgModules(ms.workspaceId(), "pending"));
      for (Module m : taken) {
        if (m.userId().equals(userId) || !builderStillIn(m)) continue;
        ModuleView v = view(m, userId);
        // Members see a shared module once it has a page they can open.
        if (v.pages().stream().anyMatch(PageSummary::published)) shared.add(v);
      }
    }
    return new Modules(mine, shared);
  }

  @Transactional(readOnly = true)
  public ModuleView get(UUID userId, UUID moduleId) {
    return view(visible(userId, moduleId), userId);
  }

  @Transactional(readOnly = true)
  public PageView page(UUID userId, UUID moduleId, String slug) {
    Module m = visible(userId, moduleId);
    Page p = store.page(moduleId, slug).orElseThrow(() -> new NotFoundException("Page", slug));
    boolean mine = m.userId().equals(userId);
    Shown shown = shown(userId, m, p);
    if (!mine && shown == null) throw new NotFoundException("Page", slug);
    return new PageView(moduleId, p.slug(), p.title(), mine, mine ? p.draft() : null,
        shown == null ? null : shown.definition(), shown == null ? p.publishedVersion() : shown.version(),
        p.publishedAt(), p.updatedAt(), view(m, userId));
  }

  @Transactional(readOnly = true)
  public List<VersionView> versions(UUID userId, UUID moduleId, String slug) {
    owned(userId, moduleId);
    Page p = store.page(moduleId, slug).orElseThrow(() -> new NotFoundException("Page", slug));
    return store.versions(p.id()).stream()
        .map(v -> new VersionView(v.version(), v.publishedAt(), v.version() == p.publishedVersion())).toList();
  }

  // ── Changing ────────────────────────────────────────────────────────────────

  @Transactional
  public ModuleView create(UUID userId, CreateModule in, String builtBy) {
    AgentDto agent = ownAgent(userId, in.agentId());
    String name = name(in.name(), "My pages");
    Module m = store.insertModule(userId, agent.id(), name, clip(in.icon(), 40), theme(in.theme()),
        "jizza".equals(builtBy) ? "jizza" : "user");
    String title = name(in.firstPage(), "Overview");
    store.insertPage(m.id(), slug(title, List.of()), title, 0,
        in.definition() == null ? PageDefinitions.empty() : PageDefinitions.check(in.definition(), false));
    audit.record(userId, ActorType.USER, userId, "module.created", m.id().toString(), Json.obj().put("name", name));
    return view(m, userId);
  }

  @Transactional
  public ModuleView update(UUID userId, UUID moduleId, UpdateModule in) {
    owned(userId, moduleId);
    Module m = store.updateModule(moduleId, in.name() == null ? null : name(in.name(), "My pages"),
        clip(in.icon(), 40), in.theme() == null ? null : theme(in.theme()), in.position());
    return view(m, userId);
  }

  @Transactional
  public void delete(UUID userId, UUID moduleId) {
    owned(userId, moduleId);
    store.deleteModule(moduleId);
    audit.record(userId, ActorType.USER, userId, "module.deleted", moduleId.toString(), Json.obj());
  }

  @Transactional
  public PageView addPage(UUID userId, UUID moduleId, SavePage in) {
    owned(userId, moduleId);
    List<Page> pages = store.pages(moduleId);
    if (pages.size() >= 30) throw new ValidationException("A module holds 30 pages at most");
    String title = name(in.title(), "New page");
    Page p = store.insertPage(moduleId, slug(title, pages.stream().map(Page::slug).toList()), title, pages.size(),
        in.draft() == null ? PageDefinitions.empty() : PageDefinitions.check(in.draft(), false));
    return page(userId, moduleId, p.slug());
  }

  @Transactional
  public PageView savePage(UUID userId, UUID moduleId, String slug, SavePage in) {
    owned(userId, moduleId);
    Page p = store.page(moduleId, slug).orElseThrow(() -> new NotFoundException("Page", slug));
    JsonNode draft = in.draft() == null ? null : PageDefinitions.check(in.draft(), false);
    store.updatePage(p.id(), in.title() == null ? null : name(in.title(), p.title()), in.position(), draft);
    return page(userId, moduleId, slug);
  }

  @Transactional
  public PageView publish(UUID userId, UUID moduleId, String slug) {
    owned(userId, moduleId);
    Page p = store.page(moduleId, slug).orElseThrow(() -> new NotFoundException("Page", slug));
    ObjectNode def = PageDefinitions.check(p.draft(), true);
    store.publish(p.id(), def, userId);
    audit.record(userId, ActorType.USER, userId, "module.page.published", moduleId + "/" + slug,
        Json.obj().put("version", p.publishedVersion() + 1));
    afterPublish(userId, store.module(moduleId).orElseThrow(), p.title());
    return page(userId, moduleId, slug);
  }

  @Transactional
  public PageView restore(UUID userId, UUID moduleId, String slug, int version) {
    owned(userId, moduleId);
    Page p = store.page(moduleId, slug).orElseThrow(() -> new NotFoundException("Page", slug));
    var v = store.versions(p.id()).stream().filter(x -> x.version() == version).findFirst()
        .orElseThrow(() -> new NotFoundException("Version", version));
    store.updatePage(p.id(), null, null, v.definition());
    return page(userId, moduleId, slug);
  }

  @Transactional
  public void deletePage(UUID userId, UUID moduleId, String slug) {
    owned(userId, moduleId);
    if (store.pages(moduleId).size() <= 1) throw new ValidationException("A module keeps at least one page. Delete the module instead.");
    Page p = store.page(moduleId, slug).orElseThrow(() -> new NotFoundException("Page", slug));
    store.deletePage(p.id());
  }

  // ── Organizations ───────────────────────────────────────────────────────────

  /** Asks an organization the person belongs to to take the module in. */
  @Transactional
  public ModuleView requestOrg(UUID userId, UUID moduleId, OrgRequest in) {
    Module m = owned(userId, moduleId);
    if (in.orgId() == null) throw new ValidationException("Choose an organization");
    Membership ms = workspaces.membership(in.orgId(), userId).filter(Membership::active)
        .orElseThrow(() -> new ValidationException("You are not a member of that organization"));
    if (!ms.workspaceType().hasMembers()) throw new ValidationException("Only an organization or family can take a page in");
    boolean admin = ms.role() == WorkspaceRole.OWNER || ms.role() == WorkspaceRole.ADMIN;
    // An approval belongs to one organization; asking another starts again.
    if (!in.orgId().equals(m.orgId())) store.approvePages(m.id(), false);
    // An admin's own request needs no second person: it is approved as it is made.
    Module out = store.setOrg(m.id(), in.orgId(), admin ? "approved" : "pending", clip(in.note(), 300), admin ? userId : null);
    if (admin) store.approvePages(m.id(), true);
    audit.record(userId, ActorType.USER, userId, admin ? "module.org.approved" : "module.org.requested",
        moduleId.toString(), Json.obj().put("orgId", in.orgId().toString()));
    return view(out, userId);
  }

  /** Takes the module back out of its organization, or withdraws a request. */
  @Transactional
  public ModuleView leaveOrg(UUID userId, UUID moduleId) {
    owned(userId, moduleId);
    store.approvePages(moduleId, false);
    return view(store.setOrg(moduleId, null, null, null, null), userId);
  }

  @Transactional(readOnly = true)
  public List<OrgReview> reviews(UUID userId) {
    List<OrgReview> out = new ArrayList<>();
    for (Membership ms : workspaces.membershipsOf(userId)) {
      if (!ms.active() || !(ms.role() == WorkspaceRole.OWNER || ms.role() == WorkspaceRole.ADMIN)) continue;
      for (Module m : store.orgModules(ms.workspaceId(), "pending")) {
        out.add(new OrgReview(view(m, userId), agentsOwnerName(m.userId(), ms.workspaceId()), m.orgRequestedAt(), m.orgNote()));
      }
    }
    return out;
  }

  @Transactional
  public ModuleView review(UUID userId, UUID moduleId, OrgDecision in) {
    Module m = store.module(moduleId).orElseThrow(() -> new NotFoundException("Module", moduleId));
    if (m.orgId() == null || !"pending".equals(m.orgStatus())) throw new ValidationException("This page is not waiting for approval");
    Membership ms = workspaces.membership(m.orgId(), userId).filter(Membership::active)
        .filter(x -> x.role() == WorkspaceRole.OWNER || x.role() == WorkspaceRole.ADMIN)
        .orElseThrow(() -> new NotFoundException("Module", moduleId));
    // Turning down an update keeps the module, and members keep the version approved before it.
    boolean update = reapproval && store.pages(moduleId).stream().anyMatch(p -> p.approvedVersion() != null);
    String status = in.approve() || update ? "approved" : "rejected";
    Module out = store.setOrg(moduleId, m.orgId(), status, clip(in.note(), 300), userId);
    if (in.approve()) store.approvePages(moduleId, true);
    audit.record(userId, ActorType.USER, userId, in.approve() ? "module.org.approved" : "module.org.rejected",
        moduleId.toString(), Json.obj().put("orgId", ms.workspaceId().toString()));
    return view(out, userId);
  }

  // ── Access ──────────────────────────────────────────────────────────────────

  /** The module when the person owns it; otherwise not found. */
  public Module owned(UUID userId, UUID moduleId) {
    Module m = store.module(moduleId).orElseThrow(() -> new NotFoundException("Module", moduleId));
    if (!m.userId().equals(userId)) throw new NotFoundException("Module", moduleId);
    return m;
  }

  /** The module when the person owns it or belongs to the organization that approved it. */
  public Module visible(UUID userId, UUID moduleId) {
    Module m = store.module(moduleId).orElseThrow(() -> new NotFoundException("Module", moduleId));
    if (m.userId().equals(userId)) return m;
    if (m.orgId() != null && ("approved".equals(m.orgStatus()) || hasApprovedUpdatePending(m))
        && workspaces.membership(m.orgId(), userId).filter(Membership::active).isPresent()
        && builderStillIn(m)) return m;
    // The organization's Owner and Admins look at a page before they approve it.
    if (m.orgId() != null && "pending".equals(m.orgStatus())
        && workspaces.membership(m.orgId(), userId).filter(Membership::active)
            .filter(ms -> ms.role() == WorkspaceRole.OWNER || ms.role() == WorkspaceRole.ADMIN).isPresent()) return m;
    throw new NotFoundException("Module", moduleId);
  }

  /** A module once approved, with a later publish waiting for approval again. */
  private boolean hasApprovedUpdatePending(Module m) {
    return reapproval && "pending".equals(m.orgStatus())
        && store.pages(m.id()).stream().anyMatch(p -> p.approvedVersion() != null);
  }

  private boolean orgAdmin(UUID userId, UUID orgId) {
    return orgId != null && workspaces.membership(orgId, userId).filter(Membership::active)
        .filter(ms -> ms.role() == WorkspaceRole.OWNER || ms.role() == WorkspaceRole.ADMIN).isPresent();
  }

  /** A page's definition as one viewer sees it, and its version. */
  public record Shown(JsonNode definition, int version) {}

  /**
   * What {@code viewer} sees of a published page: the builder sees the newest publish, as does an
   * Owner or Admin while it waits for their approval; members of the organization see the version
   * it approved. Null when there is nothing for them to see.
   */
  public Shown shown(UUID viewer, Module m, Page p) {
    if (p.published() == null) return null;
    Shown newest = new Shown(p.published(), p.publishedVersion());
    if (!reapproval || m.userId().equals(viewer) || m.orgId() == null) return newest;
    if ("pending".equals(m.orgStatus()) && orgAdmin(viewer, m.orgId())) return newest;
    Integer approved = p.approvedVersion();
    if (approved == null) return null;
    if (approved == p.publishedVersion()) return newest;
    return store.versions(p.id()).stream().filter(v -> v.version() == approved).findFirst()
        .map(v -> new Shown(v.definition(), v.version())).orElse(null);
  }

  /**
   * After the builder publishes a page of an organization's module: an Owner or Admin's own
   * publish is approved as it is made; anyone else's waits for approval again.
   */
  private void afterPublish(UUID userId, Module m, String pageTitle) {
    if (!reapproval || m.orgId() == null) return;
    if (!"approved".equals(m.orgStatus()) && !"pending".equals(m.orgStatus())) return;
    if (orgAdmin(userId, m.orgId())) {
      if ("approved".equals(m.orgStatus())) store.approvePages(m.id(), true);
      return;
    }
    if ("approved".equals(m.orgStatus())) {
      store.setOrg(m.id(), m.orgId(), "pending", clip("Updated " + pageTitle, 300), null);
      audit.record(userId, ActorType.USER, userId, "module.org.requested", m.id().toString(),
          Json.obj().put("orgId", m.orgId().toString()).put("update", true));
    }
  }

  /** An approved module stops reaching members once its builder has left the organization. */
  private boolean builderStillIn(Module m) {
    return workspaces.membership(m.orgId(), m.userId()).filter(Membership::active).isPresent();
  }

  AgentDto ownAgent(UUID userId, UUID agentId) {
    if (agentId == null) throw new ValidationException("Choose the agent that looks after these pages");
    return agents.byId(agentId).filter(a -> userId.equals(a.userId()))
        .orElseThrow(() -> new ValidationException("That agent is not one of yours"));
  }

  private ModuleView view(Module m, UUID viewer) {
    Optional<AgentDto> agent = agents.byId(m.agentId());
    String orgName = m.orgId() == null ? null : workspaces.workspace(m.orgId()).map(WorkspaceDirectory.Workspace::name).orElse(null);
    boolean mine = m.userId().equals(viewer);
    List<PageSummary> pages = new ArrayList<>();
    for (Page p : store.pages(m.id())) {
      if (mine) {
        pages.add(new PageSummary(p.slug(), p.title(), p.position(), p.published() != null, p.publishedVersion(),
            p.publishedAt(), p.published() == null || !Objects.equals(p.published(), checkedOrNull(p.draft()))));
        continue;
      }
      Shown shown = shown(viewer, m, p);
      if (shown != null) {
        pages.add(new PageSummary(p.slug(), p.title(), p.position(), true, shown.version(), p.publishedAt(), false));
      }
    }
    // A member sees an update waiting for approval as the approved module it still is for them.
    String orgStatus = !mine && "pending".equals(m.orgStatus()) && !orgAdmin(viewer, m.orgId()) ? "approved" : m.orgStatus();
    return new ModuleView(m.id(), m.agentId(), agent.map(AgentDto::name).orElse(""), agent.map(AgentDto::key).orElse(null),
        m.name(), m.icon(), m.theme(), m.orgId(), orgName, orgStatus, m.orgNote(), m.builtBy(), mine,
        mine ? null : agentsOwnerName(m.userId(), m.orgId()), pages, m.updatedAt());
  }

  private static JsonNode checkedOrNull(JsonNode draft) {
    try {
      return PageDefinitions.check(draft, false);
    } catch (RuntimeException e) {
      return null;
    }
  }

  private String agentsOwnerName(UUID ownerId, UUID orgId) {
    if (orgId == null) return null;
    return workspaces.membership(orgId, ownerId).map(Membership::email).orElse(null);
  }

  private static JsonNode theme(JsonNode t) {
    if (t == null || !t.isObject()) return Json.obj();
    ObjectNode o = Json.obj();
    for (String k : List.of("accent", "density", "radius", "font", "palette", "surface")) {
      if (t.hasNonNull(k) && t.path(k).isValueNode()) o.put(k, clip(t.path(k).asText(), 40));
    }
    return o;
  }

  static String slug(String title, List<String> taken) {
    String s = Normalizer.normalize(title, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
        .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    if (s.isEmpty()) s = "page";
    if (s.length() > 50) s = s.substring(0, 50);
    String out = s;
    int n = 2;
    while (taken.contains(out)) out = s + "-" + n++;
    return out;
  }

  private static String name(String s, String fallback) {
    String v = s == null || s.isBlank() ? fallback : s.strip();
    return v.length() > 80 ? v.substring(0, 80) : v;
  }

  private static String clip(String s, int max) {
    if (s == null) return null;
    String v = s.strip();
    return v.length() > max ? v.substring(0, max) : v;
  }
}
