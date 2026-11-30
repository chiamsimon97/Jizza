package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.blueprint.Assigner;
import com.jizza.engine.api.blueprint.JobStore;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.organization.OrgRecords.Profile;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * What the assignment rules see of an organization on a given day (spec 2.8): seats and holders, units,
 * who is away and who stands in, open stage counts and the last seat that got a stage. A suspended member
 * counts as away with no end date.
 */
@Component
class OrgAssignerSnapshots {

  private final OrgStore org;
  private final JobStore jobs;
  private final WorkspaceDirectory directory;

  OrgAssignerSnapshots(OrgStore org, JobStore jobs, WorkspaceDirectory directory) {
    this.org = org;
    this.jobs = jobs;
    this.directory = directory;
  }

  Assigner.Snapshot build(UUID ws, UUID blueprintId, String nodeId, LocalDate today) {
    Map<UUID, Assigner.Seat> seats = new LinkedHashMap<>();
    for (Seat s : org.seats(ws)) {
      seats.put(s.id(), new Assigner.Seat(s.id(), s.unitId(), s.positionId(), s.sort(), s.title(), s.reportsToSeatId(),
          s.holderUserId(), s.holderName(), s.plannedHolderName()));
    }
    Map<UUID, Assigner.Unit> units = new LinkedHashMap<>();
    for (Unit u : org.units(ws)) if (u.active()) units.put(u.id(), new Assigner.Unit(u.id(), u.parentId(), u.headSeatId(), u.name(), u.path()));
    Map<UUID, String> names = new HashMap<>();
    Map<UUID, Assigner.Away> away = new HashMap<>();
    for (Profile p : org.profiles(ws)) {
      names.put(p.userId(), p.displayName());
      boolean out = p.awayFrom() != null && !today.isBefore(p.awayFrom()) && (p.awayTo() == null || !today.isAfter(p.awayTo()));
      if (out) away.put(p.userId(), new Assigner.Away(p.standInUserId()));
    }
    UUID owner = null;
    for (Membership m : directory.members(ws)) {
      if (m.role() == WorkspaceRole.OWNER) owner = m.userId();
      if (!m.active()) away.putIfAbsent(m.userId(), new Assigner.Away(null));
      names.putIfAbsent(m.userId(), m.email());
    }
    UUID lastSeat = blueprintId == null || nodeId == null ? null : jobs.lastSeatFor(ws, blueprintId, nodeId).orElse(null);
    return new Assigner.Snapshot(seats, units, away, jobs.openStageCounts(ws), jobs.lastAssignedBySeat(ws), lastSeat, owner, names);
  }
}
