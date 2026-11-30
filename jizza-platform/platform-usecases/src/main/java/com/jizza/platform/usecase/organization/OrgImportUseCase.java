package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.error.RateLimitedException;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgRecords.UnitKind;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import com.jizza.platform.usecase.organization.OrgImportPlanner.NewSeat;
import com.jizza.platform.usecase.organization.OrgImportPlanner.NewUnit;
import com.jizza.platform.usecase.organization.OrgImportPlanner.Plan;
import com.jizza.platform.usecase.organization.OrgImportPlanner.RowError;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Importing the firm's people from a file (spec 5.12), and asking the planned people to join afterwards.
 * An import only creates the missing units and seats and fills each seat's planned holder; it never sends
 * anything. Sending is a separate, deliberate step that goes through the ordinary membership request,
 * so it keeps to the same hourly limit and answers the same for every email.
 */
@Service
public class OrgImportUseCase {

  private static final Logger log = LoggerFactory.getLogger(OrgImportUseCase.class);

  public record Result(int unitsToCreate, int seatsToCreate, int seatsToFill, int unchanged, boolean applied,
                       List<RowError> errors, List<RowError> notes, List<NewUnit> units, List<NewSeat> seats) {}

  /** How far "Invite everyone planned" has got. {@code state} is none, running, waiting (for the hourly limit) or done. */
  public record Progress(String state, int total, int sent, int skipped) {}

  private static final class Batch {
    final Access access;
    final Deque<UUID> queue = new ArrayDeque<>();
    int total;
    int sent;
    int skipped;
    boolean waiting;

    Batch(Access access) {
      this.access = access;
    }

    synchronized Progress progress() {
      String state = queue.isEmpty() ? "done" : waiting ? "waiting" : "running";
      return new Progress(state, total, sent, skipped);
    }
  }

