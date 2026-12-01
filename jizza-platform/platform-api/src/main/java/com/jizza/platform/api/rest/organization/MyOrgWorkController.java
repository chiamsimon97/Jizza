package com.jizza.platform.api.rest.organization;

import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentUser;
import com.jizza.platform.api.rest.organization.OrganizationJobController.DecideRequest;
import com.jizza.platform.api.rest.organization.OrganizationJobController.MessageRequest;
import com.jizza.platform.api.rest.organization.OrganizationJobController.ReturnsRequest;
import com.jizza.platform.api.rest.organization.OrganizationJobController.SendBackRequest;
import com.jizza.platform.usecase.organization.JobUseCase;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * My work (spec 2.10, 5.12): the caller's open stages across every shared account they belong to, and
 * the stage actions, from their Individual account. These routes name the shared account in the path
 * and check the caller's membership of <em>that</em> account, not the one the session is acting in.
 */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/me/org-work")
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class MyOrgWorkController {

  public record Status(boolean enabled) {}

  private final JobUseCase jobs;

  public MyOrgWorkController(JobUseCase jobs) {
    this.jobs = jobs;
  }

  private static Access in(UUID workspaceId) {
    return new Access(CurrentUser.userId(), workspaceId);
  }

  @GetMapping("/status")
  public Status status() {
    return new Status(jobs.myWorkStatus(CurrentUser.userId()));
  }

  @GetMapping
  public JobUseCase.MyWork myWork() {
    return jobs.myWork(CurrentUser.userId());
  }

  @GetMapping("/{workspaceId}/jobs/{jobId}")
  public JobUseCase.JobView job(@PathVariable UUID workspaceId, @PathVariable UUID jobId) {
    return jobs.get(in(workspaceId), jobId);
  }

  /** Posts a job as the caller, from the Individual account: what the chat card's Post button calls after the person confirms. */
  @PostMapping("/{workspaceId}/jobs")
  @ResponseStatus(HttpStatus.CREATED)
  public JobUseCase.JobView post(@PathVariable UUID workspaceId, @RequestBody OrganizationJobController.PostRequest r) {
    return jobs.post(in(workspaceId), new JobUseCase.PostJob(r.blueprintId(), r.title(), r.brief(), r.priority(),
        r.wantedBy(), r.confidential(), r.startValues(), r.fromSeatId()));
  }

  @PostMapping("/{workspaceId}/stages/{runId}/start")
  public JobUseCase.JobView start(@PathVariable UUID workspaceId, @PathVariable UUID runId) {
    Access a = in(workspaceId);
    return jobs.start(a, jobs.jobOfRun(a, runId), runId);
  }

  @PostMapping("/{workspaceId}/stages/{runId}/claim")
  public JobUseCase.JobView claim(@PathVariable UUID workspaceId, @PathVariable UUID runId) {
    Access a = in(workspaceId);
    return jobs.claim(a, jobs.jobOfRun(a, runId), runId);
  }

  @PostMapping("/{workspaceId}/stages/{runId}/release")
  public JobUseCase.JobView release(@PathVariable UUID workspaceId, @PathVariable UUID runId) {
    Access a = in(workspaceId);
    return jobs.release(a, jobs.jobOfRun(a, runId), runId);
  }

  @PutMapping("/{workspaceId}/stages/{runId}/draft")
  public JobUseCase.JobView draft(@PathVariable UUID workspaceId, @PathVariable UUID runId, @RequestBody ReturnsRequest r) {
    Access a = in(workspaceId);
    return jobs.saveDraft(a, jobs.jobOfRun(a, runId), runId, r.returns());
  }

  @PostMapping("/{workspaceId}/stages/{runId}/hand-back")
  public JobUseCase.JobView handBack(@PathVariable UUID workspaceId, @PathVariable UUID runId, @RequestBody ReturnsRequest r) {
    Access a = in(workspaceId);
    return jobs.handBack(a, jobs.jobOfRun(a, runId), runId, r.returns());
  }

  @PostMapping("/{workspaceId}/stages/{runId}/send-back")
  public JobUseCase.JobView sendBack(@PathVariable UUID workspaceId, @PathVariable UUID runId, @RequestBody SendBackRequest r) {
    Access a = in(workspaceId);
    return jobs.sendBack(a, jobs.jobOfRun(a, runId), runId, r.target(), r.reason());
  }

  @PostMapping("/{workspaceId}/stages/{runId}/pass-on")
  public JobUseCase.JobView passOn(@PathVariable UUID workspaceId, @PathVariable UUID runId,
                                   @RequestBody OrganizationJobController.PassOnRequest r) {
    Access a = in(workspaceId);
    return jobs.passOn(a, jobs.jobOfRun(a, runId), runId, r.unitId(), r.seatId(), r.note());
  }

  @PostMapping("/{workspaceId}/stages/{runId}/decide")
  public JobUseCase.JobView decide(@PathVariable UUID workspaceId, @PathVariable UUID runId, @RequestBody DecideRequest r) {
    Access a = in(workspaceId);
    return jobs.decide(a, jobs.jobOfRun(a, runId), runId, r.decision(), r.comment(), r.sendBackTo());
  }

  @PostMapping("/{workspaceId}/stages/{runId}/ask-help")
  public JobUseCase.JobView askHelp(@PathVariable UUID workspaceId, @PathVariable UUID runId, @RequestBody MessageRequest r) {
    Access a = in(workspaceId);
    return jobs.askHelp(a, jobs.jobOfRun(a, runId), runId, r.message());
  }
}
