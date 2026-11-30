package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.enums.NotificationKind;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.event.InvitationAccepted;
import com.jizza.engine.api.event.MembershipChanged;
import com.jizza.engine.api.notification.NotificationBus;
import com.jizza.engine.api.notification.NotificationContext;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Seats: creating them, seating a person, handing a seat over, emptying it, and what happens to a
 * seat when its holder leaves (spec 2.3). Open stages follow in Phase 2 and 3; today a seat only
 * has a holder.
 */
@Service
public class OrgSeatUseCase {

  private static final Logger log = LoggerFactory.getLogger(OrgSeatUseCase.class);
  private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

  /** The editable parts of a seat; the whole set is replaced on update. */
  public record SeatInput(UUID unitId, UUID positionId, String title, UUID reportsToSeatId,
                          String plannedHolderName, String plannedHolderEmail) {}

  private final OrgGuard guard;
  private final OrgStore store;
  private final WorkspaceDirectory directory;
  private final ObjectProvider<NotificationBus> notifications;
  private final BlueprintUseCase blueprints;
  private final OrgSeatChangeUseCase changes;
  private final JobTriggerStarter triggers;
  private final OrgMemoryUseCase memory;

  public OrgSeatUseCase(OrgGuard guard, OrgStore store, WorkspaceDirectory directory,
                        ObjectProvider<NotificationBus> notifications, BlueprintUseCase blueprints, OrgSeatChangeUseCase changes,
                        JobTriggerStarter triggers, OrgMemoryUseCase memory) {
    this.triggers = triggers;
    this.memory = memory;
    this.blueprints = blueprints;
    this.changes = changes;
    this.guard = guard;
    this.store = store;
    this.directory = directory;
    this.notifications = notifications;
  }

