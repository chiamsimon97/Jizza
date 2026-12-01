package com.jizza.platform.api.rest.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.usecase.organization.AdhocUseCase;
import com.jizza.platform.usecase.organization.BlueprintUseCase;
import com.jizza.platform.usecase.organization.JobUseCase;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Jobs in the account the caller is acting in (spec 5.12): post, list, the job page at the caller's
 * view level, the stage actions and collaboration. Open to every role: what a person sees and may do
 * comes from {@code OrgAccess}; a job they may not see answers 404.
 */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/organization")
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrganizationJobController {

  private final JobUseCase jobs;
  private final AdhocUseCase adhoc;

  public OrganizationJobController(JobUseCase jobs, AdhocUseCase adhoc) {
    this.jobs = jobs;
    this.adhoc = adhoc;
  }

  public record PostRequest(UUID blueprintId, String title, String brief, String priority, LocalDate wantedBy,
                            Boolean confidential, JsonNode startValues, UUID fromSeatId) {}

  public record ReturnsRequest(JsonNode returns) {}

  public record SendBackRequest(String target, String reason) {}

  public record PassOnRequest(UUID unitId, UUID seatId, String note) {}

  public record DecideRequest(String decision, String comment, String sendBackTo) {}

  public record MessageRequest(String message) {}

  public record CommentRequest(String body, UUID stageRunId, List<UUID> mentions) {}

  public record FileRequest(UUID fileId, UUID stageRunId) {}

  public record ParticipantRequest(UUID userId) {}

  public record UpdateRequest(String priority, LocalDate wantedBy, JobUseCase.Cancel cancel) {}

  public record ReassignRequest(UUID seatId) {}

  public record ResendRequest(String title, String brief, JsonNode startValues) {}

  @GetMapping("/jobs")
  public JobUseCase.JobPage list(@RequestParam(required = false) String status, @RequestParam(required = false) UUID blueprintId,
                                 @RequestParam(defaultValue = "false") boolean mine, @RequestParam(required = false) String q,
                                 @RequestParam(defaultValue = "50") int limit, @RequestParam(defaultValue = "0") int offset) {
    return jobs.list(CurrentWorkspace.access(), status, blueprintId, mine, q, limit, offset);
  }

  @PostMapping("/jobs")
  @ResponseStatus(HttpStatus.CREATED)
  public JobUseCase.JobView post(@RequestBody PostRequest r) {
    return jobs.post(CurrentWorkspace.access(), new JobUseCase.PostJob(r.blueprintId(), r.title(), r.brief(), r.priority(),
        r.wantedBy(), r.confidential(), r.startValues(), r.fromSeatId()));
  }

  @GetMapping("/jobs/{id}")
  public JobUseCase.JobView get(@PathVariable UUID id) {
    return jobs.get(CurrentWorkspace.access(), id);
  }

  @PutMapping("/jobs/{id}")
  public JobUseCase.JobView update(@PathVariable UUID id, @RequestBody UpdateRequest r) {
    return jobs.update(CurrentWorkspace.access(), id, new JobUseCase.Update(r.priority(), r.wantedBy(), r.cancel()));
  }

  @PostMapping("/jobs/{id}/resend")
  public JobUseCase.JobView resend(@PathVariable UUID id, @RequestBody ResendRequest r) {
    return jobs.resend(CurrentWorkspace.access(), id, r.title(), r.brief(), r.startValues());
  }

  // ── Stage actions ─────────────────────────────────────────────────────────

  @PostMapping("/jobs/{id}/stages/{runId}/start")
  public JobUseCase.JobView start(@PathVariable UUID id, @PathVariable UUID runId) {
    return jobs.start(CurrentWorkspace.access(), id, runId);
  }

  @PostMapping("/jobs/{id}/stages/{runId}/claim")
  public JobUseCase.JobView claim(@PathVariable UUID id, @PathVariable UUID runId) {
    return jobs.claim(CurrentWorkspace.access(), id, runId);
  }

  @PostMapping("/jobs/{id}/stages/{runId}/release")
  public JobUseCase.JobView release(@PathVariable UUID id, @PathVariable UUID runId) {
    return jobs.release(CurrentWorkspace.access(), id, runId);
  }

  @PutMapping("/jobs/{id}/stages/{runId}/draft")
  public JobUseCase.JobView draft(@PathVariable UUID id, @PathVariable UUID runId, @RequestBody ReturnsRequest r) {
    return jobs.saveDraft(CurrentWorkspace.access(), id, runId, r.returns());
  }

  @PostMapping("/jobs/{id}/stages/{runId}/hand-back")
  public JobUseCase.JobView handBack(@PathVariable UUID id, @PathVariable UUID runId, @RequestBody ReturnsRequest r) {
    return jobs.handBack(CurrentWorkspace.access(), id, runId, r.returns());
  }

  @PostMapping("/jobs/{id}/stages/{runId}/send-back")
  public JobUseCase.JobView sendBack(@PathVariable UUID id, @PathVariable UUID runId, @RequestBody SendBackRequest r) {
    return jobs.sendBack(CurrentWorkspace.access(), id, runId, r.target(), r.reason());
  }

  @PostMapping("/jobs/{id}/stages/{runId}/pass-on")
  public JobUseCase.JobView passOn(@PathVariable UUID id, @PathVariable UUID runId, @RequestBody PassOnRequest r) {
    return jobs.passOn(CurrentWorkspace.access(), id, runId, r.unitId(), r.seatId(), r.note());
  }

  /** Turns a finished ad-hoc job into a draft blueprint, one stage for each pass. Nothing is published. */
  @PostMapping("/jobs/{id}/to-blueprint")
  @ResponseStatus(HttpStatus.CREATED)
  public BlueprintUseCase.Detail toBlueprint(@PathVariable UUID id, @RequestBody(required = false) AdhocUseCase.ToBlueprint r) {
    return adhoc.toBlueprint(CurrentWorkspace.access(), id, r);
  }

  @PostMapping("/jobs/{id}/stages/{runId}/decide")
  public JobUseCase.JobView decide(@PathVariable UUID id, @PathVariable UUID runId, @RequestBody DecideRequest r) {
    return jobs.decide(CurrentWorkspace.access(), id, runId, r.decision(), r.comment(), r.sendBackTo());
  }

  @PostMapping("/jobs/{id}/stages/{runId}/ask-help")
  public JobUseCase.JobView askHelp(@PathVariable UUID id, @PathVariable UUID runId, @RequestBody MessageRequest r) {
    return jobs.askHelp(CurrentWorkspace.access(), id, runId, r.message());
  }

  @PostMapping("/jobs/{id}/stages/{runId}/open-child")
  public JobUseCase.JobView openChild(@PathVariable UUID id, @PathVariable UUID runId) {
    return jobs.openChild(CurrentWorkspace.access(), id, runId);
  }

  @PostMapping("/jobs/{id}/stages/{runId}/reassign")
  public JobUseCase.JobView reassign(@PathVariable UUID id, @PathVariable UUID runId, @RequestBody ReassignRequest r) {
    return jobs.reassign(CurrentWorkspace.access(), id, runId, r.seatId());
  }

  // ── Collaboration ─────────────────────────────────────────────────────────

  @PostMapping("/jobs/{id}/comments")
  public JobUseCase.JobView comment(@PathVariable UUID id, @RequestBody CommentRequest r) {
    return jobs.comment(CurrentWorkspace.access(), id, r.stageRunId(), r.body(), r.mentions());
  }

  @PostMapping("/jobs/{id}/files")
  public JobUseCase.JobView attach(@PathVariable UUID id, @RequestBody FileRequest r) {
    return jobs.attachFile(CurrentWorkspace.access(), id, r.stageRunId(), r.fileId());
  }

  @PostMapping("/jobs/{id}/participants")
  public JobUseCase.JobView addParticipant(@PathVariable UUID id, @RequestBody ParticipantRequest r) {
    return jobs.addParticipant(CurrentWorkspace.access(), id, r.userId());
  }

  @DeleteMapping("/jobs/{id}/participants/{userId}")
  public JobUseCase.JobView removeParticipant(@PathVariable UUID id, @PathVariable UUID userId) {
    return jobs.removeParticipant(CurrentWorkspace.access(), id, userId);
  }

  @GetMapping("/units/{id}/queue")
  public List<JobUseCase.QueueItem> queue(@PathVariable UUID id) {
    return jobs.queue(CurrentWorkspace.access(), id);
  }
}
