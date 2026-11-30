package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.BlueprintGraph;
import com.jizza.engine.api.blueprint.BlueprintStore;
import com.jizza.engine.api.blueprint.JobStore;
import com.jizza.engine.api.blueprint.JobStore.Job;
import com.jizza.engine.api.blueprint.JobStore.Run;
import com.jizza.engine.api.blueprint.NodeKind;
import com.jizza.engine.api.blueprint.WorkCalendar;
import com.jizza.engine.api.blueprint.WorkingClock;
import com.jizza.engine.api.blueprint.WorkingClock.Clock;
import com.jizza.engine.api.blueprint.WorkingClock.Points;
import com.jizza.engine.api.blueprint.WorkingClock.Schedule;
import com.jizza.engine.api.enums.NotificationKind;
import com.jizza.engine.api.notification.NotificationBus;
import com.jizza.engine.api.notification.NotificationContext;
import com.jizza.engine.api.organization.OrgRecords;
import com.jizza.engine.api.organization.OrgRecords.Profile;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Due times, notices and the "likely late" estimate (spec 2.9, 5.5, 5.6). Everything here is deterministic:
 * the pure {@link WorkingClock} decides every time, from the account's calendar, its holidays and the
 * stage's clock. A notice is sent once per attempt, and a notice for someone who is away goes to their
 * stand-in, else to the seat they report to.
 */
@Service
public class OrgClockService {

  private static final Logger log = LoggerFactory.getLogger(OrgClockService.class);
  private static final int BATCH = 200;
  private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM HH:mm");

  private final OrgStore org;
  private final JobStore jobs;
  private final BlueprintStore blueprints;
  private final OrgAccess access;
  private final ObjectProvider<NotificationBus> notifications;
  private final ObjectProvider<java.time.Clock> clock;

  public OrgClockService(OrgStore org, JobStore jobs, BlueprintStore blueprints, OrgAccess access,
                         ObjectProvider<NotificationBus> notifications, ObjectProvider<java.time.Clock> clock) {
    this.clock = clock;
    this.org = org;
    this.jobs = jobs;
    this.blueprints = blueprints;
    this.access = access;
    this.notifications = notifications;
  }

  /** The current time; a test may supply a {@link java.time.Clock} bean to move it. */
  public Instant now() {
    return clock.getIfAvailable(java.time.Clock::systemUTC).instant();
  }

  /** Today's date in the organization's time zone. */
  public LocalDate today(UUID ws) {
    return now().atZone(calendar(ws).zone()).toLocalDate();
  }

  // ── Calendar and points ───────────────────────────────────────────────────

  public WorkCalendar calendar(UUID ws) {
    Set<LocalDate> holidays = new HashSet<>();
    for (OrgRecords.Holiday h : org.holidays(ws)) holidays.add(h.day());
    return WorkCalendar.of(org.settings(ws).map(OrgRecords.Settings::calendar).orElse(null), holidays);
  }

  public Points points(UUID ws) {
    return Points.of(org.settings(ws).map(OrgRecords.Settings::escalation).orElse(null));
  }

  // ── Scheduling ────────────────────────────────────────────────────────────

  /** Sets the due time and the next notice time of a stage run that has just been entered. */
  @Transactional
  public void schedule(UUID ws, Job job, Run run, BlueprintGraph.Node node, JsonNode record) {
    schedule(ws, job, run, node, record, calendar(ws), points(ws), jobs.noticesSent(ws, run.id()));
  }

  private Optional<Schedule> compute(Job job, Run run, BlueprintGraph.Node node, JsonNode record, WorkCalendar cal, Points points) {
    if (node == null || node.kind() != NodeKind.STAGE && node.kind() != NodeKind.GATE) return Optional.empty();
    Optional<Clock> clock = Clock.parse(node.config().path("clock"));
    if (clock.isEmpty()) return Optional.empty();
    LocalDate date = null;
    if (clock.get().kind() == WorkingClock.Kind.BY_DATE) date = dateField(job, record, clock.get().field());
    return WorkingClock.schedule(clock.get(), job.priority(), run.enteredAt(), date, cal, points);
  }

