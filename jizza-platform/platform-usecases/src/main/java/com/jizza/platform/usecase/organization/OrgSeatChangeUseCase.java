package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.blueprint.Assigner;
import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.BlueprintGraph;
import com.jizza.engine.api.blueprint.BlueprintStore;
import com.jizza.engine.api.blueprint.Field;
import com.jizza.engine.api.blueprint.JobStore;
import com.jizza.engine.api.blueprint.JobStore.Job;
import com.jizza.engine.api.blueprint.JobStore.Run;
import com.jizza.engine.api.blueprint.WorkCalendar;
import com.jizza.engine.api.blueprint.WorkingClock;
import com.jizza.engine.api.enums.NotificationKind;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.PermissionDeniedException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.notification.NotificationBus;
import com.jizza.engine.api.notification.NotificationContext;
import com.jizza.engine.api.organization.OrgRecords.Profile;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
 * Stand-ins, seat hand-over and leavers (spec 2.3, 5.7). Every change here re-evaluates the open stages of
 * the seats it touches in one transaction, with an event on each job. Who gets a stage is decided by the same
 * deterministic assignment rules as when the stage was entered, so the self-approval rule for gates holds on
 * every route; no model is involved.
 */
@Service
public class OrgSeatChangeUseCase {

  private static final Logger log = LoggerFactory.getLogger(OrgSeatChangeUseCase.class);

  private final OrgGuard guard;
  private final OrgAccess access;
  private final OrgStore org;
  private final JobStore jobs;
  private final BlueprintStore blueprints;
  private final Assigner assigner;
  private final WorkspaceDirectory directory;
  private final OrgAssignerSnapshots snapshots;
  private final OrgClockService clocks;
  private final ObjectProvider<NotificationBus> notifications;
  private final JobTriggerStarter triggers;

  public OrgSeatChangeUseCase(OrgGuard guard, OrgAccess access, OrgStore org, JobStore jobs, BlueprintStore blueprints,
                              Assigner assigner, WorkspaceDirectory directory, OrgAssignerSnapshots snapshots,
                              OrgClockService clocks, ObjectProvider<NotificationBus> notifications,
                              JobTriggerStarter triggers) {
    this.guard = guard;
    this.access = access;
    this.org = org;
    this.jobs = jobs;
    this.blueprints = blueprints;
    this.assigner = assigner;
    this.directory = directory;
    this.snapshots = snapshots;
    this.clocks = clocks;
    this.notifications = notifications;
    this.triggers = triggers;
  }

  // ── Views ─────────────────────────────────────────────────────────────────

  public record AwayView(UUID userId, String name, LocalDate awayFrom, LocalDate awayTo, UUID standInUserId, String standInName,
                         boolean moveUnstarted) {}

  public record PreviewSeat(UUID seatId, String seat, String unit, String goesTo) {}

  public record PreviewGate(UUID jobId, String number, String stage, String movesTo) {}

  /** What a leave would do, before it is saved (spec 2.3). */
  public record Preview(String person, String standIn, List<PreviewSeat> newStagesGoTo, int couldMove, int startedStay,
                        List<PreviewGate> gatesReturning, List<String> warnings) {}

