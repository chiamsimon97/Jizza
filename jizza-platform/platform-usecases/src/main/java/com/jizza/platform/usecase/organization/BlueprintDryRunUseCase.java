package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.blueprint.Assigner;
import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.BlueprintGraph;
import com.jizza.engine.api.blueprint.BlueprintStore;
import com.jizza.engine.api.blueprint.BlueprintStore.Blueprint;
import com.jizza.engine.api.blueprint.BlueprintStore.Version;
import com.jizza.engine.api.blueprint.Field;
import com.jizza.engine.api.blueprint.JobEngine;
import com.jizza.engine.api.blueprint.JobStore;
import com.jizza.engine.api.blueprint.NodeKind;
import com.jizza.engine.api.blueprint.Target;
import com.jizza.engine.api.blueprint.WorkCalendar;
import com.jizza.engine.api.blueprint.WorkingClock;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.PermissionDeniedException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.organization.OrgRecords.Profile;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dry run and the health check (spec 5.2, 5.10). A dry run moves a pretend job along a blueprint in memory,
 * with the real assignment rules and clocks evaluated against today's seats. It sends nothing, writes nothing
 * and never advances round robin; it is a read-only transaction. The health check warns of what would go
 * wrong at run time and never blocks publishing.
 */
@Service
public class BlueprintDryRunUseCase {

  private static final int MAX_STEPS = 200;
  private static final int MAX_DEPTH = 3;

  private final BlueprintUseCase blueprints;
  private final BlueprintStore store;
  private final OrgStore org;
  private final OrgAccess access;
  private final JobEngine engine;
  private final Assigner assigner;
  private final OrgAssignerSnapshots snapshots;
  private final OrgClockService clocks;
  private final OrgGuard guard;
  private final JobStore jobs;

  public BlueprintDryRunUseCase(BlueprintUseCase blueprints, BlueprintStore store, OrgStore org, OrgAccess access, JobEngine engine,
                                Assigner assigner, OrgAssignerSnapshots snapshots, OrgClockService clocks, OrgGuard guard, JobStore jobs) {
    this.jobs = jobs;
    this.blueprints = blueprints;
    this.store = store;
    this.org = org;
    this.access = access;
    this.engine = engine;
    this.assigner = assigner;
    this.snapshots = snapshots;
    this.clocks = clocks;
    this.guard = guard;
  }

  // ── Views ─────────────────────────────────────────────────────────────────

  /** One step of the pretend job: who gets it and why, whether its needs are met, and its clock. */
  public record Step(String nodeId, String name, String kind, int attempt, String assignee, String assigneeKind, String unit,
                     String badge, String why, List<String> needsMet, List<String> needsMissing, Double workingHours,
                     String teamBlueprint, List<Step> childSteps, List<String> returns, String note) {}

  public record Coverage(String key, String label, boolean required, boolean covered, String by) {}

  public record Result(String blueprint, String version, List<Step> steps, List<Coverage> coverage, Double estimateWorkingDays,
                       List<String> estimatePath, List<String> notes, boolean complete) {}

  public record Request(String version, String priority, JsonNode startValues, JsonNode returns) {}

  public record Warning(String code, String stage, String message) {}