  private static LocalDate dateField(Job job, JsonNode record, String field) {
    if (field == null) return null;
    if ("wanted_by".equals(field)) return job.wantedBy();
    for (JsonNode source : new JsonNode[] {record, job.startValues()}) {
      if (source != null && source.hasNonNull(field)) {
        try {
          return LocalDate.parse(source.get(field).asText());
        } catch (RuntimeException e) {
          return null;
        }
      }
    }
    return null;
  }

  private void schedule(UUID ws, Job job, Run run, BlueprintGraph.Node node, JsonNode record, WorkCalendar cal, Points points, Set<String> sent) {
    Optional<Schedule> s = compute(job, run, node, record, cal, points);
    if (s.isEmpty()) {
      jobs.setClock(ws, run.id(), null, null);
      return;
    }
    jobs.setClock(ws, run.id(), s.get().due(), s.get().next(sent, "queued".equals(run.status())).orElse(null));
  }

  /** After a stage moves between a queue and a person: the next notice depends on which of the two it is. */
  @Transactional
  public void refresh(UUID ws, UUID runId) {
    Run run = jobs.run(ws, runId).orElse(null);
    if (run == null || !run.open()) return;
    JobAndGraph jg = load(ws, run.jobId());
    if (jg == null) return;
    schedule(ws, jg.job, run, jg.graph.byId().get(run.nodeId()), jg.job.record(), calendar(ws), points(ws), jobs.noticesSent(ws, runId));
  }

  /** After a calendar, holiday or notice-point change: new due and notice times for every open stage; sent notices stay sent. */
  @Transactional
  public void recomputeAll(UUID ws) {
    WorkCalendar cal = calendar(ws);
    Points points = points(ws);
    Map<UUID, JobAndGraph> cache = new HashMap<>();
    for (Run run : jobs.openRuns(ws)) {
      JobAndGraph jg = cache.computeIfAbsent(run.jobId(), id -> load(ws, id));
      if (jg == null) continue;
      schedule(ws, jg.job, run, jg.graph.byId().get(run.nodeId()), jg.job.record(), cal, points, jobs.noticesSent(ws, run.id()));
    }
  }

  private record JobAndGraph(Job job, BlueprintGraph graph) {}

  private JobAndGraph load(UUID ws, UUID jobId) {
    Job job = jobs.job(ws, jobId).filter(Job::open).orElse(null);
    if (job == null) return null;
    var version = blueprints.version(ws, job.blueprintId(), job.blueprintVersion()).orElse(null);
    return version == null ? null : new JobAndGraph(job, BlueprintCodec.graph(version.graph()));
  }

  // ── The clock job ─────────────────────────────────────────────────────────

  /** Sends every notice whose time has passed, once; returns how many were sent. */
  @Transactional
  public int tick(Instant now) {
    return tick(now, null);
  }

  /** The same for one account only (the job itself reads every account). */
  @Transactional
  public int tick(Instant now, UUID onlyWorkspace) {
    int sent = 0;
    Map<UUID, WorkCalendar> calendars = new HashMap<>();
    Map<UUID, Points> pointsByWs = new HashMap<>();
    Map<UUID, JobAndGraph> cache = new HashMap<>();
    for (Run run : onlyWorkspace == null ? jobs.dueForNotice(now, BATCH) : jobs.dueForNotice(onlyWorkspace, now, BATCH)) {
      try {
        UUID ws = run.workspaceId();
        WorkCalendar cal = calendars.computeIfAbsent(ws, this::calendar);
        Points points = pointsByWs.computeIfAbsent(ws, this::points);
        JobAndGraph jg = cache.computeIfAbsent(run.jobId(), id -> load(ws, id));
        if (jg == null) {
          jobs.setClock(ws, run.id(), run.dueAt(), null);
          continue;
        }
        sent += process(run, jg, cal, points, now);
      } catch (RuntimeException e) {
        log.warn("Could not process the clock of a stage run", e);
      }
    }
    return sent;
  }

  @Transactional
  public int tick() {
    return tick(now());
  }

