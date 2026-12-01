package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.BlueprintGraph;
import com.jizza.engine.api.blueprint.BlueprintStore;
import com.jizza.engine.api.blueprint.BlueprintStore.Blueprint;
import com.jizza.engine.api.blueprint.BlueprintStore.Version;
import com.jizza.engine.api.blueprint.JobStore;
import com.jizza.engine.api.blueprint.JobStore.InsightRun;
import com.jizza.engine.api.blueprint.JobStore.PanelRun;
import com.jizza.engine.api.blueprint.WorkCalendar;
import com.jizza.engine.api.blueprint.WorkingClock;
import com.jizza.engine.api.error.PermissionDeniedException;
import com.jizza.platform.usecase.organization.OrgGrants.Effective;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The data behind the metro map and "Where work waits" (spec 5.11, 7.4). Both read the job tables through
 * {@link JobVisibilitySql}, so what a person is not allowed to see never leaves the database: a confidential
 * job is counted only for the people on it, in every dot, count and median. Nothing here is per named
 * person except the holder shown on a dot the person may already open, and no model is asked anything.
 */
@Service
public class OrgPanelUseCase {

  static final int PANEL_LIMIT = 2000;
  static final int INSIGHT_LIMIT = 20_000;
  static final int WINDOW_DAYS = 30;

  /** A step where a person works or decides, and the steps a job can go to next from it. */
  public record Station(String id, String label, String kind, List<String> next, boolean older) {}

  /** A job waiting at a station. {@code clock} is on_track, due_soon, past_due or none. */
  public record Dot(UUID jobId, String number, String title, String priority, boolean confidential, UUID runId,
                    String stationId, String status, String holder, boolean queued, boolean actingFor, boolean sentBack,
                    int attempt, Instant enteredAt, Instant dueAt, String clock) {}

  public record Line(UUID blueprintId, String name, String kind, Integer version, List<Station> stations, List<Dot> jobs) {}

  public record Panel(List<Line> lines, int openJobs, boolean truncated, Instant at) {}

  public record Wait(UUID blueprintId, String blueprint, String stageId, String stage, int open, Long medianWorkingMinutes,
                     int finished, int pastDue, int sentBack) {}

  public record Insights(List<Wait> rows, int windowDays, boolean truncated, Instant at) {}

  private final OrgGuard guard;
  private final OrgAccess access;
  private final JobStore jobs;
  private final BlueprintStore blueprints;
  private final BlueprintUseCase blueprintUseCase;
  private final OrgClockService clocks;

  public OrgPanelUseCase(OrgGuard guard, OrgAccess access, JobStore jobs, BlueprintStore blueprints,
                         BlueprintUseCase blueprintUseCase, OrgClockService clocks) {
    this.guard = guard;
    this.access = access;
    this.jobs = jobs;
    this.blueprints = blueprints;
    this.blueprintUseCase = blueprintUseCase;
    this.clocks = clocks;
  }

  // ── The map ───────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public Panel panel(Access who) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    var visible = access.visibleJobs(who, "j");
    List<PanelRun> runs = jobs.openStageRuns(ws, visible.sql(), visible.params(), PANEL_LIMIT);
    Instant now = clocks.now();
    var points = clocks.points(ws);

    Map<UUID, Blueprint> all = new LinkedHashMap<>();
    for (Blueprint b : blueprints.blueprints(ws)) all.put(b.id(), b);
    Set<UUID> shown = new LinkedHashSet<>();
    for (var s : blueprintUseCase.list(who, false)) if ("published".equals(s.status())) shown.add(s.id());
    for (PanelRun r : runs) shown.add(r.blueprintId());

    Map<UUID, List<PanelRun>> byBlueprint = new HashMap<>();
    Set<UUID> openJobs = new HashSet<>();
    for (PanelRun r : runs) {
      byBlueprint.computeIfAbsent(r.blueprintId(), k -> new ArrayList<>()).add(r);
      openJobs.add(r.jobId());
    }

