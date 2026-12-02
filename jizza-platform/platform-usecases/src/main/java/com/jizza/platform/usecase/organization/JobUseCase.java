package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.blueprint.Assigner;
import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.Rule;
import com.jizza.engine.api.blueprint.BlueprintGraph;
import com.jizza.engine.api.blueprint.BlueprintStore;
import com.jizza.engine.api.blueprint.BlueprintStore.Blueprint;
import com.jizza.engine.api.blueprint.BlueprintStore.Version;
import com.jizza.engine.api.blueprint.Field;
import com.jizza.engine.api.blueprint.FieldType;
import com.jizza.engine.api.blueprint.JobEngine;
import com.jizza.engine.api.blueprint.JobStore;
import com.jizza.engine.api.blueprint.JobStore.Job;
import com.jizza.engine.api.blueprint.JobStore.Run;
import com.jizza.engine.api.blueprint.NodeKind;
import com.jizza.engine.api.enums.NotificationKind;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.JizzaException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.PermissionDeniedException;
import com.jizza.engine.api.error.RateLimitedException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.notification.NotificationBus;
import com.jizza.engine.api.notification.NotificationContext;
import com.jizza.engine.api.organization.OrgRecords;
import com.jizza.engine.api.organization.OrgRecords.Profile;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import com.jizza.platform.usecase.organization.JobFacts.FieldFact;
import com.jizza.platform.usecase.organization.JobFacts.QueuedClaim;
import com.jizza.platform.usecase.organization.JobFacts.StageFact;
import com.jizza.platform.usecase.organization.OrgGrants.Effective;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Jobs (spec 2.6 to 2.8, 5.3, 5.4): posting a job on a published blueprint, every stage action, the
 * job page at the caller's view level, lists scoped by {@link OrgAccess} as SQL, and collaboration.
 *
 * <p>Every transition starts by locking the job row, so two people handing back side-by-side stages
 * at the same moment both succeed, one after the other; a repeated click on a stage already done
 * returns the current state. Routing, assignment and clocks are the pure functions of
 * {@link JobEngine} and {@link Assigner}; nothing here asks a model.
 */
@Service
public class JobUseCase {

  private static final Logger log = LoggerFactory.getLogger(JobUseCase.class);
  private static final int TITLE_MAX = 200;
  private static final int BRIEF_MAX = 10_000;
  private static final Set<String> PRIORITIES = Set.of("low", "normal", "high", "urgent");
  /** A team blueprint may open a team blueprint, down to this many levels of child jobs. */
  private static final int MAX_DEPTH = 4;
  private final ThreadLocal<Set<UUID>> opening = ThreadLocal.withInitial(HashSet::new);
  private static final Set<String> CLOSE_REASONS = Set.of("declined", "duplicate", "withdrawn", "other");

  // ── Views ─────────────────────────────────────────────────────────────────

  public record PostJob(UUID blueprintId, String title, String brief, String priority, LocalDate wantedBy,
                        Boolean confidential, JsonNode startValues, UUID fromSeatId) {}

  public record PersonRef(UUID userId, String name, UUID seatId) {}

  public record BlueprintRef(UUID id, String name, int version, String kind) {}

  public record StageView(UUID id, String nodeId, String label, String kind, int attempt, String status, UUID unitId,
                          String unitName, UUID seatId, UUID assigneeUserId, String assigneeName, String badge,
                          Instant enteredAt, Instant startedAt, Instant dueAt, Instant doneAt, boolean queued,
                          JsonNode returns, boolean returnsDraft, List<String> needs, List<Field> returnFields,
                          List<String> sendBackTo, List<String> actions, JobLink child, int childRework, String handoverNote) {}

  public record EventView(Instant at, String actorName, String kind, UUID stageRunId, JsonNode payload) {}

  public record CommentView(UUID id, String authorName, String body, Instant createdAt, UUID stageRunId) {}

  public record FileView(UUID id, String filename, String contentType, Long sizeBytes, String addedByName, Instant addedAt) {}

  public record HandBackField(String key, String label, FieldType type, boolean required, JsonNode value, String filledBy) {}

  public record JobLink(UUID id, String number, String title, String status) {}

  public record GateDecision(String stage, String decision, String comment, String by, Instant at) {}

  public record StageTime(String stage, int attempts, long seconds, List<String> doneBy) {}

  /** A one-paragraph draft, built from the job's own facts, shown only where agents may read; never stored. */
  public record DraftSummary(String text, boolean draft) {}

  /**
   * The hand-back report of a finished job (spec 5.14): each contract field with who filled it, gate
   * decisions, time per stage, how often it was reworked, and the files. Hidden fields stay out.
   */
  public record Report(List<HandBackField> fields, int filled, int total, List<GateDecision> gates, List<StageTime> stages,
                       long totalSeconds, int reworkCount, List<FileView> files, DraftSummary summary) {}

  public record ParticipantView(UUID userId, String name, String reason) {}

  /** The job page, at the caller's view level: Full, Progress or Brief (spec 2.5). */
  public record JobView(String level, UUID id, String number, String title, String brief, String priority,
                        LocalDate wantedBy, String status, boolean confidential, BlueprintRef blueprint, PersonRef poster,
                        Instant createdAt, Instant closedAt, int reworkCount, String closedReason, String closedNote,
                        boolean awaitingPoster, List<Field> startForm, JsonNode startValues, JsonNode record,
                        List<StageView> stages, List<HandBackField> handBack, List<EventView> events,
                        List<CommentView> comments, List<FileView> files, List<ParticipantView> participants,
                        List<JobLink> children, JobLink parent, List<String> jobActions, OrgClockService.Likely estimate,
                        Report report) {}

  public record JobSummary(UUID id, String number, String title, String status, String priority, boolean confidential,
                           UUID blueprintId, String blueprintName, String postedByName, LocalDate wantedBy,
                           Instant createdAt, int reworkCount, List<String> stations) {}

  public record JobPage(List<JobSummary> items, int limit, int offset) {}

  /** One open stage in My work. */
  public record WorkItem(UUID workspaceId, UUID runId, UUID jobId, String jobNumber, String jobTitle, String priority,
                         String stage, String status, boolean gate, Instant enteredAt, Instant dueAt, boolean queued,
                         String badge) {}

  public record WorkGroup(UUID workspaceId, String account, String initial, String seatTitle, List<WorkItem> assigned,
                          List<WorkItem> claimable) {}

  public record MyWork(int open, List<WorkGroup> groups) {}

  public record Update(String priority, LocalDate wantedBy, Cancel cancel) {}

  public record Cancel(String reason, String note, UUID duplicateOf) {}

  /** A queue entry. */
  public record QueueItem(UUID runId, UUID jobId, String jobNumber, String jobTitle, String stage, Instant enteredAt) {}

  // ── Collaborators ─────────────────────────────────────────────────────────

  private final OrgGuard guard;
  private final OrgAccess access;
  private final OrgStore org;
  private final BlueprintStore blueprints;
  private final JobStore store;
  private final JobEngine engine;
  private final Assigner assigner;
  private final WorkspaceDirectory directory;
  private final ObjectProvider<NotificationBus> notifications;
  private final int postsPerHour;
  private final OrgClockService clocks;
  private final OrgAssignerSnapshots snapshots;
  private final int actionsPerHour;
  private final JobTriggerStarter triggers;
  private final Map<String, Deque<Instant>> recent = new ConcurrentHashMap<>();

  public JobUseCase(OrgGuard guard, OrgAccess access, OrgStore org, BlueprintStore blueprints, JobStore store,
                    JobEngine engine, Assigner assigner, WorkspaceDirectory directory,
                    ObjectProvider<NotificationBus> notifications, OrgClockService clocks, OrgAssignerSnapshots snapshots, JobTriggerStarter triggers,
                    @Value("${jizza.org.limits.posts-per-hour:60}") int postsPerHour,
                    @Value("${jizza.org.limits.actions-per-hour:600}") int actionsPerHour) {
    this.guard = guard;
    this.access = access;
    this.org = org;
    this.blueprints = blueprints;
    this.store = store;
    this.engine = engine;
    this.assigner = assigner;
    this.directory = directory;
    this.notifications = notifications;
    this.clocks = clocks;
    this.snapshots = snapshots;
    this.triggers = triggers;
    this.postsPerHour = postsPerHour;
    this.actionsPerHour = actionsPerHour;
  }

  // ══════════════════════════════════════════════════════════════════════════
  // Posting and reading
  // ══════════════════════════════════════════════════════════════════════════

  @Transactional
  public JobView post(Access who, PostJob in) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    throttle("post", ctx, postsPerHour);
    Blueprint bp = in.blueprintId() == null ? null : blueprints.blueprint(ws, in.blueprintId()).orElse(null);
    OrgSnapshot snapshot = access.snapshot(ws);
    Effective effective = access.effective(snapshot, ws, ctx.userId());
    if (bp == null || !mayStart(ctx, snapshot, effective, bp)) throw new NotFoundException("Blueprint", in.blueprintId());
    Version version = blueprints.version(ws, bp.id(), bp.currentVersion()).orElseThrow();
    List<Field> startForm = BlueprintCodec.fields(version.startForm());

    String title = in.title() == null ? "" : in.title().trim();
    if (title.isEmpty() || title.length() > TITLE_MAX) throw new ValidationException("Give the job a title of up to " + TITLE_MAX + " characters.");
    String brief = in.brief() == null ? "" : in.brief().trim();
    if (brief.length() > BRIEF_MAX) throw new ValidationException("The brief is limited to " + BRIEF_MAX + " characters.");
    String priority = in.priority() == null ? "normal" : in.priority().toLowerCase(java.util.Locale.ROOT);
    if (!PRIORITIES.contains(priority)) throw new ValidationException("Priority is low, normal, high or urgent.");
    boolean confidential = Boolean.TRUE.equals(in.confidential());
    if (confidential && !bp.allowConfidential()) throw new ValidationException("This blueprint does not allow confidential jobs.");
    ObjectNode values = FieldValues.validate(startForm, in.startValues(), true);