  private int process(Run run, JobAndGraph jg, WorkCalendar cal, Points points, Instant now) {
    UUID ws = run.workspaceId();
    BlueprintGraph.Node node = jg.graph.byId().get(run.nodeId());
    Optional<Schedule> schedule = compute(jg.job, run, node, jg.job.record(), cal, points);
    if (schedule.isEmpty()) {
      jobs.setClock(ws, run.id(), null, null);
      return 0;
    }
    Schedule s = schedule.get();
    boolean queued = "queued".equals(run.status());
    Set<String> sent = new LinkedHashSet<>(jobs.noticesSent(ws, run.id()));
    OrgSnapshot snapshot = access.snapshot(ws);
    Map<UUID, Profile> profiles = new HashMap<>();
    for (Profile p : org.profiles(ws)) profiles.put(p.userId(), p);
    LocalDate today = now.atZone(cal.zone()).toLocalDate();
    int count = 0;
    String[] keys = {queued ? "queue" : "reminder", "past_due", "up"};
    Instant[] times = {queued ? s.queueAt() : s.reminderAt(), s.pastDueAt(), s.upAt()};
    for (int i = 0; i < keys.length; i++) {
      if (sent.contains(keys[i]) || times[i].isAfter(now)) continue;
      sent.add(keys[i]);
      jobs.noticeSent(ws, run.id(), keys[i], s.next(sent, queued).orElse(null));
      count += tell(ws, jg.job, run, keys[i], s, snapshot, profiles, today, cal.zone());
    }
    jobs.setClock(ws, run.id(), s.due(), s.next(sent, queued).orElse(null));
    return count;
  }

  // ── Who is told ───────────────────────────────────────────────────────────

  private int tell(UUID ws, Job job, Run run, String notice, Schedule s, OrgSnapshot snapshot, Map<UUID, Profile> profiles,
                   LocalDate today, ZoneId zone) {
    Seat holderSeat = run.seatId() == null ? null : snapshot.seats().get(run.seatId());
    UUID to;
    String text;
    String stage = job.numberText() + " " + job.title() + " · " + run.nodeLabel();
    switch (notice) {
      case "queue" -> {
        to = headOf(snapshot, run.unitId(), null);
        text = "Nobody has taken this yet: " + stage + " has waited a quarter of its time in the queue.";
      }
      case "reminder" -> {
        to = run.assigneeUserId();
        text = "Reminder: " + stage + " is due " + WHEN.format(s.due().atZone(zone)) + ".";
      }
      case "past_due" -> {
        to = holderSeat == null ? headOf(snapshot, run.unitId(), null) : reportsTo(snapshot, holderSeat);
        text = "Past due: " + stage + (run.assigneeName() == null ? "" : " (with " + run.assigneeName() + ")") + ".";
      }
      default -> {
        Unit unit = snapshot.units().get(run.unitId());
        to = headOf(snapshot, unit == null ? null : unit.parentId() != null ? unit.parentId() : unit.id(), null);
        text = "Still open well past its time: " + stage + (run.assigneeName() == null ? "" : " (with " + run.assigneeName() + ")") + ".";
      }
    }
    UUID recipient = awayAdjusted(snapshot, profiles, today, to, run, notice);
    if (recipient == null) {
      jobs.addEvent(ws, job.id(), null, "Jizza", "notice_skipped", run.id(), Json.obj().put("notice", notice).put("stage", run.nodeLabel()));
      return 0;
    }
    jobs.addEvent(ws, job.id(), null, "Jizza", "notice_sent", run.id(), Json.obj().put("notice", notice).put("stage", run.nodeLabel())
        .put("to", nameOf(snapshot, profiles, recipient)));
    String body = job.confidential() ? "A confidential job needs your attention." : text;
    ObjectNode detail = Json.obj().put("kind", "org_job").put("workspaceId", ws.toString()).put("jobId", job.id().toString())
        .put("stageRunId", run.id().toString()).put("notice", notice);
    try {
      notifications.ifAvailable(bus -> bus.raise(NotificationKind.INFO, null, new NotificationContext(recipient, body, detail, null, null, null, null)));
    } catch (RuntimeException e) {
      log.warn("Could not raise a clock notice", e);
    }
    return 1;
  }

  /** A person who is away is replaced by their stand-in, else by the seat they report to (spec 2.9). */
  private UUID awayAdjusted(OrgSnapshot snapshot, Map<UUID, Profile> profiles, LocalDate today, UUID user, Run run, String notice) {
    UUID current = user;
    for (int hops = 0; current != null && hops < 5; hops++) {
      Profile p = profiles.get(current);
      boolean away = p != null && p.awayFrom() != null && !today.isBefore(p.awayFrom()) && (p.awayTo() == null || !today.isAfter(p.awayTo()));
      if (!away) return current;
      if (p.standInUserId() != null && !p.standInUserId().equals(current)) {
        current = p.standInUserId();
        continue;
      }
      Seat held = snapshot.seatsHeldBy(current).stream().findFirst().orElse(null);
      Seat boss = held == null ? null : reportsToSeat(snapshot, held);
      current = boss == null ? null : boss.holderUserId();
    }
    return current;
  }