    List<Line> lines = new ArrayList<>();
    for (UUID id : shown) {
      Blueprint bp = all.get(id);
      if (bp == null || (bp.archived() && !byBlueprint.containsKey(id))) continue;
      List<Station> stations = bp.currentVersion() == null ? new ArrayList<>() : stationsOf(ws, bp);
      Set<String> known = new HashSet<>();
      for (Station s : stations) known.add(s.id());
      List<Dot> dots = new ArrayList<>();
      for (PanelRun r : byBlueprint.getOrDefault(id, List.of())) {
        if (!known.contains(r.nodeId())) {
          known.add(r.nodeId());
          stations.add(new Station(r.nodeId(), r.nodeLabel(), r.nodeKind(), List.of(), true));
        }
        dots.add(new Dot(r.jobId(), r.number(), r.title(), r.priority(), r.confidential(), r.runId(), r.nodeId(), r.status(),
            r.assigneeName(), "queued".equals(r.status()), r.actingFor(), r.attempt() > 1, r.attempt(), r.enteredAt(), r.dueAt(),
            clockState(r, now, points)));
      }
      lines.add(new Line(id, bp.name(), bp.kind(), bp.currentVersion(), stations, dots));
    }
    lines.sort(Comparator.comparing((Line l) -> l.jobs().isEmpty()).thenComparing(Line::name, String.CASE_INSENSITIVE_ORDER));
    return new Panel(lines, openJobs.size(), runs.size() >= PANEL_LIMIT, now);
  }

  /** The reminder point is a share of the time from entering to due: before it on track, from it due soon, from the past-due point late. */
  static String clockState(PanelRun r, Instant now, WorkingClock.Points p) {
    if (r.dueAt() == null) return "none";
    long span = Duration.between(r.enteredAt(), r.dueAt()).toMillis();
    double share = span > 0 ? (double) Duration.between(r.enteredAt(), now).toMillis() / span * 100 : (now.isBefore(r.dueAt()) ? 0 : 100);
    return share >= p.pastDue() ? "past_due" : share >= p.reminder() ? "due_soon" : "on_track";
  }

  /**
   * The stages and gates of a blueprint's current version in route order. The steps that are not a place a person
   * works (Start, Side by side, Wait for all, Choose path, Notify) are passed through, so a station's {@code next}
   * names the stations a job can reach from it.
   */
  List<Station> stationsOf(UUID ws, Blueprint bp) {
    Version v = blueprints.version(ws, bp.id(), bp.currentVersion()).orElse(null);
    if (v == null) return new ArrayList<>();
    return stationsOf(BlueprintCodec.graph(v.graph()));
  }

  static List<Station> stationsOf(BlueprintGraph graph) {
    Map<String, BlueprintGraph.Node> nodes = graph.byId();
    List<String> order = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    Deque<String> queue = new ArrayDeque<>();
    BlueprintGraph.Node start = graph.start();
    if (start != null) queue.add(start.id());
    while (!queue.isEmpty()) {
      String id = queue.poll();
      if (!seen.add(id)) continue;
      order.add(id);
      for (var e : graph.out(id)) queue.add(e.to());
    }
    for (String id : nodes.keySet()) if (seen.add(id)) order.add(id);

    List<Station> out = new ArrayList<>();
    for (String id : order) {
      BlueprintGraph.Node n = nodes.get(id);
      if (n == null || !n.kind().human()) continue;
      out.add(new Station(n.id(), n.name(), n.kind().json(), nextStations(graph, nodes, id), false));
    }
    return out;
  }

  private static List<String> nextStations(BlueprintGraph graph, Map<String, BlueprintGraph.Node> nodes, String from) {
    List<String> next = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    Deque<String> queue = new ArrayDeque<>();
    for (var e : graph.out(from)) queue.add(e.to());
    while (!queue.isEmpty()) {
      String id = queue.poll();
      if (!seen.add(id)) continue;
      var n = nodes.get(id);
      if (n == null) continue;
      if (n.kind().human()) {
        if (!id.equals(from) && !next.contains(id)) next.add(id);
        continue;
      }
      for (var e : graph.out(id)) queue.add(e.to());
    }
    return next;
  }

  // ── Where work waits ──────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public Insights insights(Access who) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    OrgSnapshot snapshot = access.snapshot(ws);
    Effective effective = access.effective(snapshot, ws, ctx.userId());
    if (!effective.holds(Permissions.ORG_INSIGHTS_VIEW)) throw new PermissionDeniedException(Permissions.ORG_INSIGHTS_VIEW, "org");
    var scope = JobVisibilitySql.scope(snapshot, effective, ws, Permissions.ORG_INSIGHTS_VIEW);
    var predicate = JobVisibilitySql.insights(scope, "r", "j");
    Instant now = clocks.now();
    Instant since = now.minus(WINDOW_DAYS, ChronoUnit.DAYS);
    List<InsightRun> runs = jobs.insightRuns(ws, predicate.sql(), predicate.params(), since, INSIGHT_LIMIT);
    return new Insights(summarize(runs, names(ws), clocks.calendar(ws), now, since), WINDOW_DAYS, runs.size() >= INSIGHT_LIMIT, now);
  }

  private Map<UUID, String> names(UUID ws) {
    Map<UUID, String> out = new HashMap<>();
    for (Blueprint b : blueprints.blueprints(ws)) out.put(b.id(), b.name());
    return out;
  }

  /**
   * The table: per blueprint stage, how many are open, the median working time of those finished in the window,
   * how many ran past their due time, how many were sent back. Times are working time by the account's calendar.
   */
  static List<Wait> summarize(List<InsightRun> runs, Map<UUID, String> blueprintNames, WorkCalendar calendar, Instant now, Instant since) {
    record Key(UUID blueprint, String node) {}
    Map<Key, List<InsightRun>> groups = new LinkedHashMap<>();
    for (InsightRun r : runs) groups.computeIfAbsent(new Key(r.blueprintId(), r.nodeId()), k -> new ArrayList<>()).add(r);
    List<Wait> out = new ArrayList<>();
    for (var g : groups.entrySet()) {
      int open = 0;
      int pastDue = 0;
      int sentBack = 0;
      List<Long> minutes = new ArrayList<>();
      String label = null;
      for (InsightRun r : g.getValue()) {
        label = r.nodeLabel();
        boolean isOpen = r.doneAt() == null && !"sent_back".equals(r.status());
        if (isOpen) open++;
        if ("sent_back".equals(r.status()) && !r.enteredAt().isBefore(since)) sentBack++;
        if (r.dueAt() != null) {
          Instant end = r.doneAt() != null ? r.doneAt() : now;
          if (end.isAfter(r.dueAt())) pastDue++;
        }
        if ("done".equals(r.status()) && r.doneAt() != null && !r.doneAt().isBefore(since)) {
          minutes.add(WorkingClock.elapsedWorking(r.enteredAt(), r.doneAt(), calendar).toMinutes());
        }
      }
      out.add(new Wait(g.getKey().blueprint(), blueprintNames.getOrDefault(g.getKey().blueprint(), "Blueprint"), g.getKey().node(),
          label, open, median(minutes), minutes.size(), pastDue, sentBack));
    }
    out.sort(Comparator.comparingInt((Wait w) -> -w.open()).thenComparingInt(w -> -w.pastDue())
        .thenComparing(Wait::blueprint, String.CASE_INSENSITIVE_ORDER).thenComparing(Wait::stage, String.CASE_INSENSITIVE_ORDER));
    return out;
  }

  static Long median(List<Long> values) {
    if (values.isEmpty()) return null;
    List<Long> sorted = new ArrayList<>(values);
    sorted.sort(Long::compare);
    int n = sorted.size();
    return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2;
  }
}