  @Transactional
  public Seat create(Access access, SeatInput in) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    Unit unit = activeUnit(ws, in.unitId());
    checkPosition(ws, in.positionId());
    checkReportsTo(ws, in.reportsToSeatId(), null);
    String planned = plannedName(in.plannedHolderName());
    String email = plannedEmail(in.plannedHolderEmail());
    String title = OrgTreeRules.cleanName(in.title(), "Title");
    Seat seat = store.insertSeat(ws, unit.id(), in.positionId(), title, in.reportsToSeatId(), planned,
        email, store.activeSeats(ws, unit.id()), null);
    guard.changed(ctx, "seat_created", title, null, seat);
    return seat;
  }

  @Transactional
  public Seat update(Access access, UUID seatId, SeatInput in) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    Seat before = activeSeat(ws, seatId);
    Unit unit = activeUnit(ws, in.unitId());
    checkPosition(ws, in.positionId());
    checkReportsTo(ws, in.reportsToSeatId(), seatId);
    String title = OrgTreeRules.cleanName(in.title(), "Title");
    Seat after = store.updateSeat(ws, seatId, unit.id(), in.positionId(), title, in.reportsToSeatId(),
        plannedName(in.plannedHolderName()), plannedEmail(in.plannedHolderEmail()), before.sort());
    if (!unit.id().equals(before.unitId())) {
      // A head seat must stay in its unit or below; one that moved away stops being a head.
      for (Unit u : store.units(ws)) {
        if (seatId.equals(u.headSeatId()) && !OrgTreeRules.inSubtree(unit.path(), u.path())) {
          store.updateUnit(ws, u.id(), u.kind(), u.name(), u.sort(), null);
        }
      }
    }
    guard.changed(ctx, "seat_changed", title, before, after);
    return after;
  }

  /** Seats a person in a vacant seat. The display name is what the organization will call them. */
  @Transactional
  public Seat assign(Access access, UUID seatId, UUID userId, String displayName, String note) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    Seat seat = activeSeat(ws, seatId);
    if (!seat.vacant()) {
      throw new ConflictException("This seat already has someone in it. Hand it over instead.");
    }
    Membership member = activeMember(ws, userId);
    Seat after = seatPerson(ws, seat, member, displayName);
    guard.changed(ctx, "seat_filled", seat.title(), seat, after);
    tell(userId, ctx.member().workspaceName());
    changes.seatFilled(ws, after, null, userId, after.holderName(), note, ctx.userId(), ctx.actorName());
    return after;
  }

  /** Gives a held seat to another member, with a note that stays on its open stages. */
  @Transactional
  public Seat handOver(Access access, UUID seatId, UUID newUserId, String displayName, String note) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    Seat seat = activeSeat(ws, seatId);
    OrgTreeRules.checkHandOver(seat, newUserId, note);
    Membership member = activeMember(ws, newUserId);
    Seat after = seatPerson(ws, seat, member, displayName);
    guard.changed(ctx, "seat_handed_over", seat.title(), Json.obj().put("from", seat.holderName())
        .put("fromUserId", String.valueOf(seat.holderUserId())),
        Json.obj().put("to", after.holderName()).put("toUserId", String.valueOf(newUserId))
            .put("note", note.trim()));
    tell(newUserId, ctx.member().workspaceName());
    changes.seatFilled(ws, after, seat.holderUserId(), newUserId, after.holderName(), note, ctx.userId(), ctx.actorName());
    return after;
  }

  @Transactional
  public Seat vacate(Access access, UUID seatId) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    Seat seat = activeSeat(ws, seatId);
    if (seat.vacant()) return seat;
    Seat after = store.setHolder(ws, seatId, null, null);
    guard.changed(ctx, "seat_emptied", seat.title(), seat, after);
    changes.seatsVacated(ws, seat.holderUserId(), seat.holderName(), false);
    return after;
  }

  @Transactional
  public void archive(Access access, UUID seatId) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    Seat seat = activeSeat(ws, seatId);
    if (!seat.vacant()) throw new ConflictException("Empty this seat before archiving it.");
    blueprints.requireUnused(ws, "seat", seatId, seat.title());
    store.clearHeadSeat(ws, seatId);
    store.archiveSeat(ws, seatId);
    guard.changed(ctx, "seat_archived", seat.title(), seat, null);
  }

  /**
   * Accepting a request that was sent for a seat seats the person in the same transaction. A seat
   * that has been filled, archived or removed since leaves the membership as it is.
   */
  @EventListener
  @Transactional
  public void onInvitationAccepted(InvitationAccepted event) {
    seatFromInvitation(event.workspaceId(), event.userId(), event.invitationId(), event.email());
  }

  void seatFromInvitation(UUID workspaceId, UUID userId, UUID invitationId, String email) {
    Optional<UUID> seatId = store.seatOfInvitation(invitationId);
    if (seatId.isEmpty()) return;
    Optional<Seat> seat = store.seat(workspaceId, seatId.get()).filter(Seat::active).filter(Seat::vacant);
    Optional<Membership> member = directory.membership(workspaceId, userId).filter(Membership::active);
    if (seat.isEmpty() || member.isEmpty()) return;
    store.lock(workspaceId);
    String name = seat.get().plannedHolderName() != null ? seat.get().plannedHolderName()
        : store.profile(workspaceId, userId).map(p -> p.displayName()).orElse(localPart(email));
    Seat after = seatPerson(workspaceId, seat.get(), member.get(), name);
    store.log(workspaceId, userId, name, "seat_filled", seat.get().title(), Json.toNode(seat.get()),
        Json.toNode(after));
    changes.seatFilled(workspaceId, after, null, userId, name, null, userId, name);
    tell(userId, member.get().workspaceName());
  }

  /** A member who leaves or is removed empties their seats and loses their profile (spec 2.3). */
  @EventListener
  @Transactional
  public void onMembershipChanged(MembershipChanged event) {
    if (event.kind() != MembershipChanged.Kind.REMOVED && event.kind() != MembershipChanged.Kind.LEFT) return;
    UUID ws = event.workspaceId();
    List<Seat> seats = store.seatsHeldBy(ws, event.userId());
    String name = store.profile(ws, event.userId()).map(p -> p.displayName()).orElse(seats.isEmpty() ? null : seats.get(0).holderName());
    for (Seat seat : seats) {
      Seat after = store.setHolder(ws, seat.id(), null, null);
      store.log(ws, null, "Jizza", "seat_emptied", seat.title(), Json.toNode(seat), Json.toNode(after));
    }
    changes.seatsVacated(ws, event.userId(), name, true);
    store.deleteProfile(ws, event.userId());
    leaveAutomation(ws, event.userId());
  }

  /**
   * The person's workflows for this organization are switched off and what their agents learned from
   * its jobs is forgotten (spec 2.12). Their Individual account keeps everything else.
   */
  private void leaveAutomation(UUID ws, UUID userId) {
    try {
      List<String> off = triggers.switchOff(userId, ws);
      int forgotten = memory.forgetFrom(userId, ws);
      if (off.isEmpty() && forgotten == 0) return;
      String name = directory.workspace(ws).map(w -> w.name()).orElse("the organization");
      StringBuilder note = new StringBuilder("You left ").append(name).append(".");
      if (!off.isEmpty()) note.append(" Switched off: ").append(String.join(", ", off)).append(".");
      if (forgotten > 0) note.append(" Forgot ").append(forgotten).append(forgotten == 1 ? " memory" : " memories")
          .append(" learned from its jobs.");
      notifications.ifAvailable(bus -> bus.raise(NotificationKind.INFO, null,
          NotificationContext.info(userId, note.toString())));
    } catch (RuntimeException e) {
      log.warn("Could not clean up a leaver's automation for account {}", ws, e);
    }
  }

  // ── Helpers ───────────────────────────────────────────────────────────────

  private Seat seatPerson(UUID ws, Seat seat, Membership member, String displayName) {
    String name = displayName == null || displayName.isBlank()
        ? store.profile(ws, member.userId()).map(p -> p.displayName())
            .orElse(seat.plannedHolderName())
        : displayName.trim();
    if (name == null || name.isBlank()) {
      throw new ValidationException("Enter the name this person goes by in the organization.");
    }
    name = OrgTreeRules.cleanName(name, "Display name");
    store.saveProfile(ws, member.userId(), name, null);
    // The planned holder has arrived; the seat no longer waits for them.
    store.updateSeat(ws, seat.id(), seat.unitId(), seat.positionId(), seat.title(),
        seat.reportsToSeatId(), null, null, seat.sort());
    Seat after = store.setHolder(ws, seat.id(), member.userId(), name);
    return after;
  }

  private Membership activeMember(UUID ws, UUID userId) {
    return directory.membership(ws, userId).filter(Membership::active)
        .orElseThrow(() -> new NotFoundException("Member", userId));
  }

  private Unit activeUnit(UUID ws, UUID id) {
    return store.unit(ws, id).filter(Unit::active).orElseThrow(() -> new NotFoundException("Unit", id));
  }

  private Seat activeSeat(UUID ws, UUID id) {
    return store.seat(ws, id).filter(Seat::active).orElseThrow(() -> new NotFoundException("Seat", id));
  }

  private void checkPosition(UUID ws, UUID positionId) {
    if (positionId == null || store.position(ws, positionId).filter(p -> p.active()).isEmpty()) {
      throw new ValidationException("Choose a position for this seat.");
    }
  }

  private void checkReportsTo(UUID ws, UUID reportsTo, UUID self) {
    if (reportsTo == null) return;
    if (reportsTo.equals(self) || store.seat(ws, reportsTo).filter(Seat::active).isEmpty()) {
      throw new ValidationException("Choose another seat for this seat to report to.");
    }
  }

  private static String plannedName(String raw) {
    return raw == null || raw.isBlank() ? null : OrgTreeRules.cleanName(raw, "Planned name");
  }

  private static String plannedEmail(String raw) {
    if (raw == null || raw.isBlank()) return null;
    String email = raw.trim();
    if (!EMAIL.matcher(email).matches() || email.length() > 320) {
      throw new ValidationException("Enter a valid email address.");
    }
    return email;
  }

  private static String localPart(String email) {
    int at = email == null ? -1 : email.indexOf('@');
    return at > 0 ? email.substring(0, at) : "Member";
  }

  private void tell(UUID userId, String organization) {
    try {
      notifications.ifAvailable(bus -> bus.raise(NotificationKind.INFO, null, NotificationContext.info(
          userId, organization + " will keep your name on the work you do here, also after you leave.")));
    } catch (RuntimeException e) {
      log.warn("Could not raise a seating notice", e);
    }
  }
}