  private static UUID headOf(OrgSnapshot snapshot, UUID unitId, UUID skipSeat) {
    UUID at = unitId;
    for (int i = 0; at != null && i < 64; i++) {
      Unit unit = snapshot.units().get(at);
      if (unit == null) return null;
      Seat head = unit.headSeatId() == null ? null : snapshot.seats().get(unit.headSeatId());
      if (head != null && head.holderUserId() != null && !head.id().equals(skipSeat)) return head.holderUserId();
      at = unit.parentId();
    }
    return null;
  }

  private static UUID reportsTo(OrgSnapshot snapshot, Seat seat) {
    Seat boss = reportsToSeat(snapshot, seat);
    return boss == null ? null : boss.holderUserId();
  }

  private static Seat reportsToSeat(OrgSnapshot snapshot, Seat seat) {
    if (seat.reportsToSeatId() != null && snapshot.seats().containsKey(seat.reportsToSeatId())) return snapshot.seats().get(seat.reportsToSeatId());
    Unit unit = snapshot.units().get(seat.unitId());
    while (unit != null) {
      Seat head = unit.headSeatId() == null ? null : snapshot.seats().get(unit.headSeatId());
      if (head != null && !head.id().equals(seat.id()) && head.holderUserId() != null) return head;
      unit = unit.parentId() == null ? null : snapshot.units().get(unit.parentId());
    }
    return null;
  }

  private static String nameOf(OrgSnapshot snapshot, Map<UUID, Profile> profiles, UUID user) {
    Profile p = profiles.get(user);
    if (p != null && p.displayName() != null) return p.displayName();
    return snapshot.seatsHeldBy(user).stream().map(Seat::holderName).filter(n -> n != null).findFirst().orElse("a member");
  }

  // ── Likely late (spec 2.9) ────────────────────────────────────────────────

  /** What a job still needs, from its open stages and the clocks of those not reached; never changes routing. */
  public record Likely(double workingDays, Instant likelyDoneAt, Double lateByWorkingDays, List<String> path) {}

  public Optional<Likely> likelyLate(UUID ws, Job job, BlueprintGraph graph, List<Run> runs, Instant now) {
    if (!job.open()) return Optional.empty();
    WorkCalendar cal = calendar(ws);
    Map<String, Duration> remaining = new HashMap<>();
    Map<String, Run> latest = new HashMap<>();
    for (Run r : runs) {
      Run known = latest.get(r.nodeId());
      if (known == null || r.attempt() > known.attempt()) latest.put(r.nodeId(), r);
    }
    for (Run r : latest.values()) {
      if ("done".equals(r.status()) || "skipped".equals(r.status())) remaining.put(r.nodeId(), Duration.ZERO);
      else if (r.open() && r.dueAt() != null) remaining.put(r.nodeId(), r.dueAt().isAfter(now) ? WorkingClock.elapsedWorking(now, r.dueAt(), cal) : Duration.ZERO);
    }
    var estimate = WorkingClock.longestPath(graph, job.priority(), cal, remaining);
    if (estimate.length().isZero()) return Optional.empty();
    Instant done = WorkingClock.addWorking(now, estimate.length(), cal);
    Double late = null;
    if (job.wantedBy() != null) {
      Instant wanted = WorkingClock.dueByDate(job.wantedBy(), 0, cal);
      if (done.isAfter(wanted)) late = WorkingClock.workingDays(WorkingClock.elapsedWorking(wanted, done, cal), cal);
    }
    return Optional.of(new Likely(WorkingClock.workingDays(estimate.length(), cal), done, late, estimate.path()));
  }

  /** The estimate a blueprint shows before posting: the longest path of clocks from Start to the end. */
  public WorkingClock.Estimate routeEstimate(UUID ws, BlueprintGraph graph, String priority) {
    return WorkingClock.longestPath(graph, priority, calendar(ws), Map.of());
  }

  public double workingDays(UUID ws, Duration d) {
    return WorkingClock.workingDays(d, calendar(ws));
  }
}
