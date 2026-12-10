package com.jizza.engine.api.blueprint;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Storage for jobs and everything that hangs off them (spec 4.3). A job belongs to an organization;
 * every call names it, and a row of another account reads as missing. Events and comments are
 * append-only.
 */
public interface JobStore {

  record Job(UUID id, UUID workspaceId, String numberText, UUID blueprintId, int blueprintVersion, UUID parentJobId,
             UUID parentStageRunId, String title, String brief, String priority, LocalDate wantedBy,
             boolean confidential, String status, JsonNode startValues, JsonNode record, JsonNode tokens,
             int reworkCount, UUID postedByUserId, String postedByName, UUID postedFromSeatId, String closedReason,
             String closedNote, UUID duplicateOfJobId, Instant createdAt, Instant closedAt, long version) {
    public boolean open() { return "open".equals(status); }
  }

  record Run(UUID id, UUID workspaceId, UUID jobId, String nodeId, String nodeKind, String nodeLabel, int attempt,
             UUID unitId, UUID seatId, UUID assigneeUserId, String assigneeName, UUID actingForUserId, String status,
             JsonNode queue, Instant enteredAt, Instant startedAt, Instant dueAt, Instant doneAt, JsonNode returns,
             boolean returnsDraft, JsonNode checklist, String handoverNote, UUID childJobId, UUID intendedSeatId) {
    public boolean open() { return "waiting".equals(status) || "active".equals(status) || "queued".equals(status); }

    public boolean gate() { return "gate".equals(nodeKind); }
  }

  record Event(UUID id, UUID jobId, Instant at, UUID actorUserId, String actorName, String kind, UUID stageRunId,
               JsonNode payload) {}

  record Comment(UUID id, UUID jobId, UUID stageRunId, UUID authorUserId, String authorName, String body,
                 List<UUID> mentions, Instant createdAt) {}

  record Participant(UUID userId, String reason) {}

  record Attachment(UUID fileId, String filename, String contentType, Long sizeBytes, UUID stageRunId,
                    String addedByName, Instant addedAt) {}

  /** A person's open stage with the job it is on, for My work and the queues. */
  record Station(Run run, String jobNumber, String jobTitle, String priority, boolean confidential, UUID blueprintId,
                 UUID workspaceId) {}

  /** What a list asks for; the visible-jobs predicate is added by the caller. */
  /** One open stage of a job the caller may see, with the little of the job the panel shows. */
  record PanelRun(UUID jobId, String number, String title, String priority, boolean confidential, int reworkCount,
                  UUID blueprintId, int blueprintVersion, UUID runId, String nodeId, String nodeLabel, String nodeKind,
                  String status, int attempt, String assigneeName, boolean actingFor, Instant enteredAt, Instant dueAt) {}

  /** What "Where work waits" needs of one stage run: times and status only, never who held it. */
  record InsightRun(UUID blueprintId, String nodeId, String nodeLabel, String status, int attempt, Instant enteredAt,
                    Instant dueAt, Instant doneAt) {}

  record Filter(String status, UUID blueprintId, boolean mine, UUID me, String query, int limit, int offset) {}

  // ── Jobs ──────────────────────────────────────────────────────────────────

  /** The next number for the prefix, as text such as JOB-1. */
  String nextNumber(UUID workspaceId, String prefix);

  Job insertJob(UUID workspaceId, String numberText, UUID blueprintId, int blueprintVersion, UUID parentJobId,
                UUID parentStageRunId, String title, String brief, String priority, LocalDate wantedBy,
                boolean confidential, JsonNode startValues, JsonNode tokens, UUID postedByUserId,
                String postedByName, UUID postedFromSeatId);

  Optional<Job> job(UUID workspaceId, UUID id);

  /** The job row, locked until the transaction ends: every transition starts here. */
  Optional<Job> lockJob(UUID workspaceId, UUID id);

  Job saveState(UUID workspaceId, UUID id, JsonNode record, JsonNode tokens, int reworkCount);

  Job saveStartValues(UUID workspaceId, UUID id, String title, String brief, JsonNode startValues);

  Job update(UUID workspaceId, UUID id, String priority, LocalDate wantedBy);

  Job close(UUID workspaceId, UUID id, String status, String reason, String note, UUID duplicateOf);

  /** Every open stage of the open jobs the predicate allows, newest job first, up to {@code limit}. */
  List<PanelRun> openStageRuns(UUID workspaceId, String visibleSql, Map<String, Object> params, int limit);

  /** Stage runs the predicate allows (it names {@code r} for the run and {@code j} for its job): open, or entered since. */
  List<InsightRun> insightRuns(UUID workspaceId, String scopeSql, Map<String, Object> params, Instant since, int limit);

  List<Job> list(UUID workspaceId, String visibleSql, Map<String, Object> params, Filter filter);

  List<Job> children(UUID workspaceId, UUID parentJobId);

  /** The open child job that a parent stage run is waiting on, if any. */
  Optional<Job> openChildOfRun(UUID workspaceId, UUID parentStageRunId);

  /** Whether an open job on this version of the blueprint has not yet reached the step (spec 5.8 contract check). */
  boolean hasOpenJobNotReached(UUID workspaceId, UUID blueprintId, int version, String nodeId);

  /** How many open jobs run on each version of the blueprint; a version nobody runs on is left out. */
  java.util.Map<Integer, Integer> openJobCountsByVersion(UUID workspaceId, UUID blueprintId);

