package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.workspace.MembershipUseCase;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Asking someone to join for a seat. It is the ordinary membership request, so it answers the same
 * whether or not the email has an account and keeps to the same hourly limit, plus a link to the
 * seat: accepting seats the person at once, and a declined, withdrawn or expired request simply
 * stops marking the seat as invited.
 */
@Service
public class OrgSeatInviteUseCase {

  private final OrgGuard guard;
  private final OrgStore store;
  private final MembershipUseCase memberships;
  private final OrgSeatUseCase seats;

  public OrgSeatInviteUseCase(OrgGuard guard, OrgStore store, MembershipUseCase memberships,
                              OrgSeatUseCase seats) {
    this.guard = guard;
    this.store = store;
    this.memberships = memberships;
    this.seats = seats;
  }

  @Transactional
  public void invite(Access access, UUID seatId, String email, String displayName, WorkspaceRole role) {
    var ctx = guard.enabled(access);
    UUID ws = ctx.workspaceId();
    store.lock(ws);
    Seat seat = store.seat(ws, seatId).filter(Seat::active)
        .orElseThrow(() -> new NotFoundException("Seat", seatId));
    if (!seat.vacant()) throw new ConflictException("This seat already has someone in it.");
    if (seat.invited()) throw new ConflictException("A request for this seat is already waiting.");
    String name = displayName == null || displayName.isBlank() ? seat.plannedHolderName()
        : OrgTreeRules.cleanName(displayName, "Name");
    if (name == null) {
      throw new com.jizza.engine.api.error.ValidationException(
          "Enter the name this person will go by in the organization.");
    }
    UUID invitation = memberships.invite(access, email, role == null ? WorkspaceRole.USER : role);
    store.linkInvitation(invitation, seatId);
    seats.update(access, seatId, new OrgSeatUseCase.SeatInput(seat.unitId(), seat.positionId(),
        seat.title(), seat.reportsToSeatId(), name, email));
    guard.changed(ctx, "seat_invited", seat.title(), null, Json.obj().put("name", name));
  }
}
