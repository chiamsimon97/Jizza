package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.blueprint.BlueprintCheck;
import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.BlueprintGraph;
import com.jizza.engine.api.blueprint.BlueprintRefs;
import com.jizza.engine.api.blueprint.BlueprintStore;
import com.jizza.engine.api.blueprint.BlueprintStore.Blueprint;
import com.jizza.engine.api.blueprint.BlueprintStore.Version;
import com.jizza.engine.api.blueprint.Field;
import com.jizza.engine.api.blueprint.JobStore;
import com.jizza.engine.api.blueprint.NodeKind;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.JizzaException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.PermissionDeniedException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.organization.OrgRecords.Position;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.organization.OrgGrants.Effective;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Blueprints and their versions (spec 2.6, 4.2, 5.2, 5.8): listing what a person may see, drawing and
 * saving a draft (the checks show as warnings), publishing (an error blocks it), archiving, versions
 * and where a team blueprint is used. Every read and write goes through {@link OrgAccess}: a blueprint
 * a person may not see is not found, one they see but may not change is refused.
 */
@Service
public class BlueprintUseCase {

  private static final Pattern PREFIX = Pattern.compile("^[A-Z][A-Z0-9]{1,7}$");
  private static final int MAX_GRAPH_CHARS = 600_000;

  public record Summary(UUID id, String name, String description, String kind, String status, Integer currentVersion,
                        UUID ownerUnitId, String ownerUnitName, String numberPrefix, boolean allowConfidential,
                        boolean hasDraft, boolean canEdit, boolean canPublish, boolean canStart, Instant updatedAt) {}

  public record VersionView(int version, JsonNode graph, JsonNode startForm, JsonNode handBack, JsonNode defaults,
                            Instant publishedAt, String publishedByName, JsonNode checkReport,
                            Integer runningJobs) {}

  public record Detail(Summary summary, JsonNode startRule, VersionView draft, VersionView published) {}

  public record SaveResult(VersionView draft, BlueprintCheck.Report report) {}

  public record UsedBy(UUID blueprintId, String blueprintName, int version, String stage) {}

  /** What is posted when a blueprint is created. */
  public record Create(String name, String description, String kind, UUID ownerUnitId, String numberPrefix,
                       JsonNode startRule, Boolean allowConfidential) {}

  /** A draft as saved: the details of the blueprint and its route; a part left null keeps what it was. */
  public record Draft(String name, String description, String numberPrefix, JsonNode startRule,
                      Boolean allowConfidential, JsonNode graph, JsonNode startForm, JsonNode handBack,
                      JsonNode defaults) {}

  /** Publishing was refused: the report says every problem, with the step, field and path. */
  public static final class CheckFailedException extends JizzaException {
    private final BlueprintCheck.Report report;

    public CheckFailedException(BlueprintCheck.Report report) {
      super(HttpStatus.UNPROCESSABLE_ENTITY, "blueprint-check-failed", "The blueprint can't be published yet",
          report.errors().isEmpty() ? "The blueprint has problems."
              : report.errors().size() + (report.errors().size() == 1 ? " problem" : " problems")
                  + " must be fixed first: " + report.errors().get(0).message());
      this.report = report;
    }

    @Override
    public org.springframework.http.ProblemDetail toProblemDetail() {
      var pd = super.toProblemDetail();
      pd.setProperty("problems", Json.toNode(report.problems()));
      return pd;
    }

    public BlueprintCheck.Report report() { return report; }
  }

  private final OrgGuard guard;
  private final OrgAccess access;
  private final OrgStore org;
  private final BlueprintStore store;
  private final BlueprintCheck checker;
  private final JobStore jobs;
  private final OrgClockService clocks;

  public BlueprintUseCase(OrgGuard guard, OrgAccess access, OrgStore org, BlueprintStore store, BlueprintCheck checker, JobStore jobs,
                          OrgClockService clocks) {
    this.guard = guard;
    this.access = access;
    this.org = org;
    this.store = store;
    this.checker = checker;
    this.jobs = jobs;
    this.clocks = clocks;
  }