  // ── Dry run ───────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public Result dryRun(Access who, UUID id, Request in) {
    var detail = blueprints.get(who, id);
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    boolean useDraft = in == null || in.version() == null || "draft".equals(in.version()) ? detail.draft() != null : false;
    var view = useDraft ? detail.draft() : detail.published();
    if (view == null) view = detail.draft() != null ? detail.draft() : detail.published();
    if (view == null) throw new ConflictException("There is nothing to run yet: draw the route first.");
    String priority = in == null || in.priority() == null || in.priority().isBlank() ? "normal" : in.priority().toLowerCase(java.util.Locale.ROOT);
    if (!Set.of("low", "normal", "high", "urgent").contains(priority)) throw new ValidationException("Priority is low, normal, high or urgent.");
    ObjectNode overrides = in != null && in.returns() != null && in.returns().isObject() ? (ObjectNode) in.returns() : Json.obj();
    var mine = access.snapshot(ws).seatsHeldBy(ctx.userId());
    return play(ws, detail.summary().id(), detail.summary().name(), useDraft ? "draft" : "v" + detail.summary().currentVersion(), view,
        priority, in == null ? null : in.startValues(), overrides, ctx.userId(), mine.isEmpty() ? null : mine.get(0).id());
  }

  /** One pretend job along a version, as the given poster. Writes nothing. */
  private Result play(UUID ws, UUID bpId, String name, String versionLabel, BlueprintUseCase.VersionView view, String priority,
                      JsonNode startValues, ObjectNode overrides, UUID poster, UUID posterSeat) {
    BlueprintGraph graph = BlueprintCodec.graph(view.graph());
    List<Field> startForm = BlueprintCodec.fields(view.startForm());
    ObjectNode values = samples(ws, startForm);
    if (startValues != null && startValues.isObject()) values.setAll((ObjectNode) startValues);
    Sim sim = new Sim(ws, poster, priority, overrides);
    sim.poster = poster;
    sim.posterSeat = posterSeat;
    List<Step> steps = new ArrayList<>();
    ObjectNode record = values.deepCopy();
    Map<String, String> producedBy = new LinkedHashMap<>();
    boolean complete = simulate(sim, bpId, graph, startForm, values, record, steps, producedBy, 0);
    List<Coverage> coverage = new ArrayList<>();
    for (Field f : BlueprintCodec.fields(view.handBack())) {
      boolean covered = record.hasNonNull(f.key());
      coverage.add(new Coverage(f.key(), f.label(), f.required(), covered, producedBy.getOrDefault(f.key(), covered ? "the start form" : null)));
    }
    var estimate = clocks.routeEstimate(ws, graph, priority);
    return new Result(name, versionLabel, steps, coverage,
        WorkingClock.workingDays(estimate.length(), clocks.calendar(ws)), estimate.path(), sim.notes, complete);
  }

  private final class Sim {
    final UUID ws;
    final UUID user;
    final String priority;
    final ObjectNode overrides;
    final List<String> notes = new ArrayList<>();
    UUID poster;
    UUID posterSeat;
    final WorkCalendar calendar;
    final LocalDate today;

    Sim(UUID ws, UUID user, String priority, ObjectNode overrides) {
      this.ws = ws;
      this.user = user;
      this.priority = priority;
      this.overrides = overrides;
      this.calendar = clocks.calendar(ws);
      this.today = clocks.today(ws);
    }
  }

  private boolean simulate(Sim sim, UUID blueprintId, BlueprintGraph graph, List<Field> startForm, ObjectNode values, ObjectNode record,
                           List<Step> steps, Map<String, String> producedBy, int depth) {
    JobEngine.Tokens tokens = JobEngine.Tokens.empty();
    Map<String, Integer> attempts = new HashMap<>();
    JobEngine.Advance first = engine.begin(new JobEngine.Input(graph, startForm, values, record, sim.priority, tokens, attempts));
    tokens = first.tokens();
    Deque<JobEngine.Effect> work = new ArrayDeque<>(first.effects());
    int guardCount = 0;
    boolean complete = false;
    while (!work.isEmpty()) {
      if (++guardCount > MAX_STEPS) {
        sim.notes.add("The route did not settle within " + MAX_STEPS + " steps; it may loop.");
        break;
      }
      JobEngine.Effect e = work.poll();
      if (e instanceof JobEngine.Enter enter) {
        BlueprintGraph.Node node = graph.byId().get(enter.nodeId());
        attempts.merge(node.id(), 1, Integer::sum);
        BlueprintCodec.StageSpec spec = BlueprintCodec.stage(node);
        boolean gate = node.kind() == NodeKind.GATE;
        Assigner.Assignment a = assign(sim, blueprintId, node, spec, gate, values, record);
        List<String> met = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String need : spec.needs()) (record.hasNonNull(need) ? met : missing).add(need);
        Double hours = WorkingClock.Clock.parse(node.config().path("clock")).filter(c -> c.kind() != WorkingClock.Kind.BY_DATE)
            .map(c -> c.length(sim.priority, sim.calendar).getSeconds() / 3600.0).orElse(null);
        List<Step> childSteps = null;
        String team = null;
        ObjectNode returned = Json.obj();
        if (gate) {
          JsonNode decided = sim.overrides.get(node.id() + "_decision");
          returned.put(node.id() + "_decision", decided == null ? "approved" : decided.asText());
        } else if (spec.teamBlueprintId() != null && depth < MAX_DEPTH) {
          Blueprint tb = store.blueprint(sim.ws, spec.teamBlueprintId()).orElse(null);
          Version tv = tb == null || tb.currentVersion() == null ? null : store.version(sim.ws, tb.id(), tb.currentVersion()).orElse(null);
          if (tv != null) {
            team = tb.name();
            List<Field> childStart = BlueprintCodec.fields(tv.startForm());
            ObjectNode childValues = samples(sim.ws, childStart);
            for (Field f : childStart) if (record.hasNonNull(f.key())) childValues.set(f.key(), record.get(f.key()));
            ObjectNode childRecord = childValues.deepCopy();
            childSteps = new ArrayList<>();
            simulate(sim, tb.id(), BlueprintCodec.graph(tv.graph()), childStart, childValues, childRecord, childSteps, new LinkedHashMap<>(), depth + 1);
            for (Field f : spec.returns()) {
              returned.set(f.key(), childRecord.hasNonNull(f.key()) ? childRecord.get(f.key()) : sample(sim.ws, f));
            }
          }
        }
        if (returned.isEmpty() && !gate) for (Field f : spec.returns()) returned.set(f.key(), overridden(sim, f));
        for (var it = returned.fieldNames(); it.hasNext(); ) producedBy.put(it.next(), node.name());
        record.setAll(returned);
        steps.add(new Step(node.id(), node.name(), gate ? "gate" : "stage", attempts.get(node.id()), a.userName() != null ? a.userName()
            : a.kind() == Assigner.Kind.QUEUE ? "the queue" : "nobody", a.kind() == Assigner.Kind.PERSON ? "person" : a.kind() == Assigner.Kind.QUEUE ? "queue" : "none",
            a.unitId() == null ? null : unitName(sim.ws, a.unitId()), a.badge(), a.explanation(), met, missing, hours, team, childSteps,
            new ArrayList<>(keys(returned)), missing.isEmpty() ? null : "Needs " + String.join(", ", missing) + " but no earlier step returns it."));
        JobEngine.Advance next = engine.finished(new JobEngine.Input(graph, startForm, values, record, sim.priority, tokens, attempts), node.id());
        tokens = next.tokens();
        List<JobEngine.Effect> more = new ArrayList<>(next.effects());
        for (int i = more.size() - 1; i >= 0; i--) work.addFirst(more.get(i));
      } else if (e instanceof JobEngine.Notify n) {
        BlueprintGraph.Node node = graph.byId().get(n.nodeId());
        steps.add(new Step(node.id(), node.name(), "notify", 1, null, "none", null, null, "Tells the people it names and moves on.",
            List.of(), List.of(), null, null, null, List.of(), null));
      } else if (e instanceof JobEngine.Chose c) {
        sim.notes.add("'" + graph.byId().get(c.nodeId()).name() + "' takes the path '" + c.branch() + "'" + (c.note() == null || c.note().isBlank() ? "" : " (" + c.note() + ")"));
      } else if (e instanceof JobEngine.Complete) {
        complete = true;
      }
    }
    return complete;
  }

  private static List<String> keys(ObjectNode o) {
    List<String> out = new ArrayList<>();
    o.fieldNames().forEachRemaining(out::add);
    return out;
  }

  private Assigner.Assignment assign(Sim sim, UUID blueprintId, BlueprintGraph.Node node, BlueprintCodec.StageSpec spec, boolean gate,
                                     ObjectNode values, ObjectNode record) {
    Set<UUID> subjects = new HashSet<>();
    var request = new Assigner.Request(spec, gate, sim.poster, sim.posterSeat, subjects, Set.of(), values, record);
    return assigner.assign(snapshots.build(sim.ws, blueprintId, node.id(), sim.today), request);
  }

  private String unitName(UUID ws, UUID unitId) {
    return org.unit(ws, unitId).map(Unit::name).orElse(null);
  }

  private JsonNode overridden(Sim sim, Field f) {
    return sim.overrides.has(f.key()) ? sim.overrides.get(f.key()) : sample(sim.ws, f);
  }

  private ObjectNode samples(UUID ws, List<Field> fields) {
    ObjectNode out = Json.obj();
    for (Field f : fields) {
      JsonNode v = sample(ws, f);
      if (v != null && !v.isNull()) out.set(f.key(), v);
    }
    return out;
  }

  private JsonNode sample(UUID ws, Field f) {
    return switch (f.type()) {
      case TEXT, LONG_TEXT -> Json.toNode("Sample " + (f.label() == null || f.label().isBlank() ? f.key() : f.label()));
      case NUMBER -> Json.toNode(1);
      case MONEY -> Json.toNode(1000);
      case DATE -> Json.toNode(clocks.today(ws).toString());
      case LINK -> Json.toNode("https://example.com/sample");
      case CHOICE -> Json.toNode(f.choices().isEmpty() ? "sample" : f.choices().get(0));
      case PERSON -> Json.obj().put("name", "Sample Person").put("email", "sample@example.com");
      case UNIT -> org.units(ws).stream().filter(Unit::active).findFirst().map(u -> Json.toNode(u.id().toString())).orElse(null);
      case TEXT_LIST -> Json.toNode(List.of("Sample"));
      default -> null;
    };
  }

  // ── Replay ────────────────────────────────────────────────────────────────

  static final int REPLAY_JOBS = 30;

  public record ReplayStage(String stage, String who, Double hours) {}

  public record ReplayJob(UUID jobId, String number, String title, String priority, List<ReplayStage> actual, List<ReplayStage> replayed,
                          boolean differs, List<String> differences) {}

  public record ReplayResult(String blueprint, int jobs, int differing, List<ReplayJob> items, List<String> notes) {}

  /**
   * Runs the draft over the start values of up to the last 30 finished jobs of the blueprint that the caller may see, and
   * sets who would have got each stage and the time its clocks allow beside what really happened. It is a read-only
   * transaction: it writes no row and sends nothing. A confidential job is replayed only for people on it.
   */
  @Transactional(readOnly = true)
  public ReplayResult replay(Access who, UUID id) {
    var detail = blueprints.get(who, id);
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    if (!detail.summary().canEdit()) throw new PermissionDeniedException(Permissions.BLUEPRINT_DESIGN, "org");
    var draft = detail.draft();
    if (draft == null) throw new ConflictException("There is no draft to replay. Change the blueprint first.");
    var visible = access.visibleJobs(who, "j");
    List<JobStore.Job> finished = jobs.list(ws, visible.sql(), visible.params(), new JobStore.Filter("done", id, false, ctx.userId(), null, 100, 0));
    WorkCalendar calendar = clocks.calendar(ws);
    List<ReplayJob> items = new ArrayList<>();
    int left = 0;
    for (JobStore.Job job : finished) {
      if (items.size() >= REPLAY_JOBS) break;
      if (job.confidential() && !onJob(ws, job, ctx.userId())) {
        left++;
        continue;
      }
      List<ReplayStage> actual = new ArrayList<>();
      for (JobStore.Run r : jobs.runs(ws, job.id())) {
        if (!"done".equals(r.status()) || r.doneAt() == null) continue;
        actual.add(new ReplayStage(r.nodeLabel(), r.assigneeName(), WorkingClock.elapsedWorking(r.enteredAt(), r.doneAt(), calendar).toMinutes() / 60.0));
      }
      List<ReplayStage> replayed = new ArrayList<>();
      try {
        Result r = play(ws, id, detail.summary().name(), "draft", draft, job.priority(), job.startValues(), Json.obj(), job.postedByUserId(), job.postedFromSeatId());
        for (Step step : r.steps()) {
          if (!"stage".equals(step.kind()) && !"gate".equals(step.kind())) continue;
          replayed.add(new ReplayStage(step.name(), step.assignee(), step.workingHours()));
        }
      } catch (RuntimeException e) {
        items.add(new ReplayJob(job.id(), job.numberText(), job.title(), job.priority(), actual, List.of(), true,
            List.of("This job could not be replayed on the draft.")));
        continue;
      }
      List<String> differences = differences(actual, replayed);
      items.add(new ReplayJob(job.id(), job.numberText(), job.title(), job.priority(), actual, replayed, !differences.isEmpty(), differences));
    }
    List<String> notes = new ArrayList<>();
    notes.add("The replay uses today's seats and the draft's route and clocks. It writes nothing and sends nothing.");
    if (left > 0) notes.add(left + " confidential " + (left == 1 ? "job was" : "jobs were") + " left out: they are replayed only for the people on them.");
    if (items.isEmpty()) notes.add("There are no finished jobs of this blueprint that you can see yet.");
    return new ReplayResult(detail.summary().name(), items.size(), (int) items.stream().filter(ReplayJob::differs).count(), items, notes);
  }

  private boolean onJob(UUID ws, JobStore.Job job, UUID user) {
    if (user.equals(job.postedByUserId())) return true;
    for (JobStore.Participant p : jobs.participants(ws, job.id())) if (user.equals(p.userId())) return true;
    for (JobStore.Run r : jobs.runs(ws, job.id())) if (user.equals(r.assigneeUserId())) return true;
    // Posted from a seat the person holds today: the same participant rule as JobVisibilitySql.participant.
    if (job.postedFromSeatId() != null) {
      Seat seat = access.snapshot(ws).seats().get(job.postedFromSeatId());
      if (seat != null && user.equals(seat.holderUserId())) return true;
    }
    return false;
  }

  static List<String> differences(List<ReplayStage> actual, List<ReplayStage> replayed) {
    List<String> out = new ArrayList<>();
    Map<String, ReplayStage> then = new LinkedHashMap<>();
    for (ReplayStage s : actual) then.putIfAbsent(s.stage(), s);
    Map<String, ReplayStage> now = new LinkedHashMap<>();
    for (ReplayStage s : replayed) now.putIfAbsent(s.stage(), s);
    for (var e : now.entrySet()) {
      ReplayStage before = then.get(e.getKey());
      if (before == null) out.add(e.getKey() + " would be added to the route.");
      else if (before.who() != null && e.getValue().who() != null && !before.who().equals(e.getValue().who())) {
        out.add(e.getKey() + ": " + before.who() + " then, " + e.getValue().who() + " now.");
      }
    }
    for (String stage : then.keySet()) if (!now.containsKey(stage)) out.add(stage + " would no longer be reached.");
    return out;
  }

  // ── Health check ──────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public List<Warning> health(Access who, UUID id) {
    var detail = blueprints.get(who, id);
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    var view = detail.draft() != null ? detail.draft() : detail.published();
    if (view == null) return List.of();
    BlueprintGraph graph = BlueprintCodec.graph(view.graph());
    OrgSnapshot snapshot = access.snapshot(ws);
    Map<UUID, Profile> profiles = new HashMap<>();
    for (Profile p : org.profiles(ws)) profiles.put(p.userId(), p);
    Set<UUID> startPositions = new HashSet<>(BlueprintCodec.uuids(detail.startRule().path("positions")));
    List<Warning> out = new ArrayList<>();
    WorkCalendar cal = clocks.calendar(ws);

    for (BlueprintGraph.Node n : graph.nodes()) {
      if (n.kind() != NodeKind.STAGE && n.kind() != NodeKind.GATE) continue;
      var spec = BlueprintCodec.stage(n);
      Target t = spec.target();
      if (t != null) {
        Seat seat = t.seatId() == null ? null : snapshot.seats().get(t.seatId());
        Unit unit = t.unitId() == null ? null : snapshot.units().get(t.unitId());
        if (seat != null && seat.holderUserId() == null) {
          out.add(new Warning("vacant_seat", n.name(), "'" + n.name() + "' goes to " + seat.title() + ", which has no one in it"
              + (seat.plannedHolderName() == null ? "." : " yet (planned: " + seat.plannedHolderName() + ").")));
        }
        if (unit != null) {
          Seat head = unit.headSeatId() == null ? null : snapshot.seats().get(unit.headSeatId());
          if (head == null || head.holderUserId() == null) {
            out.add(new Warning("vacant_seat", n.name(), "'" + n.name() + "' goes to " + unit.name() + ", whose head seat has no one in it."));
          }
          List<Seat> inUnit = snapshot.seats().values().stream().filter(s -> unit.id().equals(s.unitId()) && s.active()).toList();
          if (inUnit.size() == 1 && inUnit.get(0).holderUserId() != null) {
            Profile p = profiles.get(inUnit.get(0).holderUserId());
            if (p == null || p.standInUserId() == null) {
              out.add(new Warning("single_seat", n.name(), unit.name() + " has one seat and nobody stands in for it, so '" + n.name() + "' waits when that person is away."));
            }
          }
        }
        if (n.kind() == NodeKind.GATE) {
          Seat gateSeat = seat != null ? seat : unit != null && unit.headSeatId() != null ? snapshot.seats().get(unit.headSeatId()) : null;
          if (gateSeat != null && startPositions.contains(gateSeat.positionId())) {
            out.add(new Warning("gate_reaches_poster", n.name(), "'" + n.name() + "' can come to the person who posted the job, because the seat that decides it may also start the blueprint. "
                + "It then moves to the seat above."));
          }
        }
      }
      if (spec.teamBlueprintId() != null && spec.clock() != null) {
        var parentClock = WorkingClock.Clock.parse(spec.clock());
        Blueprint tb = store.blueprint(ws, spec.teamBlueprintId()).orElse(null);
        Version tv = tb == null || tb.currentVersion() == null ? null : store.version(ws, tb.id(), tb.currentVersion()).orElse(null);
        if (parentClock.isPresent() && tv != null && parentClock.get().kind() != WorkingClock.Kind.BY_DATE) {
          Duration team = WorkingClock.longestPath(BlueprintCodec.graph(tv.graph()), "normal", cal, Map.of()).length();
          Duration own = parentClock.get().length("normal", cal);
          if (team.compareTo(own) > 0) {
            out.add(new Warning("team_longer_than_stage", n.name(), tb.name() + " takes about " + hoursText(team) + " by its own clocks, longer than the " + hoursText(own)
                + " set for '" + n.name() + "'."));
          }
        }
      }
    }
    boolean everyone = detail.startRule().path("everyoneInScope").asBoolean(false);
    if (!everyone) {
      boolean anyone = false;
      for (Seat s : snapshot.seats().values()) if (s.holderUserId() != null && startPositions.contains(s.positionId())) anyone = true;
      if (!anyone) out.add(new Warning("nobody_may_start", null, "Nobody may start this blueprint yet: no seat with one of its start positions has someone in it."));
    }
    return out;
  }

  private static String hoursText(Duration d) {
    double hours = d.getSeconds() / 3600.0;
    return (hours == Math.rint(hours) ? String.valueOf((long) hours) : String.format(java.util.Locale.ROOT, "%.1f", hours)) + " working hours";
  }
}
