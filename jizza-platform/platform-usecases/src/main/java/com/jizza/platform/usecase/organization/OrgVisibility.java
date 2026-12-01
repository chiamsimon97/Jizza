package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.platform.usecase.organization.JobFacts.FieldFact;
import com.jizza.platform.usecase.organization.JobFacts.QueuedClaim;
import com.jizza.platform.usecase.organization.JobFacts.StageFact;
import com.jizza.platform.usecase.organization.OrgGrants.Effective;
import com.jizza.platform.usecase.organization.OrgGrants.Grant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Who sees which job, as pure functions over a snapshot (spec 2.5, Fixture D). The three views are
 * Full, Progress and Brief; a confidential job is for its participants and the Owner only, and no
 * scope grant reaches it. Nothing here asks a model or reads a table.
 */
public final class OrgVisibility {

  private OrgVisibility() {}

  public static ViewLevel viewLevel(OrgSnapshot snapshot, Effective who, JobFacts job, JobFacts parent,
                                    List<JobFacts> children) {
    if (!who.member()) return ViewLevel.NONE;
    if (full(snapshot, who, job)) return ViewLevel.FULL;
    // Anyone with Full on a job has Progress on its child jobs, unless the child is confidential.
    if (parent != null && !job.confidential() && full(snapshot, who, parent)) return ViewLevel.PROGRESS;
    // Anyone who can see a child job has Brief on its parent.
    for (JobFacts child : children) if (full(snapshot, who, child)) return ViewLevel.BRIEF;
    // People who may claim a queued stage have Brief until it is claimed.
    if (!job.confidential()) for (QueuedClaim q : job.queued()) if (mayClaim(snapshot, who, q)) return ViewLevel.BRIEF;
    return ViewLevel.NONE;
  }

  /** Full: the Owner; a participant; or, for a job that is not confidential, a scope that reaches a stage run. */
  public static boolean full(OrgSnapshot snapshot, Effective who, JobFacts job) {
    if (!who.member()) return false;
    if (who.role() == WorkspaceRole.OWNER) return true;
    UUID user = who.userId();
    if (user.equals(job.postedByUserId()) || job.participantUserIds().contains(user)) return true;
    for (StageFact s : job.stages()) if (user.equals(s.assigneeUserId())) return true;
    // The seat a job was posted from follows its holder.
    if (job.postedFromSeatId() != null) {
      for (Seat seat : snapshot.seatsHeldBy(user)) if (seat.id().equals(job.postedFromSeatId())) return true;
    }
    if (job.confidential()) return false;
    Set<UUID> mySeats = new java.util.HashSet<>();
    for (Seat seat : snapshot.seatsHeldBy(user)) mySeats.add(seat.id());
    for (Grant g : who.of(Permissions.JOB_VIEW_SCOPE)) {
      for (StageFact s : job.stages()) {
        if (!s.reached()) continue;
        boolean reaches = g.scope() == com.jizza.engine.api.organization.OrgRecords.GrantScope.SEAT
            ? s.seatId() != null && mySeats.contains(s.seatId())
            : OrgGrants.covers(g, snapshot, s.unitId());
        if (reaches) return true;
      }
    }
    return false;
  }

  /** Whether the person holds a seat in the unit (or below) with one of the positions. */
  public static boolean mayClaim(OrgSnapshot snapshot, Effective who, QueuedClaim claim) {
    for (Seat seat : snapshot.seatsHeldBy(who.userId())) {
      boolean inUnit = claim.includeBelow() ? snapshot.unitInSubtreeOf(seat.unitId(), claim.unitId())
          : seat.unitId().equals(claim.unitId());
      boolean position = claim.positionIds().isEmpty() || claim.positionIds().contains(seat.positionId());
      if (inUnit && position) return true;
    }
    return false;
  }

  /**
   * A field marked "only these stages" is visible to the holders, past and present, of those stages,
   * to the person who entered it and to the Owner; to everyone else it is never sent (rule 6).
   */
  public static boolean fieldVisible(Effective who, JobFacts job, FieldFact field) {
    if (field.onlyStageNodeIds() == null || field.onlyStageNodeIds().isEmpty()) return true;
    if (!who.member()) return false;
    if (who.role() == WorkspaceRole.OWNER) return true;
    if (who.userId().equals(field.enteredByUserId())) return true;
    for (StageFact s : job.stages()) {
      if (who.userId().equals(s.assigneeUserId()) && field.onlyStageNodeIds().contains(s.nodeId())) return true;
    }
    return false;
  }
}
