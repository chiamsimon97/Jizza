package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.PermissionDeniedException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.organization.OrgRecords;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.organization.OrgGrants.Effective;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Unit notes (spec 2.12): short notes a person pins to a unit ("Releases freeze on the 25th").
 * Members who hold a seat in the unit, or whose job-view scope covers it, may read them. Writing needs
 * job-management scope over the unit; the head of the unit and the Owner always may. Notes are written by
 * people only: no agent tool writes one, and nothing learns from them by itself.
 */
@Service
public class OrgUnitNoteUseCase {

  static final int BODY_MAX = 1000;
  private static final int PER_UNIT_MAX = 200;

  public record NoteView(UUID id, UUID unitId, String body, String authorName, Instant createdAt, boolean canDelete) {}

  public record NotePage(UUID unitId, String unitName, boolean canWrite, List<NoteView> notes) {}

  private final OrgGuard guard;
  private final OrgAccess access;
  private final OrgStore org;

  public OrgUnitNoteUseCase(OrgGuard guard, OrgAccess access, OrgStore org) {
    this.guard = guard;
    this.access = access;
    this.org = org;
  }

  @Transactional(readOnly = true)
  public NotePage list(Access who, UUID unitId) {
    var ctx = guard.enabled(who);
    OrgSnapshot snapshot = access.snapshot(ctx.workspaceId());
    Effective effective = access.effective(snapshot, ctx.workspaceId(), ctx.userId());
    Unit unit = readableUnit(ctx, snapshot, effective, unitId);
    boolean write = mayWrite(ctx, snapshot, effective, unit);
    List<NoteView> notes = new ArrayList<>();
    for (OrgRecords.UnitNote n : org.unitNotes(ctx.workspaceId(), unitId)) {
      notes.add(view(ctx, n, write));
    }
    return new NotePage(unit.id(), unit.name(), write, notes);
  }

  @Transactional
  public NoteView add(Access who, UUID unitId, String body) {
    var ctx = guard.enabled(who);
    OrgSnapshot snapshot = access.snapshot(ctx.workspaceId());
    Effective effective = access.effective(snapshot, ctx.workspaceId(), ctx.userId());
    Unit unit = readableUnit(ctx, snapshot, effective, unitId);
    if (!mayWrite(ctx, snapshot, effective, unit)) throw new PermissionDeniedException(Permissions.JOB_MANAGE_SCOPE, "org");
    String text = body == null ? "" : body.trim();
    if (text.isEmpty() || text.length() > BODY_MAX) {
      throw new ValidationException("A unit note is 1 to " + BODY_MAX + " characters.");
    }
    if (org.countUnitNotes(ctx.workspaceId(), unitId) >= PER_UNIT_MAX) {
      throw new ValidationException("This unit already has " + PER_UNIT_MAX + " notes. Remove some first.");
    }
    OrgRecords.UnitNote note = org.addUnitNote(ctx.workspaceId(), unitId, text, ctx.userId(), ctx.actorName());
    guard.changed(ctx, "unit_note_added", unit.name(), null, Json.obj().put("noteId", note.id().toString()));
    return view(ctx, note, true);
  }

  @Transactional
  public void delete(Access who, UUID unitId, UUID noteId) {
    var ctx = guard.enabled(who);
    OrgSnapshot snapshot = access.snapshot(ctx.workspaceId());
    Effective effective = access.effective(snapshot, ctx.workspaceId(), ctx.userId());
    Unit unit = readableUnit(ctx, snapshot, effective, unitId);
    OrgRecords.UnitNote note = org.unitNote(ctx.workspaceId(), noteId).filter(n -> n.unitId().equals(unitId))
        .orElseThrow(() -> new NotFoundException("Note", noteId));
    if (!mayWrite(ctx, snapshot, effective, unit)) throw new PermissionDeniedException(Permissions.JOB_MANAGE_SCOPE, "org");
    org.deleteUnitNote(ctx.workspaceId(), noteId);
    guard.changed(ctx, "unit_note_removed", unit.name(), Json.obj().put("noteId", note.id().toString()), null);
  }

  /** What the person may read across the account, newest first: the notes of every unit they may read. For agent tools. */
  @Transactional(readOnly = true)
  public List<AgentNote> readable(Access who, UUID onlyUnit) {
    var ctx = guard.enabled(who);
    OrgSnapshot snapshot = access.snapshot(ctx.workspaceId());
    Effective effective = access.effective(snapshot, ctx.workspaceId(), ctx.userId());
    List<AgentNote> out = new ArrayList<>();
    for (Unit unit : snapshot.units().values()) {
      if (onlyUnit != null && !onlyUnit.equals(unit.id())) continue;
      if (!mayRead(ctx, snapshot, effective, unit.id())) continue;
      for (OrgRecords.UnitNote n : org.unitNotes(ctx.workspaceId(), unit.id())) {
        out.add(new AgentNote(unit.id(), unit.name(), n.body(), n.authorName(), n.createdAt()));
      }
    }
    out.sort((a, b) -> b.createdAt().compareTo(a.createdAt()));
    return out.size() > 50 ? out.subList(0, 50) : out;
  }

  public record AgentNote(UUID unitId, String unit, String body, String author, Instant createdAt) {}

  private Unit readableUnit(OrgGuard.Ctx ctx, OrgSnapshot snapshot, Effective effective, UUID unitId) {
    Unit unit = unitId == null ? null : snapshot.units().get(unitId);
    if (unit == null || !mayRead(ctx, snapshot, effective, unitId)) throw new NotFoundException("Unit", unitId);
    return unit;
  }

  private boolean mayRead(OrgGuard.Ctx ctx, OrgSnapshot snapshot, Effective effective, UUID unitId) {
    if (ctx.role() == WorkspaceRole.OWNER) return true;
    for (Seat s : snapshot.seatsHeldBy(ctx.userId())) if (s.unitId().equals(unitId)) return true;
    return effective.coversUnit(Permissions.JOB_VIEW_SCOPE, snapshot, unitId);
  }

  private boolean mayWrite(OrgGuard.Ctx ctx, OrgSnapshot snapshot, Effective effective, Unit unit) {
    if (ctx.role() == WorkspaceRole.OWNER) return true;
    if (unit.headSeatId() != null) {
      Seat head = snapshot.seats().get(unit.headSeatId());
      if (head != null && ctx.userId().equals(head.holderUserId())) return true;
    }
    return effective.coversUnit(Permissions.JOB_MANAGE_SCOPE, snapshot, unit.id());
  }

  private NoteView view(OrgGuard.Ctx ctx, OrgRecords.UnitNote n, boolean write) {
    return new NoteView(n.id(), n.unitId(), n.body(), n.authorName(), n.createdAt(), write);
  }
}