  // ── Out of office ─────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public AwayView profile(Access who, UUID userId) {
    var ctx = guard.enabled(who);
    UUID user = target(ctx, userId);
    return view(ctx.workspaceId(), user);
  }

  private AwayView view(UUID ws, UUID user) {
    Profile p = org.profile(ws, user).orElseThrow(() -> new NotFoundException("Member", user));
    String standIn = p.standInUserId() == null ? null : org.profile(ws, p.standInUserId()).map(Profile::displayName).orElse(null);
    return new AwayView(user, p.displayName(), p.awayFrom(), p.awayTo(), p.standInUserId(), standIn,
        org.awayFlags(ws, user).map(f -> f.move()).orElse(false));
  }

  private UUID target(OrgGuard.Ctx ctx, UUID userId) {
    if (userId == null || userId.equals(ctx.userId())) return ctx.userId();
    var effective = access.effective(access.snapshot(ctx.workspaceId()), ctx.workspaceId(), ctx.userId());
    if (ctx.role() != WorkspaceRole.OWNER && !effective.holds(Permissions.ORG_SEATS_MANAGE)) {
      throw new PermissionDeniedException(Permissions.ORG_SEATS_MANAGE, "org");
    }
    return userId;
  }

  private void check(UUID ws, UUID user, LocalDate from, LocalDate to, UUID standIn) {
    if (from == null && to == null) return;
    if (from == null) throw new ValidationException("Say the day the leave starts.");
    if (to != null && to.isBefore(from)) throw new ValidationException("The leave can't end before it starts.");
    if (standIn != null) {
      if (standIn.equals(user)) throw new ValidationException("A person can't stand in for themself.");
      Optional<Membership> m = directory.membership(ws, standIn).filter(Membership::active);
      if (m.isEmpty()) throw new NotFoundException("Member", standIn);
    }
  }

  /** Sets, changes or clears (both dates empty) the out-of-office dates and the stand-in. */
  @Transactional
  public AwayView setAway(Access who, UUID userId, LocalDate from, LocalDate to, UUID standIn, boolean moveUnstarted) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    UUID user = target(ctx, userId);
    org.profile(ws, user).orElseThrow(() -> new ValidationException("This person has no seat yet, so there is nothing to cover."));
    check(ws, user, from, to, standIn);
    boolean cleared = from == null;
    org.saveAway(ws, user, from, to, cleared ? null : standIn);
    org.saveAwayMove(ws, user, !cleared && moveUnstarted, false);
    guard.changed(ctx, "away_set", user.toString(), null, Json.obj().put("from", String.valueOf(from)).put("to", String.valueOf(to))
        .put("standIn", String.valueOf(standIn)).put("moveUnstarted", moveUnstarted));
    Instant now = clocks.now();
    if (cleared) {
      returnStages(ws, user);
    } else {
      applyWindow(ws, user, now);
    }
    return view(ws, user);
  }

  private boolean inWindow(Profile p, LocalDate today) {
    return p.awayFrom() != null && !today.isBefore(p.awayFrom()) && (p.awayTo() == null || !today.isAfter(p.awayTo()));
  }

  /** If the leave has begun and asked to move unstarted stages, moves them once. */
  private void applyWindow(UUID ws, UUID user, Instant now) {
    Profile p = org.profile(ws, user).orElse(null);
    if (p == null) return;
    LocalDate today = now.atZone(clocks.calendar(ws).zone()).toLocalDate();
    var flags = org.awayFlags(ws, user).orElse(new com.jizza.engine.api.organization.OrgRecords.AwayFlags(false, false));
    if (inWindow(p, today) && flags.move() && !flags.moved() && p.standInUserId() != null) {
      moveUnstarted(ws, user, null);
      org.saveAwayMove(ws, user, true, true);
    }
  }

  /** Stages the person holds and has not started go where the rules now send them: the stand-in, acting for them. */
  private int moveUnstarted(UUID ws, UUID user, Moves moves) {
    Moves m = moves == null ? new Moves() : moves;
    int moved = 0;
    for (Run run : jobs.openRunsOf(ws, user)) {
      if (!"waiting".equals(run.status()) || run.seatId() == null) continue;
      Job job = jobs.job(ws, run.jobId()).filter(Job::open).orElse(null);
      if (job == null) continue;
      Assigner.Assignment a = assignFor(ws, job, run, run.seatId());
      if (a.kind() != Assigner.Kind.PERSON || a.userId() == null || a.userId().equals(run.assigneeUserId())) continue;
      place(ws, job, run, a, null, null, "moved_to_stand_in", user, m);
      moved++;
    }
    m.tell(ws, "moved to you while someone is away");
    return moved;
  }

  /** The stand-in gives back what they have not started; started stages stay with them (spec 2.3). */
  private void returnStages(UUID ws, UUID user) {
    Map<UUID, String> names = new HashMap<>();
    for (Profile p : org.profiles(ws)) names.put(p.userId(), p.displayName());
    Moves m = new Moves();
    for (Run run : jobs.openRunsActingFor(ws, user)) {
      Job job = jobs.job(ws, run.jobId()).filter(Job::open).orElse(null);
      if (job == null) continue;
      if ("waiting".equals(run.status())) {
        String name = names.getOrDefault(user, "the holder");
        jobs.move(ws, run.id(), run.seatId(), user, name, null, null, "waiting", null);
        jobs.addParticipant(ws, job.id(), user, "assigned");
        jobs.addEvent(ws, job.id(), null, "Jizza", "stand_in_returned", run.id(), Json.obj().put("stage", run.nodeLabel())
            .put("from", run.assigneeName()).put("to", name));
        m.add(user, job, run);
      } else {
        jobs.clearActingFor(ws, run.id());
        jobs.addEvent(ws, job.id(), null, "Jizza", "stand_in_kept", run.id(), Json.obj().put("stage", run.nodeLabel())
            .put("with", run.assigneeName()).put("for", names.getOrDefault(user, "the holder")));
      }
    }
    m.tell(ws, "returned to you");
  }

  /** Applies the start and the end of out-of-office dates; run by the clock job. Returns how many accounts' people were touched. */
  @Transactional
  public int tickAway(Instant now, UUID onlyWorkspace) {
    int touched = 0;
    Map<UUID, WorkCalendar> calendars = new HashMap<>();
    for (Profile p : org.awayProfiles(onlyWorkspace)) {
      try {
        UUID ws = p.workspaceId();
        WorkCalendar cal = calendars.computeIfAbsent(ws, clocks::calendar);
        LocalDate today = now.atZone(cal.zone()).toLocalDate();
        if (inWindow(p, today)) {
          var flags = org.awayFlags(ws, p.userId()).orElse(null);
          if (flags != null && flags.move() && !flags.moved() && p.standInUserId() != null) {
            applyWindow(ws, p.userId(), now);
            touched++;
          }
        } else if (p.awayTo() != null && today.isAfter(p.awayTo())) {
          Instant back = WorkingClock.nextWorkingMoment(p.awayTo().plusDays(1).atStartOfDay(cal.zone()).toInstant(), cal);
          if (!now.isBefore(back)) {
            returnStages(ws, p.userId());
            org.saveAway(ws, p.userId(), null, null, null);
            org.saveAwayMove(ws, p.userId(), false, false);
            touched++;
          }
        }
      } catch (RuntimeException e) {
        log.warn("Could not apply an out-of-office change", e);
      }
    }
    return touched;
  }

  // ── The leave preview ─────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public Preview preview(Access who, UUID userId, LocalDate from, LocalDate to, UUID standIn) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    UUID user = target(ctx, userId);
    Profile profile = org.profile(ws, user).orElseThrow(() -> new ValidationException("This person has no seat yet, so there is nothing to cover."));
    check(ws, user, from, to, standIn);
    List<String> warnings = new ArrayList<>();
    OrgSnapshot snapshot = access.snapshot(ws);
    String standInName = standIn == null ? null : org.profile(ws, standIn).map(Profile::displayName).orElse("a member");
    List<PreviewSeat> seats = new ArrayList<>();
    for (Seat seat : snapshot.seatsHeldBy(user)) {
      String goesTo;
      if (standIn == null) {
        goesTo = "the head of the unit (nobody stands in)";
        warnings.add("No stand-in: new stages for " + seat.title() + " go to the head of the unit.");
      } else {
        goesTo = standInName;
      }
      seats.add(new PreviewSeat(seat.id(), seat.title() + ", " + snapshot.units().get(seat.unitId()).name(),
          snapshot.units().get(seat.unitId()).name(), goesTo));
    }
    int could = 0;
    int started = 0;
    List<PreviewGate> gates = new ArrayList<>();
    for (Run run : jobs.openRunsOf(ws, user)) {
      Job job = jobs.job(ws, run.jobId()).filter(Job::open).orElse(null);
      if (job == null) continue;
      if ("waiting".equals(run.status())) could++;
      else started++;
      if (run.gate() && standIn != null && standIn.equals(job.postedByUserId())) {
        Seat held = run.seatId() == null ? null : snapshot.seats().get(run.seatId());
        Seat boss = held == null ? null : bossOf(snapshot, held);
        gates.add(new PreviewGate(job.id(), job.numberText(), run.nodeLabel(), boss == null ? "the account Owner"
            : boss.holderName() == null ? boss.title() : boss.holderName()));
      }
    }
    return new Preview(profile.displayName(), standInName, seats, could, started, gates, warnings);
  }

  private static Seat bossOf(OrgSnapshot snapshot, Seat seat) {
    if (seat.reportsToSeatId() != null && snapshot.seats().containsKey(seat.reportsToSeatId())) return snapshot.seats().get(seat.reportsToSeatId());
    var unit = snapshot.units().get(seat.unitId());
    while (unit != null) {
      Seat head = unit.headSeatId() == null ? null : snapshot.seats().get(unit.headSeatId());
      if (head != null && !head.id().equals(seat.id()) && head.holderUserId() != null) return head;
      unit = unit.parentId() == null ? null : snapshot.units().get(unit.parentId());
    }
    return null;
  }

  // ── Handing a seat over, filling it, and leavers ──────────────────────────

  /** A seat has a new holder: stages held through it, and those a vacancy sent to a head, go to them with the note. */
  @Transactional
  public int seatFilled(UUID ws, Seat seat, UUID previousHolder, UUID newHolder, String newName, String note, UUID actorUserId, String actorName) {
    Moves m = new Moves();
    int moved = 0;
    for (Run run : jobs.openRunsOfSeat(ws, seat.id())) {
      boolean held = seat.id().equals(run.seatId()) && previousHolder != null && previousHolder.equals(run.assigneeUserId());
      boolean vacancy = seat.id().equals(run.intendedSeatId()) && "waiting".equals(run.status());
      if (!held && !vacancy) continue;
      Job job = jobs.job(ws, run.jobId()).filter(Job::open).orElse(null);
      if (job == null) continue;
      String cleanNote = note == null || note.isBlank() ? null : note.trim();
      jobs.move(ws, run.id(), seat.id(), newHolder, newName, null, null, "waiting", cleanNote);
      jobs.addParticipant(ws, job.id(), newHolder, "assigned");
      ObjectNode payload = Json.obj().put("stage", run.nodeLabel()).put("from", run.assigneeName()).put("to", newName);
      if (cleanNote != null) payload.put("note", cleanNote);
      jobs.addEvent(ws, job.id(), actorUserId, actorName, "handed_over", run.id(), payload);
      m.add(newHolder, job, run);
      moved++;
    }
    m.tell(ws, "came with the seat" + (note == null || note.isBlank() ? "" : ": " + note.trim()));
    return moved;
  }

  /** A seat has been emptied (the person left, was removed, or the seat was vacated): its open stages follow the vacant-seat rule. */
  @Transactional
  public int seatsVacated(UUID ws, UUID leaver, String leaverName, boolean left) {
    Moves m = new Moves();
    int moved = 0;
    String who = leaverName == null ? "a member" : leaverName + (left ? " (left)" : "");
    List<Run> runs = new ArrayList<>(jobs.openRunsOf(ws, leaver));
    for (Run r : jobs.openRunsActingFor(ws, leaver)) if (runs.stream().noneMatch(x -> x.id().equals(r.id()))) runs.add(r);
    for (Run run : runs) {
      Job job = jobs.job(ws, run.jobId()).filter(Job::open).orElse(null);
      if (job == null) continue;
      if (run.queue() != null && !run.queue().isNull() && leaver.equals(run.assigneeUserId())) {
        jobs.move(ws, run.id(), null, null, null, null, null, "queued", null);
        jobs.addEvent(ws, job.id(), null, "Jizza", "returned_to_queue", run.id(), Json.obj().put("stage", run.nodeLabel()).put("from", who));
        moved++;
        continue;
      }
      UUID seatId = run.intendedSeatId() != null ? run.intendedSeatId() : run.seatId();
      if (seatId == null) continue;
      Assigner.Assignment a = assignFor(ws, job, run, seatId);
      if (a.kind() != Assigner.Kind.PERSON || a.userId() == null || a.userId().equals(leaver)) continue;
      place(ws, job, run, a, run.seatId(), null, "reassigned", leaver, m, who);
      moved++;
    }
    m.tell(ws, "arrived from a seat that is now vacant");
    return moved;
  }

  // ── Placing a stage ───────────────────────────────────────────────────────

  private Assigner.Assignment assignFor(UUID ws, Job job, Run run, UUID seatId) {
    var version = blueprints.version(ws, job.blueprintId(), job.blueprintVersion()).orElseThrow();
    BlueprintGraph graph = BlueprintCodec.graph(version.graph());
    BlueprintGraph.Node node = graph.byId().get(run.nodeId());
    ObjectNode config = node.config() != null && node.config().isObject() ? ((ObjectNode) node.config()).deepCopy() : Json.obj();
    config.set("target", Json.obj().put("kind", "seat").put("seatId", seatId.toString()));
    config.put("rule", "seat_holder");
    var spec = BlueprintCodec.stage(new BlueprintGraph.Node(node.id(), node.kind(), node.label(), config));
    Set<UUID> excluded = new HashSet<>(jobs.holdersOf(ws, job.id(), new HashSet<>(spec.exclude())));
    Set<UUID> subjects = new HashSet<>();
    for (Field f : BlueprintCodec.fields(version.startForm())) {
      if (f.subject()) {
        UUID u = FieldValues.uuid(job.startValues().path(f.key()).path("userId").asText(null));
        if (u != null) subjects.add(u);
      }
    }
    var request = new Assigner.Request(spec, run.gate(), job.postedByUserId(), job.postedFromSeatId(), subjects, excluded,
        job.startValues(), job.record());
    return assigner.assign(snapshots.build(ws, job.blueprintId(), run.nodeId(), clocks.today(ws)), request);
  }

  private void place(UUID ws, Job job, Run run, Assigner.Assignment a, UUID intendedSeat, String note, String eventKind, UUID from, Moves m) {
    place(ws, job, run, a, intendedSeat, note, eventKind, from, m, null);
  }

  private void place(UUID ws, Job job, Run run, Assigner.Assignment a, UUID intendedSeat, String note, String eventKind, UUID from, Moves m,
                     String fromLabel) {
    boolean vacancy = a.badge() != null && a.badge().startsWith("vacant seat");
    UUID intended = vacancy ? intendedSeat : null;
    jobs.move(ws, run.id(), a.seatId(), a.userId(), a.userName(), a.actingForUserId(), intended, "waiting", note);
    jobs.addParticipant(ws, job.id(), a.userId(), "assigned");
    ObjectNode payload = Json.obj().put("stage", run.nodeLabel()).put("from", fromLabel != null ? fromLabel : run.assigneeName())
        .put("to", a.userName()).put("why", a.explanation());
    if (a.badge() != null) payload.put("badge", a.badge());
    if (a.actingForUserId() != null) payload.put("actingFor", String.valueOf(a.actingForUserId()));
    jobs.addEvent(ws, job.id(), null, "Jizza", eventKind, run.id(), payload);
    m.add(a.userId(), job, run);
    triggers.assigned(ws, job, run, a.userId());
  }

  /** Collects who must be told what arrived, one notice per person. */
  private final class Moves {
    private final Map<UUID, List<String>> byPerson = new LinkedHashMap<>();
    private final Map<UUID, Boolean> confidential = new HashMap<>();

    void add(UUID user, Job job, Run run) {
      byPerson.computeIfAbsent(user, k -> new ArrayList<>()).add(job.numberText() + " " + job.title() + " · " + run.nodeLabel());
      confidential.merge(user, job.confidential(), (a, b) -> a || b);
    }

    void tell(UUID ws, String what) {
      byPerson.forEach((user, items) -> {
        String body = Boolean.TRUE.equals(confidential.get(user)) ? "Stages that came to you include a confidential job."
            : (items.size() == 1 ? "1 stage " : items.size() + " stages ") + what + ": " + String.join("; ", items.subList(0, Math.min(items.size(), 5)));
        ObjectNode detail = Json.obj().put("kind", "org_work").put("workspaceId", ws.toString());
        try {
          notifications.ifAvailable(bus -> bus.raise(NotificationKind.INFO, null, new NotificationContext(user, body, detail, null, null, null, null)));
        } catch (RuntimeException e) {
          log.warn("Could not raise a seat-change notice", e);
        }
      });
    }
  }
}