    Seat from = postingSeat(ctx, snapshot, in.fromSeatId());
    Loaded l = openJob(ctx, bp, version, title, brief, priority, in.wantedBy(), confidential, values, ctx.userId(), ctx.actorName(),
        from == null ? null : from.id(), null, null);
    apply(l, engine.begin(l.input()), ctx);
    save(l);
    return view(who, ctx, l.job.id());
  }

  /** Inserts a job and its first events; the caller starts it. */
  private Loaded openJob(OrgGuard.Ctx ctx, Blueprint bp, Version version, String title, String brief, String priority, LocalDate wantedBy,
                         boolean confidential, ObjectNode values, UUID posterUserId, String posterName, UUID fromSeatId,
                         UUID parentJobId, UUID parentRunId) {
    UUID ws = ctx.workspaceId();
    String number = store.nextNumber(ws, bp.numberPrefix());
    ObjectNode tokens = (ObjectNode) JobEngine.Tokens.empty().toJson();
    Job job = store.insertJob(ws, number, bp.id(), version.version(), parentJobId, parentRunId, title, brief, priority, wantedBy,
        confidential, values, tokens, posterUserId, posterName, fromSeatId);
    if (posterUserId != null) store.addParticipant(ws, job.id(), posterUserId, "posted");
    ObjectNode payload = Json.obj().put("blueprint", bp.name()).put("version", version.version()).put("priority", priority);
    if (parentJobId != null) payload.put("parentJobId", parentJobId.toString());
    store.addEvent(ws, job.id(), posterUserId, posterName, "posted", null, payload);
    return new Loaded(ctx, job, bp, version);
  }

  @Transactional(readOnly = true)
  public JobPage list(Access who, String status, UUID blueprintId, boolean mine, String query, int limit, int offset) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    var visible = access.visibleJobs(who, "j");
    String st = status == null || status.isBlank() ? "open" : status;
    if (!Set.of("open", "done", "cancelled", "all").contains(st)) throw new ValidationException("Status is open, done, cancelled or all.");
    List<Job> jobs = store.list(ws, visible.sql(), visible.params(),
        new JobStore.Filter(st, blueprintId, mine, ctx.userId(), query, limit <= 0 ? 50 : limit, offset));
    Map<UUID, Blueprint> bps = new HashMap<>();
    for (Blueprint b : blueprints.blueprints(ws)) bps.put(b.id(), b);
    Map<UUID, List<Run>> runs = new HashMap<>();
    for (Run r : store.runsOf(ws, jobs.stream().map(Job::id).collect(java.util.stream.Collectors.toSet()))) {
      runs.computeIfAbsent(r.jobId(), k -> new ArrayList<>()).add(r);
    }
    List<JobSummary> items = new ArrayList<>();
    for (Job j : jobs) {
      List<String> stations = new ArrayList<>();
      for (Run r : runs.getOrDefault(j.id(), List.of())) {
        if (r.open()) stations.add(r.nodeLabel() + " · " + ("queued".equals(r.status()) ? "queue" : r.assigneeName() == null ? "—" : r.assigneeName()));
      }
      Blueprint b = bps.get(j.blueprintId());
      items.add(new JobSummary(j.id(), j.numberText(), j.title(), j.status(), j.priority(), j.confidential(), j.blueprintId(),
          b == null ? null : b.name(), j.postedByName(), j.wantedBy(), j.createdAt(), j.reworkCount(), stations));
    }
    return new JobPage(items, limit <= 0 ? 50 : limit, Math.max(offset, 0));
  }

  @Transactional
  public JobView get(Access who, UUID jobId) {
    var ctx = guard.enabled(who);
    return view(who, ctx, jobId);
  }

  // ══════════════════════════════════════════════════════════════════════════
  // Stage actions
  // ══════════════════════════════════════════════════════════════════════════

  @Transactional
  public JobView start(Access who, UUID jobId, UUID runId) {
    return act(who, jobId, runId, (l, run) -> {
      if (!run.open() && !"done".equals(run.status())) throw new ConflictException("This stage is no longer open.");
      if (!"waiting".equals(run.status()) && !"active".equals(run.status())) return false;
      requireAssignee(l, run);
      requireNoOpenChild(l, run);
      if ("waiting".equals(run.status())) {
        Run started = store.start(l.ws(), run.id());
        store.addEvent(l.ws(), l.job.id(), l.ctx.userId(), l.ctx.actorName(), "started", started.id(), Json.obj()
            .put("stage", run.nodeLabel()).put("attempt", run.attempt()));
      }
      return false;
    });
  }

  @Transactional
  public JobView claim(Access who, UUID jobId, UUID runId) {
    return act(who, jobId, runId, (l, run) -> {
      if (!"queued".equals(run.status())) {
        if (l.ctx.userId().equals(run.assigneeUserId())) return false;
        throw new ConflictException("Somebody else has already claimed this stage.");
      }
      OrgSnapshot snapshot = access.snapshot(l.ws());
      Seat seat = claimSeat(l, run, snapshot);
      if (seat == null) throw new PermissionDeniedException("stage_claim", "org");
      store.assign(l.ws(), run.id(), seat.id(), l.ctx.userId(), l.ctx.actorName(), null, "waiting");
      clocks.refresh(l.ws(), run.id());
      store.addParticipant(l.ws(), l.job.id(), l.ctx.userId(), "assigned");
      store.addEvent(l.ws(), l.job.id(), l.ctx.userId(), l.ctx.actorName(), "claimed", run.id(), Json.obj()
          .put("stage", run.nodeLabel()).put("attempt", run.attempt()).put("seat", seat.title()));
      triggers.assigned(l.ws(), l.job, run, l.ctx.userId());
      return false;
    });
  }

  @Transactional
  public JobView release(Access who, UUID jobId, UUID runId) {
    return act(who, jobId, runId, (l, run) -> {
      if ("queued".equals(run.status())) return false;
      requireAssignee(l, run);
      if (run.queue() == null || run.queue().isNull()) throw new ConflictException("Only a stage claimed from a queue can be released.");
      if (!"waiting".equals(run.status())) throw new ConflictException("A stage that has been started can't be released.");
      store.assign(l.ws(), run.id(), null, null, null, null, "queued");
      clocks.refresh(l.ws(), run.id());
      store.addEvent(l.ws(), l.job.id(), l.ctx.userId(), l.ctx.actorName(), "released", run.id(), Json.obj()
          .put("stage", run.nodeLabel()));
      return false;
    });
  }

  @Transactional
  public JobView saveDraft(Access who, UUID jobId, UUID runId, JsonNode returns) {
    return act(who, jobId, runId, (l, run) -> {
      if (!"waiting".equals(run.status()) && !"active".equals(run.status())) throw new ConflictException("This stage is no longer open.");
      requireAssignee(l, run);
      requireNoOpenChild(l, run);
      List<Field> fields = returnFields(l, run);
      ObjectNode cleaned = FieldValues.validate(fields, returns, false);
      store.saveReturns(l.ws(), run.id(), cleaned, true);
      store.addEvent(l.ws(), l.job.id(), l.ctx.userId(), l.ctx.actorName(), "draft_saved", run.id(), Json.obj()
          .put("stage", run.nodeLabel()).set("keys", Json.toNode(keys(cleaned))));
      return false;
    });
  }

  @Transactional
  public JobView handBack(Access who, UUID jobId, UUID runId, JsonNode returns) {
    return act(who, jobId, runId, (l, run) -> {
      if ("done".equals(run.status())) return false; // a repeated click changes nothing
      if (!"waiting".equals(run.status()) && !"active".equals(run.status())) throw new ConflictException("This stage is no longer open.");
      requireAssignee(l, run);
      requireNoOpenChild(l, run);
      if (run.gate()) throw new ValidationException("A gate is answered with approve or decline.");
      List<Field> fields = returnFields(l, run);
      // Whatever was saved as a draft counts, so a hand-back may add only what is still missing.
      ObjectNode merged = Json.obj();
      if (run.returns() != null && run.returns().isObject()) merged.setAll((ObjectNode) run.returns());
      ObjectNode given = FieldValues.validate(fields, returns, false);
      merged.setAll(given);
      ObjectNode cleaned = FieldValues.validate(fields, merged, true);
      Run done = store.finish(l.ws(), run.id(), "done", cleaned);
      ObjectNode record = l.record();
      record.setAll(cleaned);
      l.recordChanged(record);
      store.addEvent(l.ws(), l.job.id(), l.ctx.userId(), l.ctx.actorName(), "handed_back", done.id(), Json.obj()
          .put("stage", run.nodeLabel()).put("attempt", run.attempt()).set("keys", Json.toNode(keys(cleaned))));
      return true;
    });
  }

  /** Passes an ad-hoc stage to another unit's head or to a seat's holder; the stage stays where it is on the route. */
  @Transactional
  public JobView passOn(Access who, UUID jobId, UUID runId, UUID unitId, UUID seatId, String note) {
    return act(who, jobId, runId, (l, run) -> {
      if ("done".equals(run.status()) || "sent_back".equals(run.status())) return false;
      if (!"waiting".equals(run.status()) && !"active".equals(run.status())) throw new ConflictException("This stage is no longer open.");
      if (!"adhoc".equals(l.bp.kind()) || run.gate()) throw new ConflictException("Only an ad-hoc job can be passed on.");
      requireAssignee(l, run);
      if ((unitId == null) == (seatId == null)) throw new ValidationException("Choose a unit or a seat to pass it on to.");
      int passes = (int) store.runs(l.ws(), l.job.id()).stream().filter(r -> r.nodeId().equals(run.nodeId())).count();
      if (passes > AdhocUseCase.MAX_PASSES) throw new ConflictException("This job has been passed on too many times.");
      Unit toUnit = null;
      Seat toSeat = null;
      if (unitId != null) {
        toUnit = org.unit(l.ws(), unitId).filter(Unit::active).orElseThrow(() -> new ValidationException("Choose a unit that is in this organization."));
      } else {
        toSeat = org.seat(l.ws(), seatId).orElseThrow(() -> new ValidationException("Choose a seat that is in this organization."));
      }
      String cleaned = note == null ? null : note.trim();
      if (cleaned != null && cleaned.length() > 500) throw new ValidationException("The note is too long.");
      if (cleaned != null && cleaned.isEmpty()) cleaned = null;
      var target = toUnit != null
          ? new com.jizza.engine.api.blueprint.Target(com.jizza.engine.api.blueprint.Target.Kind.UNIT, null, toUnit.id(), false, null, List.of(), null, false)
          : new com.jizza.engine.api.blueprint.Target(com.jizza.engine.api.blueprint.Target.Kind.SEAT, toSeat.id(), null, false, null, List.of(), null, false);
      store.finish(l.ws(), run.id(), "done", null);
      clocks.refresh(l.ws(), run.id());
      l.passTarget = target;
      try {
        enter(l, new JobEngine.Enter(run.nodeId(), run.attempt() + 1), l.ctx);
      } finally {
        l.passTarget = null;
      }
      Run next = store.runs(l.ws(), l.job.id()).stream().filter(r -> r.nodeId().equals(run.nodeId()) && r.attempt() == run.attempt() + 1)
          .findFirst().orElseThrow();
      if (cleaned != null) {
        store.move(l.ws(), next.id(), next.seatId(), next.assigneeUserId(), next.assigneeName(), next.actingForUserId(),
            next.intendedSeatId(), next.status(), cleaned);
      }
      ObjectNode payload = Json.obj().put("stage", run.nodeLabel()).put("from", l.ctx.actorName())
          .put("to", next.assigneeName() == null ? (toUnit != null ? toUnit.name() : "a seat") : next.assigneeName());
      if (cleaned != null) payload.put("note", cleaned);
      store.addEvent(l.ws(), l.job.id(), l.ctx.userId(), l.ctx.actorName(), "passed_on", run.id(), payload);
      return false;
    });
  }

  @Transactional(noRollbackFor = LimitReachedException.class)
  public JobView sendBack(Access who, UUID jobId, UUID runId, String target, String reason) {
    return act(who, jobId, runId, (l, run) -> {
      if ("sent_back".equals(run.status()) || "done".equals(run.status())) return false;
      if (!"waiting".equals(run.status()) && !"active".equals(run.status())) throw new ConflictException("This stage is no longer open.");
      requireAssignee(l, run);
      sendBackFrom(l, run, target, reason, "sent_back", null);
      return false;
    });
  }

  @Transactional(noRollbackFor = LimitReachedException.class)
  public JobView decide(Access who, UUID jobId, UUID runId, String decision, String comment, String sendBackTo) {
    return act(who, jobId, runId, (l, run) -> {
      if ("done".equals(run.status()) || "sent_back".equals(run.status())) return false;
      if (!"waiting".equals(run.status()) && !"active".equals(run.status())) throw new ConflictException("This gate is no longer open.");
      if (!run.gate()) throw new ValidationException("Only a gate is decided; hand a stage back instead.");
      requireAssignee(l, run);
      String d = decision == null ? "" : decision.toLowerCase(java.util.Locale.ROOT);
      String note = comment == null ? "" : comment.trim();
      if (d.equals("approved") || d.equals("approve")) {
        ObjectNode returns = Json.obj();
        returns.put(run.nodeId() + "_decision", "approved");
        if (!note.isEmpty()) returns.put(run.nodeId() + "_comment", note);
        store.finish(l.ws(), run.id(), "done", returns);
        ObjectNode record = l.record();
        record.setAll(returns);
        l.recordChanged(record);
        store.addEvent(l.ws(), l.job.id(), l.ctx.userId(), l.ctx.actorName(), "gate_decided", run.id(), Json.obj()
            .put("stage", run.nodeLabel()).put("decision", "approved").put("comment", note));
        closeAsks(run);
        return true;
      }
      if (!d.equals("declined") && !d.equals("decline")) throw new ValidationException("Decide approved or declined.");
      if (note.isEmpty()) throw new ValidationException("Say why you are declining: a reason is required.");
      BlueprintCodec.StageSpec spec = BlueprintCodec.stage(l.node(run.nodeId()));
      String target = sendBackTo != null && !sendBackTo.isBlank() ? sendBackTo : spec.sendBackTo().isEmpty() ? null : spec.sendBackTo().get(0);
      if (target == null) throw new ValidationException("This gate has nowhere to send a declined job back to.");
      ObjectNode returns = Json.obj();
      returns.put(run.nodeId() + "_decision", "declined");
      returns.put(run.nodeId() + "_comment", note);
      sendBackFrom(l, run, target, note, "declined", () -> store.addEvent(l.ws(), l.job.id(), l.ctx.userId(), l.ctx.actorName(),
          "gate_decided", run.id(), Json.obj().put("stage", run.nodeLabel()).put("decision", "declined").put("comment", note)));
      closeAsks(run);
      return false;
    });
  }

  @Transactional
  public JobView askHelp(Access who, UUID jobId, UUID runId, String message) {
    return act(who, jobId, runId, (l, run) -> {
      requireAssignee(l, run);
      OrgSnapshot snapshot = access.snapshot(l.ws());
      Seat mine = run.seatId() == null ? null : snapshot.seats().get(run.seatId());
      Seat boss = mine == null ? null : reportsTo(snapshot, mine);
      String text = message == null ? "" : message.trim();
      if (boss != null && boss.holderUserId() != null) {
        tell(l, boss.holderUserId(), l.ctx.actorName() + " asks for help on " + l.job.numberText() + " " + run.nodeLabel()
            + (text.isEmpty() ? "" : ": " + text), run);
      }
      store.addEvent(l.ws(), l.job.id(), l.ctx.userId(), l.ctx.actorName(), "help_asked", run.id(), Json.obj()
          .put("stage", run.nodeLabel()).put("to", boss == null ? null : boss.holderName()));
      return false;
    });
  }

  /** The poster amends the form of a job sent back to Start and sends it on again. */
  @Transactional
  public JobView resend(Access who, UUID jobId, String title, String brief, JsonNode startValues) {
    var ctx = guard.enabled(who);
    throttle("act", ctx, actionsPerHour);
    Loaded l = lock(ctx, jobId);
    if (!ctx.userId().equals(l.job.postedByUserId())) {
      if (eyes(l).level == ViewLevel.NONE) throw new NotFoundException("Job", jobId);
      throw new PermissionDeniedException("job_resend", "org");
    }
    if (!l.tokens.awaitingPoster()) {
      if (l.job.open()) return view(who, ctx, jobId);
      throw new ConflictException("This job is closed.");
    }
    String newTitle = title == null || title.isBlank() ? l.job.title() : title.trim();
    String newBrief = brief == null ? l.job.brief() : brief.trim();
    ObjectNode values = FieldValues.validate(l.startForm, startValues == null ? l.job.startValues() : startValues, true);
    store.saveStartValues(l.ws(), l.job.id(), newTitle, newBrief, values);
    l.job = store.job(l.ws(), l.job.id()).orElseThrow();
    store.addEvent(l.ws(), l.job.id(), ctx.userId(), ctx.actorName(), "resent", null, Json.obj());
    apply(l, engine.resend(l.input()), ctx);
    save(l);
    return view(who, ctx, jobId);
  }

  // ══════════════════════════════════════════════════════════════════════════
  // Collaboration and management
  // ══════════════════════════════════════════════════════════════════════════

  @Transactional
  public JobView comment(Access who, UUID jobId, UUID runId, String body, List<UUID> mentions) {
    var ctx = guard.enabled(who);
    throttle("act", ctx, actionsPerHour);
    Loaded l = lock(ctx, jobId);
    Eyes eyes = eyes(l);
    if (!eyes.level.atLeast(ViewLevel.FULL)) throw eyes.level == ViewLevel.NONE ? new NotFoundException("Job", jobId) : new PermissionDeniedException("job_comment", "org");
    String text = body == null ? "" : body.trim();
    if (text.isEmpty() || text.length() > 5000) throw new ValidationException("Write a comment of up to 5000 characters.");
    List<UUID> mentioned = new ArrayList<>();
    for (UUID m : mentions == null ? List.<UUID>of() : mentions) {
      if (directory.membership(l.ws(), m).filter(Membership::active).isPresent()) mentioned.add(m);
    }
    if (runId != null && store.run(l.ws(), runId).filter(r -> r.jobId().equals(jobId)).isEmpty()) throw new NotFoundException("Stage", runId);
    store.addComment(l.ws(), jobId, runId, ctx.userId(), ctx.actorName(), text, mentioned);
    for (UUID m : mentioned) tell(l, m, ctx.actorName() + " mentioned you on " + l.job.numberText(), null);
    return view(who, ctx, jobId);
  }

  @Transactional
  public JobView attachFile(Access who, UUID jobId, UUID runId, UUID fileId) {
    var ctx = guard.enabled(who);
    throttle("act", ctx, actionsPerHour);
    Loaded l = lock(ctx, jobId);
    Eyes eyes = eyes(l);
    if (!eyes.level.atLeast(ViewLevel.FULL)) throw eyes.level == ViewLevel.NONE ? new NotFoundException("Job", jobId) : new PermissionDeniedException("job_file", "org");
    if (fileId == null || !store.fileOwnedBy(fileId, ctx.userId())) throw new NotFoundException("File", fileId);
    store.attach(l.ws(), jobId, fileId, runId, ctx.userId(), ctx.actorName());
    store.addEvent(l.ws(), jobId, ctx.userId(), ctx.actorName(), "file_added", runId, Json.obj());
    return view(who, ctx, jobId);
  }

  @Transactional
  public JobView addParticipant(Access who, UUID jobId, UUID userId) {
    var ctx = guard.enabled(who);
    Loaded l = lock(ctx, jobId);
    requireManager(l, true);
    if (userId == null || directory.membership(l.ws(), userId).filter(Membership::active).isEmpty()) throw new NotFoundException("Member", userId);
    store.addParticipant(l.ws(), jobId, userId, "added");
    store.addEvent(l.ws(), jobId, ctx.userId(), ctx.actorName(), "participant_added", null, Json.obj().put("userId", userId.toString()));
    tell(l, userId, ctx.actorName() + " added you to " + l.job.numberText(), null);
    return view(who, ctx, jobId);
  }

  @Transactional
  public JobView removeParticipant(Access who, UUID jobId, UUID userId) {
    var ctx = guard.enabled(who);
    Loaded l = lock(ctx, jobId);
    requireManager(l, true);
    store.removeParticipant(l.ws(), jobId, userId, "added");
    store.addEvent(l.ws(), jobId, ctx.userId(), ctx.actorName(), "participant_removed", null, Json.obj().put("userId", String.valueOf(userId)));
    return view(who, ctx, jobId);
  }

  /** Change priority or wanted-by, or cancel with a reason (spec 2.6). */
  @Transactional
  public JobView update(Access who, UUID jobId, Update in) {
    var ctx = guard.enabled(who);
    throttle("act", ctx, actionsPerHour);
    Loaded l = lock(ctx, jobId);
    boolean withdraw = in.cancel() != null && "withdrawn".equals(in.cancel().reason());
    boolean poster = ctx.userId().equals(l.job.postedByUserId());
    boolean started = store.runs(l.ws(), jobId).stream().anyMatch(r -> r.startedAt() != null);
    if (!(withdraw && poster && !started)) requireManager(l, poster);
    if (!l.job.open()) throw new ConflictException("This job is closed.");
    if (in.priority() != null) {
      String p = in.priority().toLowerCase(java.util.Locale.ROOT);
      if (!PRIORITIES.contains(p)) throw new ValidationException("Priority is low, normal, high or urgent.");
      Job before = l.job;
      l.job = store.update(l.ws(), jobId, p, in.wantedBy() != null ? in.wantedBy() : before.wantedBy());
      store.addEvent(l.ws(), jobId, ctx.userId(), ctx.actorName(), "priority_changed", null, Json.obj().put("from", before.priority()).put("to", p));
    } else if (in.wantedBy() != null) {
      l.job = store.update(l.ws(), jobId, l.job.priority(), in.wantedBy());
      store.addEvent(l.ws(), jobId, ctx.userId(), ctx.actorName(), "wanted_by_changed", null, Json.obj().put("to", in.wantedBy().toString()));
    }
    if (in.cancel() != null) cancel(l, in.cancel());
    return view(who, ctx, jobId);
  }

  /** Gives an open stage to the holder of another seat; for people who manage the jobs of that unit. */
  @Transactional
  public JobView reassign(Access who, UUID jobId, UUID runId, UUID seatId) {
    return act(who, jobId, runId, (l, run) -> {
      requireManager(l, false);
      if (!run.open()) throw new ConflictException("This stage is no longer open.");
      OrgSnapshot snapshot = access.snapshot(l.ws());
      Seat seat = seatId == null ? null : snapshot.seats().get(seatId);
      if (seat == null || seat.holderUserId() == null) throw new ValidationException("Choose a seat that has someone in it.");
      String name = org.profile(l.ws(), seat.holderUserId()).map(Profile::displayName).orElse(seat.holderName());
      store.assign(l.ws(), run.id(), seat.id(), seat.holderUserId(), name, null, "waiting");
      store.addParticipant(l.ws(), l.job.id(), seat.holderUserId(), "assigned");
      store.addEvent(l.ws(), l.job.id(), l.ctx.userId(), l.ctx.actorName(), "reassigned", run.id(), Json.obj()
          .put("stage", run.nodeLabel()).put("to", name).put("from", run.assigneeName()));
      tell(l, seat.holderUserId(), "Reassigned to you: " + l.job.numberText() + " " + run.nodeLabel(), run);
      triggers.assigned(l.ws(), l.job, run, seat.holderUserId());
      return false;
    });
  }

  /** Opens the team blueprint of a stage again, after the earlier child job was cancelled. */
  @Transactional
  public JobView openChild(Access who, UUID jobId, UUID runId) {
    return act(who, jobId, runId, (l, run) -> {
      if (!"waiting".equals(run.status()) && !"active".equals(run.status())) throw new ConflictException("This stage is no longer open.");
      requireAssignee(l, run);
      BlueprintCodec.StageSpec spec = BlueprintCodec.stage(l.node(run.nodeId()));
      if (spec.teamBlueprintId() == null) throw new ValidationException("This stage does not use a team blueprint.");
      requireNoOpenChild(l, run);
      ChildOpening o = openChild(l, run, l.node(run.nodeId()), spec, run.assigneeUserId(), run.assigneeName(), run.seatId(), run.unitId(), l.ctx);
      if (!o.opened()) throw new ConflictException("The team blueprint can't be opened just now; see the job's activity for why.");
      return o.follow().isPresent();
    });
  }

  /** The job a stage belongs to, for the routes that name only the stage (My work). */
  @Transactional(readOnly = true)
  public UUID jobOfRun(Access who, UUID runId) {
    var ctx = guard.enabled(who);
    return store.run(ctx.workspaceId(), runId).map(Run::jobId).orElseThrow(() -> new NotFoundException("Stage", runId));
  }

  /** The stages waiting in a unit's queue that the caller may see. */
  @Transactional(readOnly = true)
  public List<QueueItem> queue(Access who, UUID unitId) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    OrgSnapshot snapshot = access.snapshot(ws);
    Effective effective = access.effective(snapshot, ws, ctx.userId());
    Unit unit = org.unit(ws, unitId).filter(Unit::active).orElseThrow(() -> new NotFoundException("Unit", unitId));
    boolean sees = effective.coversUnit(Permissions.JOB_VIEW_SCOPE, snapshot, unitId)
        || snapshot.seatsHeldBy(ctx.userId()).stream().anyMatch(s -> s.unitId().equals(unitId));
    if (!sees && ctx.role() != WorkspaceRole.OWNER) throw new NotFoundException("Unit", unitId);
    List<QueueItem> out = new ArrayList<>();
    for (JobStore.Station s : store.queued(ws)) {
      if (!s.run().unitId().equals(unit.id()) || s.confidential() && ctx.role() != WorkspaceRole.OWNER && !mayClaimConfidential(snapshot, ctx, s)) continue;
      out.add(new QueueItem(s.run().id(), s.run().jobId(), s.jobNumber(), s.confidential() ? "Confidential job" : s.jobTitle(),
          s.run().nodeLabel(), s.run().enteredAt()));
    }
    return out;
  }

  private boolean mayClaimConfidential(OrgSnapshot snapshot, OrgGuard.Ctx ctx, JobStore.Station s) {
    return false;
  }

  // ══════════════════════════════════════════════════════════════════════════
  // My work (the person's Individual account; every call names the shared account)
  // ══════════════════════════════════════════════════════════════════════════

  @Transactional(readOnly = true)
  public boolean myWorkStatus(UUID userId) {
    for (Membership m : directory.membershipsOf(userId)) {
      if (m.active() && m.workspaceType().hasMembers() && org.settings(m.workspaceId()).isPresent()) return true;
    }
    return false;
  }

  @Transactional(readOnly = true)
  public MyWork myWork(UUID userId) {
    List<WorkGroup> groups = new ArrayList<>();
    int open = 0;
    for (Membership m : directory.membershipsOf(userId)) {
      if (!m.active() || !m.workspaceType().hasMembers() || org.settings(m.workspaceId()).isEmpty()) continue;
      UUID ws = m.workspaceId();
      OrgSnapshot snapshot = access.snapshot(ws);
      List<WorkItem> assigned = new ArrayList<>();
      for (JobStore.Station s : store.assignedTo(ws, userId)) assigned.add(item(ws, s));
      List<WorkItem> claimable = new ArrayList<>();
      for (JobStore.Station s : store.queued(ws)) {
        Run r = s.run();
        if (r.queue() == null || claimantSeat(snapshot, r, userId, Set.of()) == null) continue;
        if (!excludedFor(ws, r, userId).isEmpty()) continue;
        claimable.add(item(ws, s));
      }
      if (assigned.isEmpty() && claimable.isEmpty()) continue;
      String seatTitle = snapshot.seatsHeldBy(userId).stream().map(Seat::title).findFirst().orElse(null);
      groups.add(new WorkGroup(ws, m.workspaceName(), m.workspaceName().isEmpty() ? "?" : m.workspaceName().substring(0, 1).toUpperCase(),
          seatTitle, assigned, claimable));
      open += assigned.size();
    }
    return new MyWork(open, groups);
  }

  private WorkItem item(UUID ws, JobStore.Station s) {
    Run r = s.run();
    return new WorkItem(ws, r.id(), r.jobId(), s.jobNumber(), s.confidential() ? "Confidential job" : s.jobTitle(), s.priority(),
        r.nodeLabel(), r.status(), r.gate(), r.enteredAt(), r.dueAt(), "queued".equals(r.status()), null);
  }

  /** People kept away from the stage: nobody (an empty set) or the caller when they held an excluded stage. */
  private Set<UUID> excludedFor(UUID ws, Run run, UUID userId) {
    Job job = store.job(ws, run.jobId()).orElse(null);
    if (job == null) return Set.of();
    try {
      Blueprint bp = blueprints.blueprint(ws, job.blueprintId()).orElseThrow();
      Version v = blueprints.version(ws, bp.id(), job.blueprintVersion()).orElseThrow();
      BlueprintGraph graph = BlueprintCodec.graph(v.graph());
      BlueprintGraph.Node node = graph.byId().get(run.nodeId());
      if (node == null) return Set.of();
      BlueprintCodec.StageSpec spec = BlueprintCodec.stage(node);
      Set<UUID> excluded = store.holdersOf(ws, job.id(), new HashSet<>(spec.exclude()));
      if (run.gate()) {
        if (userId.equals(job.postedByUserId())) excluded.add(userId);
        for (Field f : BlueprintCodec.fields(v.startForm())) {
          if (f.subject() && job.startValues().path(f.key()).path("userId").asText("").equals(userId.toString())) excluded.add(userId);
        }
      }
      return excluded.contains(userId) ? Set.of(userId) : Set.of();
    } catch (RuntimeException e) {
      return Set.of();
    }
  }

  // ══════════════════════════════════════════════════════════════════════════
  // The runtime glue
  // ══════════════════════════════════════════════════════════════════════════

  /** A job loaded under its lock, with the version it runs on. */
  private final class Loaded {
    final OrgGuard.Ctx ctx;
    Job job;
    final Blueprint bp;
    final Version version;
    final BlueprintGraph graph;
    final List<Field> startForm;
    final List<Field> handBackFields;
    JobEngine.Tokens tokens;
    ObjectNode record;
    int rework;
    boolean recordChanged;
    /** Set while an ad-hoc stage is passed on: where the next run goes, in place of the stage's own target. */
    com.jizza.engine.api.blueprint.Target passTarget;
    private OrgSnapshot snapshot;

    Loaded(OrgGuard.Ctx ctx, Job job, Blueprint bp, Version version) {
      this.ctx = ctx;
      this.job = job;
      this.bp = bp;
      this.version = version;
      this.graph = BlueprintCodec.graph(version.graph());
      this.startForm = BlueprintCodec.fields(version.startForm());
      this.handBackFields = BlueprintCodec.fields(version.handBack());
      this.tokens = JobEngine.Tokens.from(job.tokens());
      this.record = job.record() != null && job.record().isObject() ? ((ObjectNode) job.record()).deepCopy() : Json.obj();
      this.rework = job.reworkCount();
    }

    UUID ws() { return ctx.workspaceId(); }

    ObjectNode record() { return record; }

    void recordChanged(ObjectNode r) {
      this.record = r;
      this.recordChanged = true;
    }

    BlueprintGraph.Node node(String id) {
      BlueprintGraph.Node n = graph.byId().get(id);
      if (n == null) throw new NotFoundException("Step", id);
      return n;
    }

    JobEngine.Input input() {
      return new JobEngine.Input(graph, startForm, job.startValues(), record, job.priority(), tokens,
          store.attempts(ws(), job.id()));
    }

    OrgSnapshot snapshot() {
      if (snapshot == null) snapshot = access.snapshot(ws());
      return snapshot;
    }
  }

  /** Locks the job's ancestors from the top down, then the job itself, so a parent and a child never wait on each other. */
  private Loaded lock(OrgGuard.Ctx ctx, UUID jobId) {
    UUID ws = ctx.workspaceId();
    List<UUID> chain = new ArrayList<>();
    Job peek = store.job(ws, jobId).orElse(null);
    for (int depth = 0; peek != null && peek.parentJobId() != null && depth < MAX_DEPTH + 1; depth++) {
      chain.add(0, peek.parentJobId());
      peek = store.job(ws, peek.parentJobId()).orElse(null);
    }
    for (UUID ancestor : chain) store.lockJob(ws, ancestor);
    Job job = store.lockJob(ctx.workspaceId(), jobId).orElseThrow(() -> new NotFoundException("Job", jobId));
    Blueprint bp = blueprints.blueprint(ctx.workspaceId(), job.blueprintId()).orElseThrow();
    Version version = blueprints.version(ctx.workspaceId(), bp.id(), job.blueprintVersion()).orElseThrow();
    return new Loaded(ctx, job, bp, version);
  }

  @FunctionalInterface
  private interface Action {
    /** Does the work; true when the stage is finished and the job should move on. */
    boolean run(Loaded l, Run run);
  }

  /** The shape of every stage action: lock the job, find the stage, act, move the job on, save. */
  private JobView act(Access who, UUID jobId, UUID runId, Action action) {
    var ctx = guard.enabled(who);
    throttle("act", ctx, actionsPerHour);
    Loaded l = lock(ctx, jobId);
    Run run = store.run(ctx.workspaceId(), runId).filter(r -> r.jobId().equals(jobId)).orElseThrow(() -> new NotFoundException("Stage", runId));
    Eyes eyes = eyes(l);
    if (eyes.level == ViewLevel.NONE) throw new NotFoundException("Job", jobId);
    if (!l.job.open() && !"done".equals(run.status())) throw new ConflictException("This job is closed.");
    boolean moveOn = action.run(l, run);
    if (moveOn) {
      Run now = store.run(l.ws(), runId).orElseThrow();
      if ("done".equals(now.status())) apply(l, engine.finished(l.input(), now.nodeId()), ctx);
    }
    save(l);
    return view(who, ctx, jobId);
  }

  private void save(Loaded l) {
    store.saveState(l.ws(), l.job.id(), l.record, l.tokens.toJson(), l.rework);
  }

  private void requireAssignee(Loaded l, Run run) {
    if (l.ctx.userId().equals(run.assigneeUserId())) return;
    throw new PermissionDeniedException("stage_act", "org");
  }

  private List<Field> returnFields(Loaded l, Run run) {
    return BlueprintCodec.stage(l.node(run.nodeId())).returns();
  }

  private static List<String> keys(ObjectNode o) {
    List<String> out = new ArrayList<>();
    o.fieldNames().forEachRemaining(out::add);
    return out;
  }

  /** Walks the effects the engine asks for, in order: stage runs, notices, events, and the end. */
  private void apply(Loaded l, JobEngine.Advance first, OrgGuard.Ctx actor) {
    l.tokens = first.tokens();
    Deque<JobEngine.Effect> work = new ArrayDeque<>(first.effects());
    int guardCount = 0;
    while (!work.isEmpty()) {
      if (++guardCount > 500) throw new JizzaException(HttpStatus.INTERNAL_SERVER_ERROR, "runtime-loop", "The job loops", "The route did not settle.");
      JobEngine.Effect e = work.poll();
      if (e instanceof JobEngine.Enter enter) {
        Optional<JobEngine.Advance> follow = enter(l, enter, actor);
        if (follow.isPresent()) {
          l.tokens = follow.get().tokens();
          List<JobEngine.Effect> next = new ArrayList<>(follow.get().effects());
          for (int i = next.size() - 1; i >= 0; i--) work.addFirst(next.get(i));
        }
      } else if (e instanceof JobEngine.Notify n) {
        notifyStep(l, n);
      } else if (e instanceof JobEngine.Chose c) {
        store.addEvent(l.ws(), l.job.id(), null, "Jizza", "path_chosen", null, Json.obj().put("step", l.node(c.nodeId()).name())
            .put("branch", c.branch()).put("note", c.note()));
      } else if (e instanceof JobEngine.Complete) {
        complete(l);
      }
    }
  }

  private record ChildOpening(boolean opened, Optional<JobEngine.Advance> follow) {}

  private void requireNoOpenChild(Loaded l, Run run) {
    Optional<Job> child = store.openChildOfRun(l.ws(), run.id());
    if (child.isPresent()) {
      throw new ConflictException("This stage is waiting on " + child.get().numberText() + "; it finishes when that job is handed back.");
    }
  }

  private int depthOf(Loaded l) {
    int depth = 0;
    Job at = l.job;
    while (at != null && at.parentJobId() != null && depth < MAX_DEPTH + 1) {
      depth++;
      at = store.job(l.ws(), at.parentJobId()).orElse(null);
    }
    return depth;
  }

  private ChildOpening notOpened(Loaded l, Run run, String why) {
    store.addEvent(l.ws(), l.job.id(), null, "Jizza", "child_not_opened", run.id(), Json.obj().put("stage", run.nodeLabel()).put("why", why));
    return new ChildOpening(false, Optional.empty());
  }

  /**
   * A stage with a team blueprint opens a child job when it is entered (spec 5.3): the stage's needs fill the
   * child's start form, the poster is the stage's seat, and the child runs the team blueprint's current version.
   */
  private ChildOpening openChild(Loaded l, Run run, BlueprintGraph.Node node, BlueprintCodec.StageSpec spec, UUID seatHolder,
                                 String holderName, UUID seatId, UUID unitId, OrgGuard.Ctx actor) {
    UUID ws = l.ws();
    Blueprint team = blueprints.blueprint(ws, spec.teamBlueprintId()).orElse(null);
    Version tv = team == null || team.archived() || team.currentVersion() == null ? null
        : blueprints.version(ws, team.id(), team.currentVersion()).orElse(null);
    if (tv == null) return notOpened(l, run, "The team blueprint is not published.");
    if (depthOf(l) >= MAX_DEPTH) return notOpened(l, run, "Team blueprints are nested too deep.");
    List<Field> childStart = BlueprintCodec.fields(tv.startForm());
    ObjectNode merged = Json.obj();
    if (l.job.startValues() != null && l.job.startValues().isObject()) merged.setAll((ObjectNode) l.job.startValues());
    merged.setAll(l.record);
    ObjectNode given = Json.obj();
    for (Field f : childStart) if (merged.hasNonNull(f.key())) given.set(f.key(), merged.get(f.key()));
    ObjectNode values;
    try {
      values = FieldValues.validate(childStart, given, true);
    } catch (ValidationException e) {
      return notOpened(l, run, "The start form of '" + team.name() + "' could not be filled from this job: " + e.getMessage());
    }
    UUID posterUser = seatHolder;
    String posterName = holderName;
    UUID posterSeat = seatId;
    if (posterUser == null) {
      OrgSnapshot snapshot = l.snapshot();
      Unit unit = snapshot.units().get(unitId);
      Seat head = unit == null || unit.headSeatId() == null ? null : snapshot.seats().get(unit.headSeatId());
      if (head != null && head.holderUserId() != null) {
        posterUser = head.holderUserId();
        posterName = head.holderName();
        posterSeat = head.id();
      } else {
        posterUser = l.job.postedByUserId();
        posterName = l.job.postedByName();
        posterSeat = l.job.postedFromSeatId();
      }
    }
    Loaded child = openJob(actor, team, tv, l.job.title(), l.job.brief(), l.job.priority(), null, l.job.confidential(), values,
        posterUser, posterName == null ? "Jizza" : posterName, posterSeat, l.job.id(), run.id());
    store.addEvent(ws, l.job.id(), null, "Jizza", "child_opened", run.id(), Json.obj().put("stage", run.nodeLabel())
        .put("child", child.job.numberText()).put("childId", child.job.id().toString()).put("blueprint", team.name()));
    opening.get().add(run.id());
    try {
      apply(child, engine.begin(child.input()), actor);
      save(child);
    } finally {
      opening.get().remove(run.id());
    }
    Job after = store.job(ws, child.job.id()).orElseThrow();
    if ("done".equals(after.status())) {
      ObjectNode returns = childReturns(spec, child.handBackFields, after.record());
      store.finish(ws, run.id(), "done", returns);
      l.record.setAll(returns);
      l.recordChanged(l.record);
      store.addEvent(ws, l.job.id(), null, "Jizza", "child_done", run.id(), Json.obj().put("stage", run.nodeLabel()).put("child", after.numberText()));
      return new ChildOpening(true, Optional.of(engine.finished(l.input(), node.id())));
    }
    return new ChildOpening(true, Optional.empty());
  }

  /** The child's hand-back as the parent stage's returns: the contract's fields, limited to what the stage declares. */
  private static ObjectNode childReturns(BlueprintCodec.StageSpec spec, List<Field> contract, JsonNode childRecord) {
    Set<String> declared = new HashSet<>();
    for (Field f : spec.returns()) declared.add(f.key());
    ObjectNode out = Json.obj();
    for (Field f : contract) {
      if (!declared.isEmpty() && !declared.contains(f.key())) continue;
      if (childRecord != null && childRecord.hasNonNull(f.key())) out.set(f.key(), childRecord.get(f.key()));
    }
    return out;
  }

  /** A child's hand-back completes the parent stage with those returns and moves the parent on. */
  private void completeParentStage(Loaded child) {
    UUID ws = child.ws();
    UUID runId = child.job.parentStageRunId();
    if (opening.get().contains(runId)) return; // the parent is opening this child and finishes the stage itself
    Run run = store.run(ws, runId).orElse(null);
    if (run == null || !run.open()) return;
    Loaded parent = lock(child.ctx, child.job.parentJobId());
    run = store.run(ws, runId).orElse(null);
    if (!parent.job.open() || run == null || !run.open()) return;
    BlueprintGraph.Node node = parent.node(run.nodeId());
    ObjectNode returns = childReturns(BlueprintCodec.stage(node), child.handBackFields, child.record);
    store.finish(ws, run.id(), "done", returns);
    parent.record.setAll(returns);
    parent.recordChanged(parent.record);
    store.addEvent(ws, parent.job.id(), null, "Jizza", "child_done", run.id(), Json.obj().put("stage", run.nodeLabel())
        .put("child", child.job.numberText()).put("rework", child.rework));
    apply(parent, engine.finished(parent.input(), node.id()), child.ctx);
    save(parent);
  }

  /** A stage or gate is reached: assign it and open its stage run. Returns the follow-up when it settles itself. */
  private Optional<JobEngine.Advance> enter(Loaded l, JobEngine.Enter e, OrgGuard.Ctx actor) {
    BlueprintGraph.Node node = l.node(e.nodeId());
    BlueprintCodec.StageSpec spec = l.passTarget != null ? passSpec(BlueprintCodec.stage(node), l.passTarget) : BlueprintCodec.stage(node);
    boolean gate = node.kind() == NodeKind.GATE;
    UUID ws = l.ws();
    Optional<Assigner.Assignment> again = e.attempt() > 1 && l.passTarget == null ? sameHolder(l, node, e.attempt()) : Optional.empty();
    Assigner.Assignment a = again.orElseGet(() -> assignment(l, node, spec, gate));
    UUID rootUnit = org.root(ws).map(Unit::id).orElseThrow();
    UUID unit = a.unitId() != null ? a.unitId() : firstUnit(spec, rootUnit);
    ObjectNode queue = null;
    if (a.kind() == Assigner.Kind.QUEUE) {
      queue = Json.obj().put("unitId", a.unitId().toString()).put("includeBelow", a.includeBelow());
      var positions = queue.putArray("positionIds");
      for (UUID p : a.positionIds()) positions.add(p.toString());
    }
    JsonNode checklist = Json.toNode(spec.checklist().stream().map(c -> Json.obj().put("text", c).put("done", false)).toList());
    String status = a.kind() == Assigner.Kind.QUEUE ? "queued" : a.kind() == Assigner.Kind.NONE ? "done" : "waiting";
    Run run = store.insertRun(ws, l.job.id(), node.id(), gate ? "gate" : "stage", node.name(), e.attempt(), unit, a.seatId(),
        a.userId(), a.userName(), a.actingForUserId(), status, queue, checklist);
    store.addEvent(ws, l.job.id(), null, "Jizza", "entered", run.id(), Json.obj().put("stage", node.name())
        .put("attempt", e.attempt()).put("explanation", a.explanation()).put("badge", a.badge()));
    if (a.kind() == Assigner.Kind.NONE) {
      ObjectNode returns = Json.obj();
      returns.put(node.id() + "_decision", "approved");
      returns.put(node.id() + "_comment", "No independent approver");
      store.finish(ws, run.id(), "done", returns);
      l.record.setAll(returns);
      store.addEvent(ws, l.job.id(), null, "Jizza", "gate_decided", run.id(), Json.obj().put("stage", node.name())
          .put("decision", "approved").put("comment", "No independent approver"));
      return Optional.of(engine.finished(l.input(), node.id()));
    }
    if (a.badge() != null && a.badge().startsWith("vacant seat")) {
      UUID intended = intendedSeat(l, spec);
      if (intended != null) store.setIntendedSeat(ws, run.id(), intended);
    }
    clocks.schedule(ws, l.job, run, node, l.record);
    if (spec.teamBlueprintId() != null && !gate) {
      if (a.userId() != null) store.addParticipant(ws, l.job.id(), a.userId(), "assigned");
      ChildOpening opened = openChild(l, run, node, spec, a.userId(), a.userName(), a.seatId(), unit, actor);
      if (opened.opened()) return opened.follow();
    }
    if (a.userId() != null) {
      store.addParticipant(ws, l.job.id(), a.userId(), "assigned");
      String what = gate ? "Waiting for your decision: " : e.attempt() > 1 && again.isPresent() ? "Sent back to you: " : "Assigned to you: ";
      if (gate) ask(l, a.userId(), what + l.job.numberText() + " " + l.job.title() + " · " + node.name(), run);
      else tell(l, a.userId(), what + l.job.numberText() + " " + l.job.title() + " · " + node.name(), run);
      triggers.assigned(ws, l.job, run, a.userId());
    } else if (queue != null) {
      OrgSnapshot snapshot = l.snapshot();
      Set<UUID> told = new LinkedHashSet<>();
      for (Seat seat : claimSeats(l, snapshot, a.unitId(), a.includeBelow(), a.positionIds(), node, spec, gate)) {
        if (told.size() < 20 && seat.holderUserId() != null && told.add(seat.holderUserId())) {
          tell(l, seat.holderUserId(), "Waiting in your queue: " + l.job.numberText() + " " + l.job.title() + " · " + node.name(), run);
        }
      }
    }
    return Optional.empty();
  }

  private static BlueprintCodec.StageSpec passSpec(BlueprintCodec.StageSpec s, com.jizza.engine.api.blueprint.Target target) {
    return new BlueprintCodec.StageSpec(target, target.unitBased() ? Rule.HEAD_OF_UNIT : Rule.SEAT_HOLDER, s.exclude(), s.needs(),
        s.draftHints(), s.returns(), s.checklist(), s.clock(), s.sendBackTo(), s.maxAttempts(), null, s.positionIds(), false);
  }

  /** The seat whose work a stage is, when a vacancy sent it to a head: the seat target, or the target unit's head seat. */
  private UUID intendedSeat(Loaded l, BlueprintCodec.StageSpec spec) {
    var target = spec.target();
    if (target == null) return null;
    if (target.seatId() != null) return target.seatId();
    UUID unit = target.unitId();
    if (unit == null && target.field() != null) unit = FieldValues.uuid(l.job.startValues().path(target.field()).asText(null));
    if (unit == null) return null;
    return org.unit(l.ws(), unit).map(Unit::headSeatId).orElse(null);
  }

  private UUID firstUnit(BlueprintCodec.StageSpec spec, UUID fallback) {
    if (spec.target() != null && spec.target().unitId() != null) return spec.target().unitId();
    return fallback;
  }

  private static boolean inUnitOrBelow(Assigner.Snapshot snap, UUID unitId, UUID root) {
    UUID u = unitId;
    for (int depth = 0; u != null && depth < 64; depth++) {
      if (u.equals(root)) return true;
      Assigner.Unit unit = snap.units().get(u);
      u = unit == null ? null : unit.parentId();
    }
    return false;
  }

  /** A new attempt goes to the previous holder if they still hold a seat in the unit and are not away (spec 2.6). */
  private Optional<Assigner.Assignment> sameHolder(Loaded l, BlueprintGraph.Node node, int attempt) {
    List<Run> previous = store.runs(l.ws(), l.job.id()).stream().filter(r -> r.nodeId().equals(node.id()) && r.attempt() < attempt)
        .sorted((a, b) -> Integer.compare(b.attempt(), a.attempt())).toList();
    if (previous.isEmpty() || previous.get(0).assigneeUserId() == null) return Optional.empty();
    Run last = previous.get(0);
    Assigner.Snapshot snap = assignerSnapshot(l, node.id());
    if (snap.away().containsKey(last.assigneeUserId())) return Optional.empty();
    for (Assigner.Seat seat : snap.seats().values()) {
      if (last.assigneeUserId().equals(seat.holderUserId()) && inUnitOrBelow(snap, seat.unitId(), last.unitId())) {
        String name = snap.names().getOrDefault(last.assigneeUserId(), last.assigneeName());
        return Optional.of(new Assigner.Assignment(Assigner.Kind.PERSON, seat.unitId(), seat.id(), seat.holderUserId(), name,
            null, false, List.of(), null, "Attempt " + attempt + ": the same person as before, " + name));
      }
    }
    return Optional.empty();
  }

  private Assigner.Assignment assignment(Loaded l, BlueprintGraph.Node node, BlueprintCodec.StageSpec spec, boolean gate) {
    Set<String> excludeNodes = new HashSet<>(spec.exclude());
    Set<UUID> excluded = new HashSet<>(store.holdersOf(l.ws(), l.job.id(), excludeNodes));
    Set<UUID> subjects = new HashSet<>();
    for (Field f : l.startForm) {
      if (f.subject()) {
        UUID u = FieldValues.uuid(l.job.startValues().path(f.key()).path("userId").asText(null));
        if (u != null) subjects.add(u);
      }
    }
    Assigner.Request request = new Assigner.Request(spec, gate, l.job.postedByUserId(), l.job.postedFromSeatId(), subjects,
        excluded, l.job.startValues(), l.record);
    return assigner.assign(assignerSnapshot(l, node.id()), request);
  }

  private Assigner.Snapshot assignerSnapshot(Loaded l, String nodeId) {
    return snapshots.build(l.ws(), l.bp.id(), nodeId, clocks.today(l.ws()));
  }

  private ZoneId zone(UUID ws) {
    try {
      return ZoneId.of(org.settings(ws).map(s -> s.calendar().path("tz").asText("Asia/Kolkata")).orElse("Asia/Kolkata"));
    } catch (RuntimeException e) {
      return ZoneId.of("Asia/Kolkata");
    }
  }

  /** The seat that lets the caller claim the queued stage, or null. */
  private Seat claimSeat(Loaded l, Run run, OrgSnapshot snapshot) {
    Set<UUID> excluded = excludedUsers(l, run);
    if (excluded.contains(l.ctx.userId())) return null;
    return claimantSeat(snapshot, run, l.ctx.userId(), excluded);
  }

  private Seat claimantSeat(OrgSnapshot snapshot, Run run, UUID userId, Set<UUID> excluded) {
    if (run.queue() == null || !run.queue().isObject() || excluded.contains(userId)) return null;
    UUID unit = FieldValues.uuid(run.queue().path("unitId").asText(null));
    boolean below = run.queue().path("includeBelow").asBoolean(false);
    List<UUID> positions = BlueprintCodec.uuids(run.queue().path("positionIds"));
    for (Seat s : snapshot.seatsHeldBy(userId)) {
      boolean inUnit = below ? snapshot.unitInSubtreeOf(s.unitId(), unit) : s.unitId().equals(unit);
      if (inUnit && (positions.isEmpty() || positions.contains(s.positionId()))) return s;
    }
    return null;
  }

  private Set<UUID> excludedUsers(Loaded l, Run run) {
    BlueprintCodec.StageSpec spec = BlueprintCodec.stage(l.node(run.nodeId()));
    Set<UUID> excluded = new HashSet<>(store.holdersOf(l.ws(), l.job.id(), new HashSet<>(spec.exclude())));
    if (run.gate()) {
      if (l.job.postedByUserId() != null) excluded.add(l.job.postedByUserId());
      for (Field f : l.startForm) {
        UUID u = f.subject() ? FieldValues.uuid(l.job.startValues().path(f.key()).path("userId").asText(null)) : null;
        if (u != null) excluded.add(u);
      }
    }
    return excluded;
  }

  private List<Seat> claimSeats(Loaded l, OrgSnapshot snapshot, UUID unit, boolean below, List<UUID> positions,
                                BlueprintGraph.Node node, BlueprintCodec.StageSpec spec, boolean gate) {
    Set<UUID> excluded = new HashSet<>(store.holdersOf(l.ws(), l.job.id(), new HashSet<>(spec.exclude())));
    List<Seat> out = new ArrayList<>();
    for (Seat s : snapshot.seats().values()) {
      if (s.holderUserId() == null || !s.active()) continue;
      boolean inUnit = below ? snapshot.unitInSubtreeOf(s.unitId(), unit) : s.unitId().equals(unit);
      if (!inUnit || (!positions.isEmpty() && !positions.contains(s.positionId()))) continue;
      if (excluded.contains(s.holderUserId())) continue;
      if (gate && s.holderUserId().equals(l.job.postedByUserId())) continue;
      out.add(s);
    }
    return out;
  }

  private Seat reportsTo(OrgSnapshot snapshot, Seat seat) {
    if (seat.reportsToSeatId() != null && snapshot.seats().containsKey(seat.reportsToSeatId())) return snapshot.seats().get(seat.reportsToSeatId());
    Unit unit = snapshot.units().get(seat.unitId());
    while (unit != null) {
      Seat head = unit.headSeatId() == null ? null : snapshot.seats().get(unit.headSeatId());
      if (head != null && !head.id().equals(seat.id())) return head;
      unit = unit.parentId() == null ? null : snapshot.units().get(unit.parentId());
    }
    return null;
  }

  // ── Send back ─────────────────────────────────────────────────────────────

  /** The send back was refused for the attempt limit; the notice to the head is kept, nothing else changes. */
  private static final class LimitReachedException extends ConflictException {
    LimitReachedException(String detail) {
      super(detail);
    }
  }

  private void sendBackFrom(Loaded l, Run run, String target, String reason, String eventKind, Runnable afterChecks) {
    String why = reason == null ? "" : reason.trim();
    if (why.isEmpty()) throw new ValidationException("Say why you are sending it back: a reason is required.");
    if (why.length() > 2000) throw new ValidationException("The reason is limited to 2000 characters.");
    BlueprintCodec.StageSpec spec = BlueprintCodec.stage(l.node(run.nodeId()));
    if (target == null || target.isBlank() || !spec.sendBackTo().contains(target)) {
      throw new ValidationException("This step can send back only to: " + (spec.sendBackTo().isEmpty() ? "nowhere" : String.join(", ", spec.sendBackTo())) + ".");
    }
    JobEngine.SendBack plan = engine.sendBack(l.input(), run.nodeId(), target);
    if (!plan.blocked().isEmpty()) {
      String names = String.join(", ", plan.blocked().stream().map(id -> l.node(id).name()).toList());
      Optional<Unit> head = org.unit(l.ws(), l.bp.ownerUnitId());
      head.map(Unit::headSeatId).flatMap(id -> id == null ? Optional.<Seat>empty() : org.seat(l.ws(), id))
          .map(Seat::holderUserId).ifPresent(u -> tell(l, u, l.job.numberText() + " reached its limit of attempts at " + names, run));
      throw new LimitReachedException("Not sent back: " + names + " has already had its maximum number of attempts.");
    }
    if (afterChecks != null) afterChecks.run();
    cancelChildOfRun(l, run);
    store.finish(l.ws(), run.id(), "sent_back", null);
    l.rework++;
    String targetName = BlueprintGraph.START_TARGET.equals(target) ? "Start" : l.node(target).name();
    store.addEvent(l.ws(), l.job.id(), l.ctx.userId(), l.ctx.actorName(), "sent_back", run.id(), Json.obj()
        .put("from", run.nodeLabel()).put("to", targetName).put("reason", why).put("by", eventKind));
    // Any other open stage among those that run again is closed too: it will start afresh.
    for (Run other : store.runs(l.ws(), l.job.id())) {
      if (other.open() && !other.id().equals(run.id()) && plan.reopened().contains(other.nodeId())) {
        cancelChildOfRun(l, other);
        store.finish(l.ws(), other.id(), "sent_back", null);
      }
    }
    if (BlueprintGraph.START_TARGET.equals(target)) {
      l.tokens = plan.advance().tokens();
      if (l.job.postedByUserId() != null) tell(l, l.job.postedByUserId(), l.job.numberText() + " was sent back to you: " + why, run);
    } else {
      apply(l, plan.advance(), l.ctx);
    }
  }

  // ── Notices, completion, cancellation ─────────────────────────────────────

  private void complete(Loaded l) {
    UUID ws = l.ws();
    store.close(ws, l.job.id(), "done", null, null, null);
    store.addEvent(ws, l.job.id(), null, "Jizza", "job_done", null, Json.obj().put("rework", l.rework));
    if (l.job.parentStageRunId() != null) {
      l.job = store.job(ws, l.job.id()).orElseThrow();
      completeParentStage(l);
      return;
    }
    OrgSnapshot snapshot = l.snapshot();
    UUID to = l.job.postedByUserId();
    if (l.job.postedFromSeatId() != null) {
      Seat seat = snapshot.seats().get(l.job.postedFromSeatId());
      if (seat != null && seat.holderUserId() != null) to = seat.holderUserId();
    }
    if (to != null) tell(l, to, "Handed back to you: " + l.job.numberText() + " " + l.job.title() + reportLine(l), null);
    l.job = store.job(ws, l.job.id()).orElseThrow();
  }

  private void notifyStep(Loaded l, JobEngine.Notify n) {
    BlueprintGraph.Node node = l.node(n.nodeId());
    OrgSnapshot snapshot = l.snapshot();
    Set<UUID> told = new LinkedHashSet<>();
    for (var t : BlueprintCodec.notifyTargets(node)) {
      if (t.kind() == com.jizza.engine.api.blueprint.Target.Kind.SEAT) {
        Seat s = snapshot.seats().get(t.seatId());
        if (s != null && s.holderUserId() != null) told.add(s.holderUserId());
      } else if (t.kind() == com.jizza.engine.api.blueprint.Target.Kind.UNIT) {
        Unit u = snapshot.units().get(t.unitId());
        if (u == null) continue;
        if (t.headOnly()) {
          Seat head = u.headSeatId() == null ? null : snapshot.seats().get(u.headSeatId());
          if (head != null && head.holderUserId() != null) told.add(head.holderUserId());
        } else {
          for (Seat s : snapshot.seats().values()) if (s.holderUserId() != null && s.unitId().equals(u.id())) told.add(s.holderUserId());
        }
      }
    }
    for (UUID user : told) tell(l, user, l.job.numberText() + " " + l.job.title() + " · " + node.name(), null);
    store.addEvent(l.ws(), l.job.id(), null, "Jizza", "notified", null, Json.obj().put("step", node.name()).put("people", told.size()));
  }

  private void cancel(Loaded l, Cancel c) {
    String reason = c.reason() == null ? "" : c.reason().toLowerCase(java.util.Locale.ROOT);
    if (!CLOSE_REASONS.contains(reason)) throw new ValidationException("Cancel with a reason: declined, duplicate, withdrawn or other.");
    UUID duplicate = null;
    if (reason.equals("duplicate")) {
      duplicate = c.duplicateOf();
      if (duplicate == null || duplicate.equals(l.job.id()) || store.job(l.ws(), duplicate).isEmpty()) {
        throw new ValidationException("Name the job this duplicates.");
      }
    }
    for (Run r : store.runs(l.ws(), l.job.id())) {
      if (r.open()) {
        store.finish(l.ws(), r.id(), "cancelled", null);
        if (r.assigneeUserId() != null && !r.assigneeUserId().equals(l.ctx.userId())) {
          tell(l, r.assigneeUserId(), l.job.numberText() + " was cancelled (" + reason + ")", null);
        }
      }
    }
    store.close(l.ws(), l.job.id(), "cancelled", reason, c.note(), duplicate);
    store.addEvent(l.ws(), l.job.id(), l.ctx.userId(), l.ctx.actorName(), "cancelled", null, Json.obj()
        .put("reason", reason).put("note", c.note()));
    cancelChildren(l, l.job.id());
    if (l.job.parentStageRunId() != null) returnStageToHolder(l);
    l.job = store.job(l.ws(), l.job.id()).orElseThrow();
  }

  /** A stage that is sent back, or sent back through, drops its open child; its next attempt opens a new one (spec 2.6). */
  private void cancelChildOfRun(Loaded l, Run run) {
    Job child = store.openChildOfRun(l.ws(), run.id()).orElse(null);
    if (child == null) return;
    UUID ws = l.ws();
    store.lockJob(ws, child.id());
    for (Run r : store.runs(ws, child.id())) {
      if (r.open()) {
        store.finish(ws, r.id(), "cancelled", null);
        if (r.assigneeUserId() != null && !r.assigneeUserId().equals(l.ctx.userId())) {
          tell(l, r.assigneeUserId(), child.numberText() + " was cancelled: " + run.nodeLabel() + " was sent back", null);
        }
      }
    }
    store.close(ws, child.id(), "cancelled", "parent_cancelled", "The parent stage was sent back.", null);
    store.addEvent(ws, child.id(), l.ctx.userId(), l.ctx.actorName(), "cancelled", null, Json.obj().put("reason", "parent_cancelled"));
    cancelChildren(l, child.id());
  }

  /** Cancelling a job cancels its open child jobs, and theirs (spec C-14). */
  private void cancelChildren(Loaded l, UUID jobId) {
    UUID ws = l.ws();
    for (Job child : store.children(ws, jobId)) {
      if (!child.open()) continue;
      store.lockJob(ws, child.id());
      for (Run r : store.runs(ws, child.id())) {
        if (r.open()) {
          store.finish(ws, r.id(), "cancelled", null);
          if (r.assigneeUserId() != null && !r.assigneeUserId().equals(l.ctx.userId())) {
            tell(l, r.assigneeUserId(), child.numberText() + " was cancelled with " + l.job.numberText(), null);
          }
        }
      }
      store.close(ws, child.id(), "cancelled", "parent_cancelled", null, null);
      store.addEvent(ws, child.id(), l.ctx.userId(), l.ctx.actorName(), "cancelled", null, Json.obj().put("reason", "parent_cancelled"));
      cancelChildren(l, child.id());
    }
  }

  /** A cancelled child leaves its parent stage with its holder, who may open a new child, hand back by hand, or cancel. */
  private void returnStageToHolder(Loaded child) {
    UUID ws = child.ws();
    Run run = store.run(ws, child.job.parentStageRunId()).orElse(null);
    if (run == null || !run.open()) return;
    store.addEvent(ws, child.job.parentJobId(), child.ctx.userId(), child.ctx.actorName(), "child_cancelled", run.id(),
        Json.obj().put("stage", run.nodeLabel()).put("child", child.job.numberText()));
    if (run.assigneeUserId() != null) {
      Job parent = store.job(ws, child.job.parentJobId()).orElse(null);
      String text = child.job.numberText() + " was cancelled; " + run.nodeLabel() + " is with you again"
          + (parent == null ? "" : " on " + parent.numberText());
      tell(child, run.assigneeUserId(), text, run);
    }
  }

  private void tell(Loaded l, UUID userId, String text, Run run) {
    if (userId == null) return;
    String body = l.job.confidential() ? "A confidential job in " + l.ctx.member().workspaceName() + " needs you." : text;
    ObjectNode detail = Json.obj().put("kind", "org_job").put("workspaceId", l.ws().toString()).put("jobId", l.job.id().toString());
    if (run != null) detail.put("stageRunId", run.id().toString());
    try {
      notifications.ifAvailable(bus -> bus.raise(NotificationKind.INFO, null,
          new NotificationContext(userId, body, detail, null, null, null, null)));
    } catch (RuntimeException e) {
      log.warn("Could not raise a job notification", e);
    }
  }

  /** How long a gate's ask stays answerable in the inbox and on the phones; the job page can decide it at any time. */
  static final java.time.Duration GATE_ASK_FOR = java.time.Duration.ofDays(30);

  /**
   * A gate waiting for one person is an item they can answer, on the web and from their phones (spec 06, Notifications):
   * Approve, or Decline with a reason. {@code reasonRequired} tells every client that a decline needs one; the bus
   * refuses one without. The answer comes back through {@link OrgGateAnswers}.
   */
  private void ask(Loaded l, UUID userId, String text, Run run) {
    if (userId == null) return;
    String body = l.job.confidential() ? "A confidential job in " + l.ctx.member().workspaceName() + " needs your decision." : text;
    ObjectNode detail = Json.obj().put("kind", "org_job").put("workspaceId", l.ws().toString()).put("jobId", l.job.id().toString())
        .put("stageRunId", run.id().toString()).put("gate", true).put("reasonRequired", true);
    try {
      notifications.ifAvailable(bus -> bus.raise(NotificationKind.PERMISSION_REQUEST, null,
          new NotificationContext(userId, body, detail, null, null, null, GATE_ASK_FOR)));
    } catch (RuntimeException e) {
      log.warn("Could not raise a gate notification", e);
    }
  }

  /** Once a gate is decided on the job page, its ask in the inbox and on the phones is filed away. */
  private void closeAsks(Run run) {
    if (run.assigneeUserId() == null) return;
    String id = run.id().toString();
    try {
      notifications.ifAvailable(bus -> bus.list(run.assigneeUserId(), false).stream()
          .filter(n -> n.open() && n.context() != null && n.context().path("gate").asBoolean(false)
              && id.equals(n.context().path("stageRunId").asText(null)))
          .forEach(n -> bus.closeOpen(n.id(), "Decided on the job page")));
    } catch (RuntimeException e) {
      log.warn("Could not close a gate notification", e);
    }
  }

  private void requireManager(Loaded l, boolean posterMay) {
    if (l.ctx.role() == WorkspaceRole.OWNER) return;
    if (eyes(l).level == ViewLevel.NONE) throw new NotFoundException("Job", l.job.id());
    if (posterMay && l.ctx.userId().equals(l.job.postedByUserId())) return;
    OrgSnapshot snapshot = l.snapshot();
    Effective effective = access.effective(snapshot, l.ws(), l.ctx.userId());
    for (Run r : store.runs(l.ws(), l.job.id())) {
      if (effective.coversUnit(Permissions.JOB_MANAGE_SCOPE, snapshot, r.unitId())) return;
    }
    throw new PermissionDeniedException(Permissions.JOB_MANAGE_SCOPE, "org");
  }

  private Seat postingSeat(OrgGuard.Ctx ctx, OrgSnapshot snapshot, UUID chosen) {
    List<Seat> mine = snapshot.seatsHeldBy(ctx.userId());
    if (chosen != null) {
      return mine.stream().filter(s -> s.id().equals(chosen)).findFirst()
          .orElseThrow(() -> new ValidationException("You do not hold that seat."));
    }
    if (mine.size() == 1) return mine.get(0);
    if (mine.isEmpty()) {
      if (ctx.role() == WorkspaceRole.OWNER) return null;
      throw new ValidationException("You need a seat to post a job.");
    }
    throw new ValidationException("Choose which of your seats you are posting from.");
  }

  /** Who may start a blueprint: see {@link BlueprintUseCase}; repeated here over the same snapshot. */
  boolean mayStart(OrgGuard.Ctx ctx, OrgSnapshot snapshot, Effective effective, Blueprint bp) {
    if (bp.archived() || bp.currentVersion() == null) return false;
    if (ctx.role() == WorkspaceRole.OWNER) return true;
    if (!effective.holds(Permissions.JOB_POST)) return false;
    JsonNode rule = bp.startRule();
    if (rule.path("everyoneInScope").asBoolean(false)) return true;
    Set<UUID> positions = new HashSet<>();
    Set<UUID> units = new HashSet<>();
    for (Seat s : snapshot.seatsHeldBy(ctx.userId())) {
      positions.add(s.positionId());
      Unit u = snapshot.units().get(s.unitId());
      for (Unit other : snapshot.units().values()) if (u != null && OrgTreeRules.inSubtree(u.path(), other.path())) units.add(other.id());
    }
    for (UUID p : BlueprintCodec.uuids(rule.path("positions"))) if (positions.contains(p)) return true;
    for (UUID u : BlueprintCodec.uuids(rule.path("units"))) if (units.contains(u)) return true;
    return false;
  }

  private void throttle(String what, OrgGuard.Ctx ctx, int perHour) {
    Instant now = Instant.now();
    Deque<Instant> window = recent.computeIfAbsent(what + ":" + ctx.workspaceId() + ":" + ctx.userId(), k -> new ArrayDeque<>());
    synchronized (window) {
      while (!window.isEmpty() && window.peekFirst().isBefore(now.minusSeconds(3600))) window.pollFirst();
      if (window.size() >= perHour) throw new RateLimitedException("Too many " + (what.equals("post") ? "jobs posted" : "actions") + " in the last hour. Try again later.");
      window.addLast(now);
    }
  }

  // ══════════════════════════════════════════════════════════════════════════
  // The job page
  // ══════════════════════════════════════════════════════════════════════════

  /** What the caller may see of a job, and the facts that decided it. */
  private final class Eyes {
    ViewLevel level;
    Effective effective;
    JobFacts facts;
    List<Run> runs;
  }

  private Eyes eyes(Loaded l) {
    UUID ws = l.ws();
    Eyes e = new Eyes();
    e.runs = store.runs(ws, l.job.id());
    e.facts = facts(ws, l.job, e.runs, store.participants(ws, l.job.id()));
    JobFacts parent = null;
    if (l.job.parentJobId() != null) {
      Job p = store.job(ws, l.job.parentJobId()).orElse(null);
      if (p != null) parent = facts(ws, p, store.runs(ws, p.id()), store.participants(ws, p.id()));
    }
    List<JobFacts> children = new ArrayList<>();
    for (Job c : store.children(ws, l.job.id())) children.add(facts(ws, c, store.runs(ws, c.id()), store.participants(ws, c.id())));
    OrgSnapshot snapshot = l.snapshot();
    e.effective = access.effective(snapshot, ws, l.ctx.userId());
    e.level = OrgVisibility.viewLevel(snapshot, e.effective, e.facts, parent, children);
    return e;
  }

  private JobFacts facts(UUID ws, Job job, List<Run> runs, List<JobStore.Participant> participants) {
    Set<UUID> people = new HashSet<>();
    for (var p : participants) people.add(p.userId());
    List<StageFact> stages = new ArrayList<>();
    List<QueuedClaim> queued = new ArrayList<>();
    for (Run r : runs) {
      stages.add(new StageFact(r.nodeId(), r.unitId(), r.seatId(), r.assigneeUserId(), r.status()));
      if ("queued".equals(r.status()) && r.queue() != null && r.queue().isObject()) {
        queued.add(new QueuedClaim(FieldValues.uuid(r.queue().path("unitId").asText(null)), r.queue().path("includeBelow").asBoolean(false),
            new HashSet<>(BlueprintCodec.uuids(r.queue().path("positionIds")))));
      }
    }
    return new JobFacts(job.id(), job.parentJobId(), job.confidential(), job.postedByUserId(), job.postedFromSeatId(), people, stages, queued);
  }

  private JobView view(Access who, OrgGuard.Ctx ctx, UUID jobId) {
    UUID ws = ctx.workspaceId();
    Job job = store.job(ws, jobId).orElseThrow(() -> new NotFoundException("Job", jobId));
    Blueprint bp = blueprints.blueprint(ws, job.blueprintId()).orElseThrow();
    Version version = blueprints.version(ws, bp.id(), job.blueprintVersion()).orElseThrow();
    Loaded l = new Loaded(ctx, job, bp, version);
    Eyes eyes = eyes(l);
    if (eyes.level == ViewLevel.NONE) throw new NotFoundException("Job", jobId);
    if (job.confidential() && !store.viewedToday(ws, jobId, ctx.userId())) {
      store.addEvent(ws, jobId, ctx.userId(), ctx.actorName(), "viewed", null, Json.obj());
    }
    boolean full = eyes.level == ViewLevel.FULL;
    boolean progress = eyes.level.atLeast(ViewLevel.PROGRESS);
    OrgSnapshot snapshot = l.snapshot();
    Map<UUID, String> unitNames = new HashMap<>();
    for (Unit u : snapshot.units().values()) unitNames.put(u.id(), u.name());

    // Fields: every definition by key, and who may see the restricted ones.
    Map<String, Field> defs = new LinkedHashMap<>();
    for (Field f : l.startForm) defs.put(f.key(), f);
    for (BlueprintGraph.Node n : l.graph.nodes()) {
      if (n.kind() == NodeKind.STAGE) for (Field f : BlueprintCodec.stage(n).returns()) defs.putIfAbsent(f.key(), f);
    }
    for (Field f : l.handBackFields) defs.putIfAbsent(f.key(), f);
    // A field restricted anywhere stays restricted wherever else it is listed.
    for (Field f : l.handBackFields) if (!f.onlyStages().isEmpty()) defs.put(f.key(), f);
    Map<String, UUID> enteredBy = new HashMap<>();
    for (Field f : l.startForm) enteredBy.put(f.key(), job.postedByUserId());
    for (Run r : eyes.runs) {
      if ("done".equals(r.status()) && r.returns() != null) r.returns().fieldNames().forEachRemaining(k -> enteredBy.put(k, r.assigneeUserId()));
    }
    java.util.function.Predicate<String> visible = key -> {
      Field f = defs.get(key);
      if (f == null || f.onlyStages().isEmpty()) return true;
      return OrgVisibility.fieldVisible(eyes.effective, eyes.facts, new FieldFact(key, new HashSet<>(f.onlyStages()), enteredBy.get(key)));
    };

    ObjectNode startValues = filter(job.startValues(), visible);
    ObjectNode record = filter(job.record(), visible);
    List<Field> startForm = new ArrayList<>();
    for (Field f : l.startForm) if (visible.test(f.key())) startForm.add(f);

    Set<UUID> active = new HashSet<>();
    for (var m : directory.members(ws)) if (m.active()) active.add(m.userId());
    Map<UUID, String> profileNames = new HashMap<>();
    for (Profile p : org.profiles(ws)) profileNames.put(p.userId(), p.displayName());
    Map<UUID, Seat> seatsById = new HashMap<>();
    for (Seat s : org.seats(ws)) seatsById.put(s.id(), s);
    Map<UUID, Job> childByRun = new HashMap<>();
    for (Job c : store.children(ws, jobId)) if (c.parentStageRunId() != null) childByRun.put(c.parentStageRunId(), c);
    List<StageView> stages = new ArrayList<>();
    if (progress) {
      for (Run r : eyes.runs) stages.add(stageView(l, r, ctx, full, visible, unitNames, job, childByRun, active, profileNames, seatsById));
    } else {
      for (Run r : eyes.runs) {
        if (ctx.userId().equals(r.assigneeUserId()) && r.open()) stages.add(stageView(l, r, ctx, false, visible, unitNames, job, childByRun, active, profileNames, seatsById));
      }
    }
    List<HandBackField> handBack = new ArrayList<>();
    if (progress) {
      for (Field f : l.handBackFields) {
        if (!visible.test(f.key())) continue;
        JsonNode value = job.record().get(f.key());
        handBack.add(new HandBackField(f.key(), f.label(), f.type(), f.required(), value, value == null ? null : filledBy(eyes.runs, f.key())));
      }
    }
    List<EventView> events = new ArrayList<>();
    List<CommentView> comments = new ArrayList<>();
    List<FileView> files = new ArrayList<>();
    List<ParticipantView> participants = new ArrayList<>();
    if (full) {
      for (var ev : store.events(ws, jobId)) events.add(new EventView(ev.at(), named(active, ev.actorUserId(), ev.actorName()), ev.kind(), ev.stageRunId(), ev.payload()));
      for (var c : store.comments(ws, jobId)) comments.add(new CommentView(c.id(), named(active, c.authorUserId(), c.authorName()), c.body(), c.createdAt(), c.stageRunId()));
      for (var a : store.attachments(ws, jobId)) files.add(new FileView(a.fileId(), a.filename(), a.contentType(), a.sizeBytes(), a.addedByName(), a.addedAt()));
      Map<UUID, String> names = new HashMap<>();
      for (Profile p : org.profiles(ws)) names.put(p.userId(), p.displayName());
      for (var p : store.participants(ws, jobId)) participants.add(new ParticipantView(p.userId(), names.getOrDefault(p.userId(), "Member"), p.reason()));
    }
    List<JobLink> children = new ArrayList<>();
    if (progress) {
      for (Job c : store.children(ws, jobId)) {
        JobFacts cf = facts(ws, c, store.runs(ws, c.id()), store.participants(ws, c.id()));
        if (OrgVisibility.viewLevel(snapshot, eyes.effective, cf, eyes.facts, List.of()).listed()) {
          children.add(new JobLink(c.id(), c.numberText(), c.title(), c.status()));
        }
      }
    }
    JobLink parent = null;
    if (job.parentJobId() != null) {
      Job p = store.job(ws, job.parentJobId()).orElse(null);
      if (p != null) parent = new JobLink(p.id(), p.numberText(), p.title(), p.status());
    }
    List<String> jobActions = new ArrayList<>();
    if (job.open()) {
      boolean poster = ctx.userId().equals(job.postedByUserId());
      if (poster || managerOf(eyes, snapshot, ctx)) jobActions.add("cancel");
      if (poster && l.tokens.awaitingPoster()) jobActions.add("resend");
      if (full) jobActions.add("comment");
    }
    PersonRef posterRef = new PersonRef(job.postedByUserId(), named(active, job.postedByUserId(), job.postedByName()), job.postedFromSeatId());
    return new JobView(eyes.level.name().toLowerCase(java.util.Locale.ROOT), job.id(), job.numberText(), job.title(), job.brief(),
        job.priority(), job.wantedBy(), job.status(), job.confidential(), new BlueprintRef(bp.id(), bp.name(), job.blueprintVersion(), bp.kind()),
        posterRef, job.createdAt(), job.closedAt(), job.reworkCount(), job.closedReason(), full ? job.closedNote() : null,
        l.tokens.awaitingPoster(), startForm, startValues, full || progress ? record : Json.obj(), stages, handBack, events, comments,
        files, participants, children, parent, jobActions,
        progress && job.open() ? clocks.likelyLate(ws, job, l.graph, eyes.runs, clocks.now()).orElse(null) : null,
        progress && "done".equals(job.status()) ? report(l, eyes, handBack, files, full, active) : null);
  }

  private Report report(Loaded l, Eyes eyes, List<HandBackField> handBack, List<FileView> files, boolean full, Set<UUID> active) {
    UUID ws = l.ws();
    int filled = (int) handBack.stream().filter(h -> h.value() != null && !h.value().isNull()).count();
    List<GateDecision> gates = new ArrayList<>();
    if (full) {
      for (var ev : store.events(ws, l.job.id())) {
        if (!"gate_decided".equals(ev.kind())) continue;
        gates.add(new GateDecision(ev.payload().path("stage").asText(""), ev.payload().path("decision").asText(""),
            ev.payload().path("comment").asText(""), named(active, ev.actorUserId(), ev.actorName()), ev.at()));
      }
    }
    Map<String, long[]> time = new LinkedHashMap<>();
    Map<String, List<String>> by = new LinkedHashMap<>();
    for (Run r : eyes.runs) {
      if (!"done".equals(r.status()) || r.doneAt() == null || r.enteredAt() == null) continue;
      long[] t = time.computeIfAbsent(r.nodeLabel(), k -> new long[2]);
      t[0]++;
      t[1] += Math.max(0, java.time.Duration.between(r.enteredAt(), r.doneAt()).getSeconds());
      String who = named(active, r.assigneeUserId(), r.assigneeName());
      List<String> names = by.computeIfAbsent(r.nodeLabel(), k -> new ArrayList<>());
      if (who != null && !who.isBlank() && !names.contains(who)) names.add(who);
    }
    List<StageTime> stages = new ArrayList<>();
    time.forEach((k, t) -> stages.add(new StageTime(k, (int) t[0], t[1], by.getOrDefault(k, List.of()))));
    long total = l.job.closedAt() == null ? 0 : Math.max(0, java.time.Duration.between(l.job.createdAt(), l.job.closedAt()).getSeconds());
    DraftSummary summary = org.settings(ws).filter(OrgRecords.Settings::agentsMayRead).isPresent() && !l.job.confidential()
        ? new DraftSummary(summaryText(l, filled, handBack.size(), stages.size(), total), true) : null;
    return new Report(handBack, filled, handBack.size(), gates, stages, total, l.job.reworkCount(), full ? files : List.of(), summary);
  }

  /** Plain text from the job's own numbers: no model writes it, and it is built each time it is asked for. */
  private static String summaryText(Loaded l, int filled, int total, int stages, long seconds) {
    long hours = seconds / 3600;
    String took = hours >= 48 ? (hours / 24) + " days" : hours >= 1 ? hours + " hours" : "under an hour";
    return l.job.numberText() + " " + l.job.title() + " went through " + stages + (stages == 1 ? " stage" : " stages") + " in " + took
        + (l.job.reworkCount() == 0 ? " with no rework" : " with " + l.job.reworkCount() + " rework")
        + ", and handed back " + filled + " of " + total + " fields.";
  }

  /** The line added to the "handed back" notice: counts only, from the visible facts of the job. */
  private String reportLine(Loaded l) {
    List<Field> fields = l.handBackFields.stream().filter(f -> f.onlyStages().isEmpty()).toList();
    int filled = 0;
    for (Field f : fields) if (l.record.has(f.key()) && !l.record.get(f.key()).isNull()) filled++;
    int stages = (int) store.runs(l.ws(), l.job.id()).stream().filter(r -> "done".equals(r.status())).map(Run::nodeId).distinct().count();
    return " · " + filled + " of " + fields.size() + " fields filled, " + stages + (stages == 1 ? " stage" : " stages")
        + (l.rework == 0 ? "" : ", " + l.rework + " rework");
  }

  /** A person who has left the organization shows as "Rahul Singh (left)": the name it knew them by, kept on the history. */
  private static String named(Set<UUID> active, UUID userId, String name) {
    if (name == null || "Jizza".equals(name) || userId != null && active.contains(userId)) return name;
    return userId == null && name.isBlank() ? name : name + " (left)";
  }

  private boolean managerOf(Eyes eyes, OrgSnapshot snapshot, OrgGuard.Ctx ctx) {
    if (ctx.role() == WorkspaceRole.OWNER) return true;
    for (Run r : eyes.runs) if (eyes.effective.coversUnit(Permissions.JOB_MANAGE_SCOPE, snapshot, r.unitId())) return true;
    return false;
  }

  private StageView stageView(Loaded l, Run r, OrgGuard.Ctx ctx, boolean full, java.util.function.Predicate<String> visible,
                              Map<UUID, String> unitNames, Job job, Map<UUID, Job> childByRun, Set<UUID> active, Map<UUID, String> names,
                              Map<UUID, Seat> seatsById) {
    Job childJob = childByRun.get(r.id());
    boolean waitingOnChild = childJob != null && childJob.open();
    BlueprintGraph.Node node = l.graph.byId().get(r.nodeId());
    BlueprintCodec.StageSpec spec = node == null ? null : BlueprintCodec.stage(node);
    List<String> actions = new ArrayList<>();
    boolean mine = ctx.userId().equals(r.assigneeUserId());
    if (job.open() && !l.tokens.awaitingPoster() && waitingOnChild) {
      // The stage finishes when its child job is handed back; nobody acts on it meanwhile.
    } else if (job.open() && !l.tokens.awaitingPoster()) {
      if ("waiting".equals(r.status()) && mine) actions.add("start");
      if (("waiting".equals(r.status()) || "active".equals(r.status())) && mine) {
        if (r.gate()) {
          actions.add("decide");
        } else {
          actions.add("hand_back");
          actions.add("save_draft");
        }
        if (spec != null && !spec.sendBackTo().isEmpty()) actions.add("send_back");
        actions.add("ask_help");
        if (r.queue() != null && !r.queue().isNull() && "waiting".equals(r.status())) actions.add("release");
        if (spec != null && spec.teamBlueprintId() != null && !r.gate()) actions.add("open_child");
        if (!r.gate() && "adhoc".equals(l.bp.kind())) actions.add("pass_on");
      }
      if ("queued".equals(r.status()) && claimSeat(l, r, l.snapshot()) != null) actions.add("claim");
    }
    JsonNode returns = null;
    if (full && r.returns() != null) returns = filter(r.returns(), visible);
    List<Field> fields = spec == null || r.gate() ? List.of() : spec.returns().stream().filter(f -> visible.test(f.key())).toList();
    List<String> sendBack = spec == null ? List.of() : spec.sendBackTo();
    String badge = null;
    if (r.actingForUserId() != null) {
      badge = "acting for " + names.getOrDefault(r.actingForUserId(), "the holder");
    } else if (r.intendedSeatId() != null) {
      Seat meant = seatsById.get(r.intendedSeatId());
      badge = "vacant seat" + (meant == null || meant.plannedHolderName() == null ? "" : " for " + meant.plannedHolderName());
    }
    return new StageView(r.id(), r.nodeId(), r.nodeLabel(), r.nodeKind(), r.attempt(), r.status(), r.unitId(), unitNames.get(r.unitId()),
        r.seatId(), r.assigneeUserId(), named(active, r.assigneeUserId(), r.assigneeName()), badge, r.enteredAt(), r.startedAt(), r.dueAt(), r.doneAt(), "queued".equals(r.status()),
        returns, r.returnsDraft(), full && spec != null ? spec.needs() : List.of(), full || mine ? fields : List.of(), sendBack, actions,
        childJob == null || !full ? null : new JobLink(childJob.id(), childJob.numberText(), childJob.title(), childJob.status()),
        childJob == null ? 0 : childJob.reworkCount(), full || mine ? r.handoverNote() : null);
  }

  private static String filledBy(List<Run> runs, String key) {
    String by = null;
    for (Run r : runs) if ("done".equals(r.status()) && r.returns() != null && r.returns().has(key)) by = r.assigneeName();
    return by;
  }

  private static ObjectNode filter(JsonNode values, java.util.function.Predicate<String> visible) {
    ObjectNode out = Json.obj();
    if (values != null && values.isObject()) {
      values.fields().forEachRemaining(e -> {
        if (visible.test(e.getKey())) out.set(e.getKey(), e.getValue());
      });
    }
    return out;
  }
}