  // ── Reading ───────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public List<Summary> list(Access who, boolean includeArchived) {
    var ctx = guard.enabled(who);
    Rights rights = rights(ctx);
    List<Summary> out = new ArrayList<>();
    for (Blueprint bp : store.blueprints(ctx.workspaceId())) {
      if (bp.archived() && !includeArchived) continue;
      if (rights.canView(bp)) out.add(summary(ctx.workspaceId(), bp, rights));
    }
    return out;
  }

  @Transactional(readOnly = true)
  public Detail get(Access who, UUID id) {
    var ctx = guard.enabled(who);
    Rights rights = rights(ctx);
    Blueprint bp = visible(ctx.workspaceId(), id, rights);
    Version draft = rights.canEdit(bp) ? store.draft(ctx.workspaceId(), id).orElse(null) : null;
    Version published = bp.currentVersion() == null ? null
        : store.version(ctx.workspaceId(), id, bp.currentVersion()).orElse(null);
    return new Detail(summary(ctx.workspaceId(), bp, rights), bp.startRule(), view(draft), view(published));
  }

  @Transactional(readOnly = true)
  public List<VersionView> versions(Access who, UUID id) {
    var ctx = guard.enabled(who);
    Rights rights = rights(ctx);
    Blueprint bp = visible(ctx.workspaceId(), id, rights);
    // Only people who may change the blueprint see how many jobs run on each version; it is a count, never a job.
    java.util.Map<Integer, Integer> running = rights.canEdit(bp) ? jobs.openJobCountsByVersion(ctx.workspaceId(), id) : null;
    return store.versions(ctx.workspaceId(), id).stream().map(v -> {
      VersionView base = view(v);
      return new VersionView(base.version(), base.graph(), base.startForm(), base.handBack(), base.defaults(),
          base.publishedAt(), base.publishedByName(), base.checkReport(),
          running == null || !v.published() ? null : running.getOrDefault(v.version(), 0));
    }).toList();
  }

  /** The blueprints whose current published version opens this one in a stage. */
  @Transactional(readOnly = true)
  public List<UsedBy> usedBy(Access who, UUID id) {
    var ctx = guard.enabled(who);
    Rights rights = rights(ctx);
    visible(ctx.workspaceId(), id, rights);
    return usersOfTeamBlueprint(ctx.workspaceId(), id);
  }

  // ── Writing ───────────────────────────────────────────────────────────────

  @Transactional
  public Detail create(Access who, Create in) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    org.lock(ws);
    Rights rights = rights(ctx);
    String kind = in.kind() == null ? "" : in.kind().trim().toLowerCase(java.util.Locale.ROOT);
    if (!kind.equals("company") && !kind.equals("team")) {
      throw new ValidationException("A blueprint is either a company blueprint or a team blueprint.");
    }
    Unit owner;
    if (kind.equals("company")) {
      if (!rights.effective.holds(Permissions.BLUEPRINT_COMPANY_DESIGN)) {
        throw new PermissionDeniedException(Permissions.BLUEPRINT_COMPANY_DESIGN, "org");
      }
      owner = org.root(ws).orElseThrow(() -> new NotFoundException("Unit", "root"));
    } else {
      UUID unit = in.ownerUnitId();
      owner = unit == null ? null : org.unit(ws, unit).filter(Unit::active).orElse(null);
      if (owner == null) throw new ValidationException("Choose the unit that owns this team blueprint.");
      if (!rights.effective.coversUnit(Permissions.BLUEPRINT_DESIGN, rights.snapshot, owner.id())) {
        throw new PermissionDeniedException(Permissions.BLUEPRINT_DESIGN, "org");
      }
    }
    String name = OrgTreeRules.cleanName(in.name(), "Name");
    String prefix = prefix(in.numberPrefix(), org.settings(ws).orElseThrow().jobPrefix());
    checkNameFree(ws, name, null);
    JsonNode startRule = in.startRule() == null ? emptyStartRule() : checkStartRule(ws, in.startRule());
    Blueprint bp = store.insertBlueprint(ws, owner.id(), name, in.description() == null ? "" : in.description().trim(),
        kind, prefix, startRule, Boolean.TRUE.equals(in.allowConfidential()), null, ctx.userId(), ctx.actorName());
    // A new blueprint starts as Start leading to Hand back, so there is a route to draw on.
    ObjectNode graph = Json.obj();
    graph.putArray("nodes")
        .addObject().put("id", "start").put("kind", "start").put("label", "Start").putObject("config");
    ((com.fasterxml.jackson.databind.node.ArrayNode) graph.get("nodes"))
        .addObject().put("id", "done").put("kind", "hand_back").put("label", "Hand back").putObject("config");
    graph.putArray("edges").addObject().put("from", "start").put("to", "done").putNull("branch");
    var report = report(ws, bp, graph, Json.mapper().createArrayNode(), Json.mapper().createArrayNode());
    store.saveDraft(ws, bp.id(), graph, Json.mapper().createArrayNode(), Json.mapper().createArrayNode(),
        Json.obj(), Json.toNode(report));
    guard.changed(ctx, "blueprint_created", name, null, Json.obj().put("kind", kind).put("unit", owner.name()));
    return get(who, bp.id());
  }

  @Transactional
  public SaveResult saveDraft(Access who, UUID id, Draft in) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    Rights rights = rights(ctx);
    Blueprint bp = editable(ws, id, rights);
    // A new draft starts from the published version, so changing a published blueprint never starts from nothing.
    final Integer published = bp.currentVersion();
    Version current = store.draft(ws, id)
        .or(() -> published == null ? java.util.Optional.empty() : store.version(ws, id, published))
        .orElse(null);

    String name = in.name() == null ? bp.name() : OrgTreeRules.cleanName(in.name(), "Name");
    if (!name.equalsIgnoreCase(bp.name())) checkNameFree(ws, name, id);
    String prefix = in.numberPrefix() == null ? bp.numberPrefix() : prefix(in.numberPrefix(), bp.numberPrefix());
    JsonNode startRule = in.startRule() == null ? bp.startRule() : checkStartRule(ws, in.startRule());
    boolean confidential = in.allowConfidential() == null ? bp.allowConfidential() : in.allowConfidential();
    String description = in.description() == null ? bp.description() : in.description().trim();
    store.updateBlueprint(ws, id, name, description, prefix, startRule, confidential);
    bp = store.blueprint(ws, id).orElseThrow();

    JsonNode graph = pick(in.graph(), current == null ? null : current.graph(), Json.obj());
    JsonNode startForm = pick(in.startForm(), current == null ? null : current.startForm(), Json.mapper().createArrayNode());
    JsonNode handBack = pick(in.handBack(), current == null ? null : current.handBack(), Json.mapper().createArrayNode());
    JsonNode defaults = pick(in.defaults(), current == null ? null : current.defaults(), Json.obj());
    if (graph.toString().length() + startForm.toString().length() + handBack.toString().length() > MAX_GRAPH_CHARS) {
      throw new ValidationException("The blueprint is too large to save.");
    }
    var report = report(ws, bp, graph, startForm, handBack);
    Version saved = store.saveDraft(ws, id, graph, startForm, handBack, defaults, Json.toNode(report));
    return new SaveResult(view(saved), report);
  }

  /** What the blueprint's clocks add up to on its longest path, for a job of the priority; shown before posting. */
  public record RouteEstimate(double workingDays, long hours, List<String> path, String priority) {}

  @Transactional(readOnly = true)
  public RouteEstimate estimate(Access who, UUID id, String priority) {
    var ctx = guard.enabled(who);
    Rights rights = rights(ctx);
    Blueprint bp = visible(ctx.workspaceId(), id, rights);
    if (bp.currentVersion() == null) throw new ConflictException("Publish the blueprint first.");
    Version v = store.version(ctx.workspaceId(), id, bp.currentVersion()).orElseThrow();
    String p = priority == null || priority.isBlank() ? "normal" : priority.toLowerCase(java.util.Locale.ROOT);
    var e = clocks.routeEstimate(ctx.workspaceId(), BlueprintCodec.graph(v.graph()), p);
    return new RouteEstimate(clocks.workingDays(ctx.workspaceId(), e.length()), e.length().toHours(), e.path(), p);
  }

  @Transactional
  public void discardDraft(Access who, UUID id) {
    var ctx = guard.enabled(who);
    Rights rights = rights(ctx);
    editable(ctx.workspaceId(), id, rights);
    Version draft = store.draft(ctx.workspaceId(), id).orElseThrow(() -> new ConflictException("There is no draft to discard."));
    Blueprint bp = store.blueprint(ctx.workspaceId(), id).orElseThrow();
    if (bp.currentVersion() == null) {
      throw new ConflictException("A blueprint that was never published keeps its draft; archive it instead.");
    }
    store.discardDraft(ctx.workspaceId(), id);
    guard.changed(ctx, "blueprint_draft_discarded", bp.name(), Json.obj().put("version", draft.version()), null);
  }

  @Transactional
  public Detail publish(Access who, UUID id) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    org.lock(ws);
    Rights rights = rights(ctx);
    Blueprint bp = visible(ws, id, rights);
    if (bp.archived()) throw new ConflictException("This blueprint is archived.");
    if (!rights.canPublish(bp)) {
      throw new PermissionDeniedException(bp.company() ? Permissions.BLUEPRINT_COMPANY_DESIGN : Permissions.BLUEPRINT_PUBLISH, "org");
    }
    Version draft = store.draft(ws, id).orElseThrow(() -> new ConflictException("There is no draft to publish."));
    var report = report(ws, bp, draft.graph(), draft.startForm(), draft.handBack());
    if (!report.publishable()) {
      store.saveDraft(ws, id, draft.graph(), draft.startForm(), draft.handBack(), draft.defaults(), Json.toNode(report));
      throw new CheckFailedException(report);
    }
    Version published = store.publishDraft(ws, id, ctx.userId(), ctx.actorName(), Json.toNode(report));
    guard.changed(ctx, "blueprint_published", bp.name(), Json.obj().put("previousVersion",
        bp.currentVersion() == null ? 0 : bp.currentVersion()), Json.obj().put("version", published.version()));
    return get(who, id);
  }

  @Transactional
  public void archive(Access who, UUID id) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    org.lock(ws);
    Rights rights = rights(ctx);
    Blueprint bp = editable(ws, id, rights);
    if (bp.archived()) return;
    List<UsedBy> users = usersOfTeamBlueprint(ws, id);
    if (!users.isEmpty()) {
      throw new ConflictException("'" + bp.name() + "' is used by " + describe(users) + ". Remove it from there first.");
    }
    store.archiveBlueprint(ws, id);
    guard.changed(ctx, "blueprint_archived", bp.name(), Json.obj().put("status", bp.status()), null);
  }

  // ── Where things are used (spec 5.8) ──────────────────────────────────────

  /** Refuses with the list of users when a published blueprint still points at the unit, seat or position. */
  @Transactional(readOnly = true)
  public void requireUnused(UUID ws, String what, UUID id, String name) {
    List<String> users = new ArrayList<>();
    Map<UUID, Blueprint> byId = new HashMap<>();
    for (Blueprint bp : store.blueprints(ws)) byId.put(bp.id(), bp);
    for (Version v : store.currentVersions(ws)) {
      Blueprint bp = byId.get(v.blueprintId());
      BlueprintRefs refs = BlueprintRefs.of(BlueprintCodec.graph(v.graph()), bp.startRule());
      boolean used = switch (what) {
        case "unit" -> refs.units().contains(id) || bp.ownerUnitId().equals(id);
        case "seat" -> refs.seats().contains(id);
        case "position" -> refs.positions().contains(id);
        default -> false;
      };
      if (used) users.add(bp.name() + " (version " + v.version() + ")");
    }
    if (!users.isEmpty()) {
      throw new ConflictException("'" + name + "' is used by " + String.join(", ", users)
          + ". Change those blueprints first.");
    }
  }

  private List<UsedBy> usersOfTeamBlueprint(UUID ws, UUID teamId) {
    Map<UUID, Blueprint> byId = new HashMap<>();
    for (Blueprint bp : store.blueprints(ws)) byId.put(bp.id(), bp);
    List<UsedBy> out = new ArrayList<>();
    for (Version v : store.currentVersions(ws)) {
      BlueprintGraph graph = BlueprintCodec.graph(v.graph());
      for (BlueprintGraph.Node n : graph.nodes()) {
        if (n.kind() == com.jizza.engine.api.blueprint.NodeKind.STAGE
            && teamId.equals(BlueprintCodec.stage(n).teamBlueprintId())) {
          out.add(new UsedBy(v.blueprintId(), byId.get(v.blueprintId()).name(), v.version(), n.name()));
        }
      }
    }
    return out;
  }

  private static String describe(List<UsedBy> users) {
    List<String> parts = new ArrayList<>();
    for (UsedBy u : users) parts.add(u.blueprintName() + " v" + u.version() + " (stage " + u.stage() + ")");
    return String.join(", ", parts);
  }

  // ── Rights ────────────────────────────────────────────────────────────────

  /** What the caller may do, from one snapshot of the organization. */
  private final class Rights {
    final OrgGuard.Ctx ctx;
    final OrgSnapshot snapshot;
    final Effective effective;
    final Set<UUID> myPositions = new HashSet<>();
    final Set<UUID> myUnitsAndAbove = new HashSet<>();

    Rights(OrgGuard.Ctx ctx, OrgSnapshot snapshot, Effective effective) {
      this.ctx = ctx;
      this.snapshot = snapshot;
      this.effective = effective;
      for (Seat s : snapshot.seatsHeldBy(ctx.userId())) {
        myPositions.add(s.positionId());
        // A seat in a unit counts as being "in" every unit above it, so a start rule for a department reaches its squads.
        Unit u = snapshot.units().get(s.unitId());
        for (Unit other : snapshot.units().values()) {
          if (u != null && OrgTreeRules.inSubtree(u.path(), other.path())) myUnitsAndAbove.add(other.id());
        }
      }
    }

    boolean owner() { return ctx.role() == WorkspaceRole.OWNER; }

    boolean canEdit(Blueprint bp) {
      if (AdhocUseCase.KIND.equals(bp.kind())) return false;
      return bp.company() ? effective.holds(Permissions.BLUEPRINT_COMPANY_DESIGN)
          : effective.coversUnit(Permissions.BLUEPRINT_DESIGN, snapshot, bp.ownerUnitId());
    }

    boolean canPublish(Blueprint bp) {
      if (AdhocUseCase.KIND.equals(bp.kind())) return false;
      return bp.company() ? effective.holds(Permissions.BLUEPRINT_COMPANY_DESIGN)
          : effective.coversUnit(Permissions.BLUEPRINT_PUBLISH, snapshot, bp.ownerUnitId());
    }

    /** Who may start it: positions, units, or everyone who may post jobs; the Owner always may. */
    boolean canStart(Blueprint bp) {
      if (bp.archived() || bp.currentVersion() == null) return false;
      if (owner()) return true;
      if (!effective.holds(Permissions.JOB_POST)) return false;
      JsonNode rule = bp.startRule();
      if (rule.path("everyoneInScope").asBoolean(false)) return true;
      for (UUID p : BlueprintCodec.uuids(rule.path("positions"))) if (myPositions.contains(p)) return true;
      for (UUID u : BlueprintCodec.uuids(rule.path("units"))) if (myUnitsAndAbove.contains(u)) return true;
      return false;
    }

    boolean canView(Blueprint bp) {
      return effective.coversUnit(Permissions.BLUEPRINT_VIEW, snapshot, bp.ownerUnitId())
          || (bp.company() && effective.holds(Permissions.BLUEPRINT_COMPANY_DESIGN))
          || canEdit(bp) || canStart(bp);
    }
  }

  private Rights rights(OrgGuard.Ctx ctx) {
    OrgSnapshot snapshot = access.snapshot(ctx.workspaceId());
    return new Rights(ctx, snapshot, access.effective(snapshot, ctx.workspaceId(), ctx.userId()));
  }

  /** What the caller may do with one blueprint; used by repeats. A blueprint they cannot see is not found. */
  record Standing(OrgGuard.Ctx ctx, Blueprint blueprint, boolean canEdit, boolean canStart) {}

  Standing standing(Access who, UUID id) {
    var ctx = guard.enabled(who);
    Rights rights = rights(ctx);
    Blueprint bp = visible(ctx.workspaceId(), id, rights);
    return new Standing(ctx, bp, rights.canEdit(bp), rights.canStart(bp));
  }

  private Blueprint visible(UUID ws, UUID id, Rights rights) {
    return store.blueprint(ws, id).filter(rights::canView).orElseThrow(() -> new NotFoundException("Blueprint", id));
  }

  private Blueprint editable(UUID ws, UUID id, Rights rights) {
    Blueprint bp = visible(ws, id, rights);
    if (!rights.canEdit(bp)) {
      throw new PermissionDeniedException(bp.company() ? Permissions.BLUEPRINT_COMPANY_DESIGN : Permissions.BLUEPRINT_DESIGN, "org");
    }
    if (bp.archived()) throw new ConflictException("This blueprint is archived.");
    return bp;
  }

  // ── Checking ──────────────────────────────────────────────────────────────

  BlueprintCheck.Report report(UUID ws, Blueprint bp, JsonNode graph, JsonNode startForm, JsonNode handBack) {
    BlueprintGraph parsed = BlueprintCodec.graph(graph);
    List<Field> start = BlueprintCodec.fields(startForm);
    List<Field> back = BlueprintCodec.fields(handBack);
    Set<UUID> units = new HashSet<>();
    for (Unit u : org.units(ws)) if (u.active()) units.add(u.id());
    Set<UUID> seats = new HashSet<>();
    for (Seat s : org.seats(ws)) seats.add(s.id());
    Set<UUID> positions = new HashSet<>();
    for (Position p : org.positions(ws)) positions.add(p.id());
    Map<UUID, BlueprintCheck.TeamBlueprint> teams = new HashMap<>();
    Map<UUID, Version> currents = new HashMap<>();
    for (Version v : store.currentVersions(ws)) currents.put(v.blueprintId(), v);
    for (Blueprint other : store.blueprints(ws)) {
      Version v = currents.get(other.id());
      Set<String> keys = new LinkedHashSet<>();
      if (v != null) for (Field f : BlueprintCodec.fields(v.handBack())) if (f.key() != null) keys.add(f.key());
      teams.put(other.id(), new BlueprintCheck.TeamBlueprint(other.id(), other.name(),
          "published".equals(other.status()) && v != null, "team".equals(other.kind()), keys));
    }
    var base = checker.check(new BlueprintCheck.Definition(bp.name(), bp.kind(), parsed, start, back),
        new BlueprintCheck.Context(units, seats, positions, teams, bp.id()));
    if (!"team".equals(bp.kind())) return base;
    List<BlueprintCheck.Problem> extra = contractProblems(ws, bp, parsed, start, back);
    if (extra.isEmpty()) return base;
    List<BlueprintCheck.Problem> all = new ArrayList<>(base.problems());
    all.addAll(extra);
    return new BlueprintCheck.Report(all);
  }

  /**
   * A team blueprint must keep handing back what its parents' stages promise (spec 2.7): checked against each
   * parent's current version and every older version that still has an open job which has not reached the stage.
   */
  private List<BlueprintCheck.Problem> contractProblems(UUID ws, Blueprint team, BlueprintGraph graph, List<Field> start, List<Field> back) {
    Set<String> produced = new HashSet<>();
    for (Field f : start) produced.add(f.key());
    for (BlueprintGraph.Node n : graph.nodes()) {
      if (n.kind() == NodeKind.STAGE) for (Field f : BlueprintCodec.stage(n).returns()) produced.add(f.key());
    }
    Set<String> returned = new HashSet<>();
    for (Field f : back) if (produced.contains(f.key())) returned.add(f.key());
    Map<String, List<Integer>> versions = new LinkedHashMap<>();
    Map<String, String[]> labels = new LinkedHashMap<>();
    for (Blueprint parent : store.blueprints(ws)) {
      if (parent.id().equals(team.id()) || parent.archived()) continue;
      List<Version> published = new ArrayList<>(store.versions(ws, parent.id()).stream().filter(Version::published).toList());
      published.sort((a, b) -> Integer.compare(b.version(), a.version()));
      for (Version v : published) {
        boolean current = parent.currentVersion() != null && parent.currentVersion() == v.version();
        for (BlueprintGraph.Node n : BlueprintCodec.graph(v.graph()).nodes()) {
          if (n.kind() != NodeKind.STAGE) continue;
          var spec = BlueprintCodec.stage(n);
          if (!team.id().equals(spec.teamBlueprintId())) continue;
          if (!current && !jobs.hasOpenJobNotReached(ws, parent.id(), v.version(), n.id())) continue;
          for (Field f : spec.returns()) {
            if (!f.required() || returned.contains(f.key())) continue;
            String id = parent.id() + "|" + n.id() + "|" + f.key();
            versions.computeIfAbsent(id, k -> new ArrayList<>()).add(v.version());
            labels.put(id, new String[] {f.key(), f.label() == null || f.label().isBlank() ? f.key() : f.label(), parent.name(), n.name()});
          }
        }
      }
    }
    List<BlueprintCheck.Problem> out = new ArrayList<>();
    versions.forEach((id, vs) -> {
      String[] l = labels.get(id);
      List<String> names = new ArrayList<>();
      for (int v : vs) names.add(l[2] + " v" + v);
      out.add(new BlueprintCheck.Problem(BlueprintCheck.Severity.ERROR, "team_contract", null, l[0], List.of(),
          l[1] + " is promised to " + l[2] + " (stage " + l[3] + ") but no path in this draft returns it. Affected: "
              + String.join(", ", names) + "."));
    });
    return out;
  }

  // ── Helpers ───────────────────────────────────────────────────────────────

  private Summary summary(UUID ws, Blueprint bp, Rights rights) {
    Unit unit = org.unit(ws, bp.ownerUnitId()).orElse(null);
    boolean hasDraft = rights.canEdit(bp) && store.draft(ws, bp.id()).isPresent();
    return new Summary(bp.id(), bp.name(), bp.description(), bp.kind(), bp.status(), bp.currentVersion(),
        bp.ownerUnitId(), unit == null ? null : unit.name(), bp.numberPrefix(), bp.allowConfidential(), hasDraft,
        rights.canEdit(bp) && !bp.archived(), rights.canPublish(bp) && !bp.archived(), rights.canStart(bp), bp.updatedAt());
  }

  private static VersionView view(Version v) {
    return v == null ? null : new VersionView(v.version(), v.graph(), v.startForm(), v.handBack(), v.defaults(),
        v.publishedAt(), v.publishedByName(), v.checkReport(), null);
  }

  private void checkNameFree(UUID ws, String name, UUID self) {
    boolean taken = store.blueprints(ws).stream().anyMatch(b -> !b.archived() && b.name().equalsIgnoreCase(name)
        && !b.id().equals(self));
    if (taken) throw new ConflictException("There is already a blueprint called " + name + ".");
  }

  private static String prefix(String raw, String fallback) {
    String p = raw == null || raw.isBlank() ? fallback : raw.trim();
    if (!PREFIX.matcher(p).matches()) {
      throw new ValidationException("The job number prefix is 2 to 8 capital letters or digits, starting with a letter.");
    }
    return p;
  }

  private static JsonNode emptyStartRule() {
    ObjectNode r = Json.obj();
    r.putArray("positions");
    r.putArray("units");
    r.put("everyoneInScope", false);
    return r;
  }

  /** Who may start the blueprint: positions and units that exist, or everyone. */
  private JsonNode checkStartRule(UUID ws, JsonNode rule) {
    if (!rule.isObject()) throw new ValidationException("'startRule' must be an object.");
    ObjectNode out = emptyStartRule().deepCopy();
    for (UUID p : BlueprintCodec.uuids(rule.path("positions"))) {
      if (org.position(ws, p).filter(Position::active).isEmpty()) throw new ValidationException("A position in the start rule does not exist.");
      out.withArray("positions").add(p.toString());
    }
    for (UUID u : BlueprintCodec.uuids(rule.path("units"))) {
      if (org.unit(ws, u).filter(Unit::active).isEmpty()) throw new ValidationException("A unit in the start rule does not exist.");
      out.withArray("units").add(u.toString());
    }
    out.put("everyoneInScope", rule.path("everyoneInScope").asBoolean(false));
    return out;
  }

  private static JsonNode pick(JsonNode given, JsonNode current, JsonNode fallback) {
    if (given != null && !given.isNull()) return given;
    return current != null ? current : fallback;
  }
}
