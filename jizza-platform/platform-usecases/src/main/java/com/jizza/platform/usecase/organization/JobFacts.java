package com.jizza.platform.usecase.organization;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What the visibility rules need to know about one job. Built from the job's rows by the job
 * services (Phase 2) and in memory by tests.
 *
 * @param participantUserIds the poster, everyone who was ever assigned a stage and everyone added by name
 * @param stages every stage run that exists: a stage not reached yet gives nobody a view
 * @param queued the stages waiting in a queue, with who may claim each
 * @param parentJobId null for a job that is not a child
 */
public record JobFacts(UUID jobId, UUID parentJobId, boolean confidential, UUID postedByUserId,
                       UUID postedFromSeatId, Set<UUID> participantUserIds, List<StageFact> stages,
                       List<QueuedClaim> queued) {

  /**
   * A stage run: where it runs, which seat it is on and who holds or held it. A stage gives a scope
   * its view only once it is {@link #reached()}: not skipped, and not still waiting for its turn or
   * for someone to claim it from a queue (those people have Brief, see {@link QueuedClaim}).
   */
  public record StageFact(String nodeId, UUID unitId, UUID seatId, UUID assigneeUserId, String status) {
    public boolean reached() {
      return !"skipped".equals(status) && !"queued".equals(status) && !"waiting".equals(status);
    }
  }

  /** A queued stage: any member with one of the positions, in the unit (and below), may claim it. */
  public record QueuedClaim(UUID unitId, boolean includeBelow, Set<UUID> positionIds) {}

  /** A field marked "only these stages" (spec 2.5 rule 6), and the person who entered it. */
  public record FieldFact(String key, Set<String> onlyStageNodeIds, UUID enteredByUserId) {}
}