  private final OrgGuard guard;
  private final OrgStore store;
  private final OrgSeatInviteUseCase invites;
  private final WorkspaceDirectory directory;
  private final int maxRows;
  private final Map<UUID, Batch> batches = new ConcurrentHashMap<>();
  private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "org-invite-planned");
    t.setDaemon(true);
    return t;
  });

  public OrgImportUseCase(OrgGuard guard, OrgStore store, OrgSeatInviteUseCase invites,
                          WorkspaceDirectory directory, @Value("${jizza.org-blueprints.import-max-rows:1000}") int maxRows) {
    this.guard = guard;
    this.store = store;
    this.invites = invites;
    this.directory = directory;
    this.maxRows = maxRows;
  }

  @Transactional(readOnly = true)
  public Result preview(Access access, String csv) {
    var ctx = guard.enabled(access);
    return result(OrgImportPlanner.plan(OrgImportPlanner.parse(csv, maxRows), snapshot(ctx.workspaceId())), false);
  }

  @Transactional
  public Result apply(Access access, String csv) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    var parsed = OrgImportPlanner.parse(csv, maxRows);
    Plan plan = OrgImportPlanner.plan(parsed, snapshot(ws));
    Map<String, UUID> unitIds = new HashMap<>();
    Unit root = store.root(ws).orElseThrow();
    Map<UUID, Integer> seatCount = new HashMap<>();
    for (NewUnit u : plan.units()) {
      UUID parent = u.parentKey() == null ? root.id() : unitIds.get(u.parentKey());
      if (parent == null) parent = lookup(ws, u.parentKey());
      int sort = store.activeChildren(ws, parent);
      Unit created = store.insertUnit(ws, parent, UnitKind.valueOf(u.kind().toUpperCase(Locale.ROOT)), u.name(), sort, null);
      unitIds.put(u.key(), created.id());
    }
    Map<String, UUID> existing = existingUnits(ws);
    Map<String, UUID> emailToSeat = new HashMap<>();
    for (Seat s : store.seats(ws)) {
      if (!s.active()) continue;
      if (s.plannedHolderEmail() != null) emailToSeat.putIfAbsent(s.plannedHolderEmail().toLowerCase(Locale.ROOT), s.id());
    }
    for (var f : plan.fills()) {
      Seat s = store.seat(ws, f.seatId()).orElseThrow();
      store.updateSeat(ws, s.id(), s.unitId(), s.positionId(), s.title(), s.reportsToSeatId(), f.holderName(),
          f.holderEmail().isEmpty() ? null : f.holderEmail(), s.sort());
      if (!f.holderEmail().isEmpty()) emailToSeat.put(f.holderEmail(), s.id());
    }
    for (NewSeat n : plan.seats()) {
      UUID unit = unitIds.containsKey(n.unitKey()) ? unitIds.get(n.unitKey()) : existing.get(n.unitKey());
      int sort = seatCount.computeIfAbsent(unit, k -> store.activeSeats(ws, unit));
      UUID reportsTo = n.reportsToEmail().isEmpty() ? null : emailToSeat.get(n.reportsToEmail());
      Seat s = store.insertSeat(ws, unit, n.positionId(), n.title(), reportsTo,
          n.holderName().isEmpty() ? null : n.holderName(), n.holderEmail().isEmpty() ? null : n.holderEmail(),
          sort, null);
      seatCount.put(unit, sort + 1);
      if (!n.holderEmail().isEmpty()) emailToSeat.put(n.holderEmail(), s.id());
    }
    guard.changed(ctx, "people_imported", "import", null, Json.obj()
        .put("units", plan.units().size()).put("seats", plan.seats().size()).put("filled", plan.fills().size())
        .put("unchanged", plan.unchanged()).put("errors", plan.errors().size()));
    return result(plan, true);
  }

  private UUID lookup(UUID ws, String key) {
    UUID id = existingUnits(ws).get(key);
    if (id == null) throw new IllegalStateException("Import planned a unit under one that does not exist");
    return id;
  }

  private Map<String, UUID> existingUnits(UUID ws) {
    List<Unit> units = store.units(ws).stream().filter(Unit::active).toList();
    Map<UUID, Unit> byId = new HashMap<>();
    for (Unit u : units) byId.put(u.id(), u);
    Map<String, UUID> out = new HashMap<>();
    for (Unit u : units) {
      if (u.kind().isRoot()) continue;
      List<String> names = new ArrayList<>();
      for (Unit x = u; x != null && !x.kind().isRoot(); x = byId.get(x.parentId())) names.add(0, x.name());
      out.putIfAbsent(OrgImportPlanner.key(names), u.id());
    }
    return out;
  }

  private OrgImportPlanner.Snapshot snapshot(UUID ws) {
    List<Unit> units = store.units(ws).stream().filter(Unit::active).toList();
    Map<UUID, String> emails = new HashMap<>();
    for (var m : directory.members(ws)) emails.put(m.userId(), m.email());
    List<OrgImportPlanner.SeatRef> seats = store.seats(ws).stream().filter(Seat::active)
        .map(s -> new OrgImportPlanner.SeatRef(s.id(), s.unitId(), s.title(), s.vacant(), s.plannedHolderName(),
            s.plannedHolderEmail(), s.holderUserId() == null ? null : emails.get(s.holderUserId())))
        .toList();
    return new OrgImportPlanner.Snapshot(
        units.stream().map(u -> new OrgImportPlanner.UnitRef(u.id(), u.parentId(), u.name(), u.kind().isRoot())).toList(),
        seats,
        store.positions(ws).stream().filter(p -> p.active())
            .map(p -> new OrgImportPlanner.PositionRef(p.id(), p.name())).toList());
  }

  private static Result result(Plan plan, boolean applied) {
    return new Result(plan.units().size(), plan.seats().size(), plan.fills().size(), plan.unchanged(),
        applied, plan.errors(), plan.notes(), plan.units(), plan.seats());
  }

  // ── Invite everyone planned ───────────────────────────────────────────────

  /** Queues every vacant, planned, not-yet-asked seat; the sending runs in the background. */
  public Progress startInvites(Access access) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    Batch current = batches.get(ws);
    if (current != null && !current.queue.isEmpty()) return current.progress();
    Batch batch = new Batch(access);
    for (Seat s : store.seats(ws)) {
      if (s.active() && s.vacant() && !s.invited() && s.plannedHolderEmail() != null && !s.plannedHolderEmail().isBlank()) {
        batch.queue.add(s.id());
      }
    }
    batch.total = batch.queue.size();
    batches.put(ws, batch);
    guard.changed(ctx, "planned_invites_started", "import", null, Json.obj().put("seats", batch.total));
    if (batch.total > 0) worker.execute(() -> drain(ws));
    return batch.progress();
  }

  public Progress progress(Access access) {
    var ctx = guard.enabled(access);
    Batch b = batches.get(ctx.workspaceId());
    return b == null ? new Progress("none", 0, 0, 0) : b.progress();
  }

  /** Sends what the hourly limit allows; called after a start and again every minute by the clock job. */
  public void resumeAll() {
    for (UUID ws : batches.keySet()) {
      Batch b = batches.get(ws);
      if (b != null && !b.queue.isEmpty()) worker.execute(() -> drain(ws));
    }
  }

  void drain(UUID ws) {
    Batch b = batches.get(ws);
    if (b == null) return;
    synchronized (b) {
      b.waiting = false;
    }
    while (true) {
      UUID seatId;
      synchronized (b) {
        seatId = b.queue.peek();
      }
      if (seatId == null) return;
      try {
        Seat seat = store.seat(ws, seatId).orElse(null);
        if (seat == null || !seat.active() || !seat.vacant() || seat.invited() || seat.plannedHolderEmail() == null) {
          done(b, false);
          continue;
        }
        invites.invite(b.access, seatId, seat.plannedHolderEmail(), seat.plannedHolderName(), WorkspaceRole.USER);
        done(b, true);
      } catch (RateLimitedException e) {
        synchronized (b) {
          b.waiting = true;
        }
        return;
      } catch (RuntimeException e) {
        // Counted, never explained: the answer must not tell whether an email has an account.
        log.debug("Planned invitation skipped", e);
        done(b, false);
      }
    }
  }

  private static void done(Batch b, boolean sent) {
    synchronized (b) {
      b.queue.poll();
      if (sent) b.sent++;
      else b.skipped++;
    }
  }
}