  // ── Stage runs ────────────────────────────────────────────────────────────

  List<Run> runs(UUID workspaceId, UUID jobId);

  List<Run> runsOf(UUID workspaceId, Set<UUID> jobIds);

  Optional<Run> run(UUID workspaceId, UUID runId);

  Run insertRun(UUID workspaceId, UUID jobId, String nodeId, String nodeKind, String nodeLabel, int attempt,
                UUID unitId, UUID seatId, UUID assigneeUserId, String assigneeName, UUID actingForUserId,
                String status, JsonNode queue, JsonNode checklist);

  Run assign(UUID workspaceId, UUID runId, UUID seatId, UUID assigneeUserId, String assigneeName, UUID actingForUserId,
             String status);

  Run start(UUID workspaceId, UUID runId);

  Run saveReturns(UUID workspaceId, UUID runId, JsonNode returns, boolean draft);

  Run finish(UUID workspaceId, UUID runId, String status, JsonNode returns);

  Run setDue(UUID workspaceId, UUID runId, Instant dueAt);

  /** Moves an open stage to a person: seat, acting-for, the seat it was meant for, and the hand-over note. Clears a started stage. */
  Run move(UUID workspaceId, UUID runId, UUID seatId, UUID assigneeUserId, String assigneeName, UUID actingForUserId,
           UUID intendedSeatId, String status, String handoverNote);

  /** Clears who acts for whom on a stage that stays where it is. */
  void clearActingFor(UUID workspaceId, UUID runId);

  /** Sets the seat a stage was meant for, when a vacancy sent it elsewhere. */
  void setIntendedSeat(UUID workspaceId, UUID runId, UUID seatId);

  /** Open stage runs assigned to a person. */
  List<Run> openRunsOf(UUID workspaceId, UUID userId);

  /** Open stage runs a person holds for someone else. */
  List<Run> openRunsActingFor(UUID workspaceId, UUID userId);

  /** Open stage runs of a seat: held through it, or meant for it while it was vacant. */
  List<Run> openRunsOfSeat(UUID workspaceId, UUID seatId);

  /** Sets the due time and the next notice time of a stage run; notices already sent are kept. */
  void setClock(UUID workspaceId, UUID runId, Instant dueAt, Instant nextNoticeAt);

  /** Records a notice as sent and sets the next one (null when none is left). */
  void noticeSent(UUID workspaceId, UUID runId, String notice, Instant nextNoticeAt);

  /** Notices already sent for a stage run: queue, reminder, past_due, up. */
  java.util.Set<String> noticesSent(UUID workspaceId, UUID runId);

  /** Open stage runs, in every account, whose next notice time has passed. */
  List<Run> dueForNotice(Instant now, int limit);

  /** The same for one account. */
  List<Run> dueForNotice(UUID workspaceId, Instant now, int limit);

  /** Every open stage run of an account, for recomputing clocks after a calendar change. */
  List<Run> openRuns(UUID workspaceId);

  Map<String, Integer> attempts(UUID workspaceId, UUID jobId);

  /** People who held any attempt of these stages of the job. */
  Set<UUID> holdersOf(UUID workspaceId, UUID jobId, Set<String> nodeIds);

  /** Each person's open stages in the organization, for "least busy". */
  Map<UUID, Integer> openStageCounts(UUID workspaceId);

  /** When each seat last got a stage, for ties. */
  Map<UUID, Instant> lastAssignedBySeat(UUID workspaceId);

  /** The seat that last got this stage of this blueprint, for round robin. */
  Optional<UUID> lastSeatFor(UUID workspaceId, UUID blueprintId, String nodeId);

  /** A person's open stages (waiting or started) in one organization. */
  List<Station> assignedTo(UUID workspaceId, UUID userId);

  /** Stages waiting in a queue, with their jobs. */
  List<Station> queued(UUID workspaceId);

  Map<Integer, Integer> runningJobsByVersion(UUID workspaceId, UUID blueprintId);

  // ── Participants, events, comments, files ─────────────────────────────────

  void addParticipant(UUID workspaceId, UUID jobId, UUID userId, String reason);

  void removeParticipant(UUID workspaceId, UUID jobId, UUID userId, String reason);

  List<Participant> participants(UUID workspaceId, UUID jobId);

  void addEvent(UUID workspaceId, UUID jobId, UUID actorUserId, String actorName, String kind, UUID stageRunId,
                JsonNode payload);

  List<Event> events(UUID workspaceId, UUID jobId);

  /** The organization's events of these kinds since [since], newest first (Organization mode summaries). */
  default List<Event> eventsOfKinds(UUID workspaceId, java.util.Collection<String> kinds, Instant since, int limit) {
    return List.of();
  }

  /** Whether the person's view of the job was already written today (confidential jobs, spec 8.4). */
  boolean viewedToday(UUID workspaceId, UUID jobId, UUID userId);

  Comment addComment(UUID workspaceId, UUID jobId, UUID stageRunId, UUID authorUserId, String authorName, String body,
                     List<UUID> mentions);

  List<Comment> comments(UUID workspaceId, UUID jobId);

  /** Makes a file the uploader owns part of the job, and the organization's from now on. */
  void attach(UUID workspaceId, UUID jobId, UUID fileId, UUID stageRunId, UUID addedByUserId, String addedByName);

  boolean fileOwnedBy(UUID fileId, UUID userId);

  List<Attachment> attachments(UUID workspaceId, UUID jobId);
}
