package com.jizza.platform.api.rest.organization;

import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.organization.OrgRecords;
import com.jizza.engine.api.util.RequiresPermission;
import com.jizza.engine.api.util.StepUpRequired;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.api.rest.dto.Responses;
import com.jizza.platform.usecase.organization.OrgSeatInviteUseCase;
import com.jizza.platform.usecase.organization.OrgSeatUseCase;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Seats of the org tree: create, seat a person, hand over, empty, archive and invite (spec 2.3). */
@RestController
@RequestMapping("/api/organization/seats")
@RequiresPermission(Permissions.ORG_SEATS_MANAGE)
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrganizationSeatController {

  private final OrgSeatUseCase seats;
  private final OrgSeatInviteUseCase invites;

  public OrganizationSeatController(OrgSeatUseCase seats, OrgSeatInviteUseCase invites) {
    this.seats = seats;
    this.invites = invites;
  }

  public record SeatRequest(UUID unitId, UUID positionId, String title, UUID reportsToSeatId,
                            String plannedHolderName, String plannedHolderEmail) {
    OrgSeatUseCase.SeatInput input() {
      return new OrgSeatUseCase.SeatInput(unitId, positionId, title, reportsToSeatId,
          plannedHolderName, plannedHolderEmail);
    }
  }

  public record AssignRequest(UUID userId, String displayName, String note) {}

  public record HandOverRequest(UUID userId, String displayName, String note) {}

  public record InviteRequest(String email, String displayName, WorkspaceRole role) {}

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public OrgRecords.Seat create(@RequestBody SeatRequest r) {
    return seats.create(CurrentWorkspace.access(), r.input());
  }

  @PutMapping("/{id}")
  public OrgRecords.Seat update(@PathVariable UUID id, @RequestBody SeatRequest r) {
    return seats.update(CurrentWorkspace.access(), id, r.input());
  }

  @PostMapping("/{id}/assign")
  public OrgRecords.Seat assign(@PathVariable UUID id, @RequestBody AssignRequest r) {
    return seats.assign(CurrentWorkspace.access(), id, r.userId(), r.displayName(), r.note());
  }

  @PostMapping("/{id}/hand-over")
  public OrgRecords.Seat handOver(@PathVariable UUID id, @RequestBody HandOverRequest r) {
    return seats.handOver(CurrentWorkspace.access(), id, r.userId(), r.displayName(), r.note());
  }

  @PostMapping("/{id}/vacate")
  public OrgRecords.Seat vacate(@PathVariable UUID id) {
    return seats.vacate(CurrentWorkspace.access(), id);
  }

  @PostMapping("/{id}/archive")
  public void archive(@PathVariable UUID id) {
    seats.archive(CurrentWorkspace.access(), id);
  }

  /** Answers the same whether or not the address has an account. */
  @PostMapping("/{id}/invite")
  @StepUpRequired
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Responses.Message invite(@PathVariable UUID id, @RequestBody InviteRequest r) {
    invites.invite(CurrentWorkspace.access(), id, r.email(), r.displayName(), r.role());
    return new Responses.Message("Request sent.");
  }
}
