package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.blueprint.BlueprintStore;
import com.jizza.engine.api.blueprint.JobStore;
import com.jizza.engine.api.blueprint.JobStore.Job;
import com.jizza.engine.api.blueprint.JobStore.Run;
import com.jizza.engine.api.dto.WorkflowDto;
import com.jizza.engine.api.enums.NotificationKind;
import com.jizza.engine.api.notification.NotificationBus;
import com.jizza.engine.api.notification.NotificationContext;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workflow.WorkflowEngine;
import com.jizza.engine.api.workflow.WorkflowRegistry;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * "When a job reaches me": starts the workflows a person turned on for it, in their own Individual
 * account, once per assignment. A stage that waits in a queue starts nothing until someone claims it.
 *
 * <p>What a run is told is only ids, the job number, the blueprint and stage names, the run id and
 * the due time. The job's own fields are read by the run's "Read job" step, under the person's own
 * view level, so nothing the person may not see travels in the trigger. A confidential job starts
 * nothing. The runs start once the assignment has committed, so they never read half a change.
 */
@Service
public class JobTriggerStarter {

  public static final String KIND = "org_job_reaches_me";

  private static final Logger log = LoggerFactory.getLogger(JobTriggerStarter.class);

  private final ObjectProvider<WorkflowRegistry> registry;
  private final ObjectProvider<WorkflowEngine> engine;
  private final JobStore jobs;
  private final BlueprintStore blueprints;
  private final OrgStore org;
  private final WorkspaceDirectory directory;
  private final ObjectProvider<NotificationBus> notifications;
  private final ExecutorService starter =
      Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("org-job-trigger-", 0).factory());

  public JobTriggerStarter(ObjectProvider<WorkflowRegistry> registry, ObjectProvider<WorkflowEngine> engine,
                           JobStore jobs, BlueprintStore blueprints, OrgStore org, WorkspaceDirectory directory,
                           ObjectProvider<NotificationBus> notifications) {
    this.registry = registry;
    this.engine = engine;
    this.jobs = jobs;
    this.blueprints = blueprints;
    this.org = org;
    this.directory = directory;
    this.notifications = notifications;
  }

  /** A pending start: the workflow, who it is for and what it is told. */
  private record Start(WorkflowDto workflow, UUID userId, ObjectNode input, String text, JsonNode detail) {}

  /** The person has been given the stage (or claimed it). Starts their matching workflows, once each. */
  public void assigned(UUID ws, Job job, Run run, UUID userId) {
    if (userId == null || job.confidential()) return;
    WorkflowRegistry workflows = registry.getIfAvailable();
    if (workflows == null || engine.getIfAvailable() == null) return;
    boolean member = directory.membership(ws, userId).filter(Membership::active).isPresent();
    if (!member) return;

    List<WorkflowDto> mine;
    try {
      mine = workflows.list(userId);
    } catch (RuntimeException e) {
      log.warn("Could not look up the workflows of a person a job reached", e);
      return;
    }
    List<Start> starts = new ArrayList<>();
    String blueprintName = blueprints.blueprint(ws, job.blueprintId()).map(b -> b.name()).orElse("");
    String unitName = run.unitId() == null ? null : org.unit(ws, run.unitId()).map(u -> u.name()).orElse(null);
    String account = directory.membership(ws, userId).map(Membership::workspaceName).orElse("");
    for (WorkflowDto w : mine) {
      if (!w.enabled() || !matches(w.triggerConfig(), ws, job, run)) continue;
      // One run per assignment: the job's timeline remembers which workflows were started for it.
      boolean already = jobs.events(ws, job.id()).stream().anyMatch(e -> "workflow_started".equals(e.kind())
          && run.id().equals(e.stageRunId()) && w.id().toString().equals(e.payload().path("workflowId").asText())
          && userId.toString().equals(e.payload().path("userId").asText()));
      if (already) continue;
      jobs.addEvent(ws, job.id(), userId, "Jizza", "workflow_started", run.id(),
          Json.obj().put("workflowId", w.id().toString()).put("workflow", w.name()).put("userId", userId.toString()));
      ObjectNode input = Json.obj();
      ObjectNode trigger = input.putObject("_trigger");
      trigger.put("kind", KIND).put("organizationId", ws.toString()).put("organization", account)
          .put("jobId", job.id().toString()).put("jobNumber", job.numberText())
          .put("blueprintId", job.blueprintId().toString()).put("blueprint", blueprintName)
          .put("stage", run.nodeLabel()).put("stageId", run.nodeId()).put("runId", run.id().toString());
      if (run.dueAt() != null) trigger.put("dueAt", run.dueAt().toString());
      String text = "Your workflow " + w.name() + " started on " + job.numberText()
          + (unitName == null ? "" : " · " + unitName);
      JsonNode detail = Json.obj().put("kind", "org_job").put("workspaceId", ws.toString())
          .put("jobId", job.id().toString()).put("stageRunId", run.id().toString());
      starts.add(new Start(w, userId, input, text, detail));
    }
    if (starts.isEmpty()) return;
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override public void afterCommit() { launch(starts); }
      });
    } else {
      launch(starts);
    }
  }

  private void launch(List<Start> starts) {
    for (Start s : starts) {
      starter.execute(() -> {
        try {
          WorkflowEngine runner = engine.getIfAvailable();
          if (runner == null) return;
          runner.start(s.workflow().id(), s.workflow().version(), s.input(), "org-job:" + s.userId());
          notifications.ifAvailable(bus -> bus.raise(NotificationKind.INFO, null,
              new NotificationContext(s.userId(), s.text(), s.detail(), null, s.workflow().id(), null, null, null)));
        } catch (RuntimeException e) {
          log.warn("Could not start workflow {} for a job that reached its owner", s.workflow().id(), e);
        }
      });
    }
  }

  /** Whether a workflow's trigger is "a job reaches me" and its filters (organization, blueprint, stage) match. */
  static boolean matches(JsonNode trigger, UUID ws, Job job, Run run) {
    if (trigger == null || !KIND.equals(trigger.path("kind").asText())) return false;
    if (!same(trigger.path("organizationId"), ws.toString())) return false;
    if (!same(trigger.path("blueprintId"), job.blueprintId().toString())) return false;
    JsonNode stage = trigger.path("stage");
    if (stage.isTextual() && !stage.asText().isBlank()) {
      String wanted = stage.asText().trim();
      return wanted.equalsIgnoreCase(run.nodeLabel()) || wanted.equals(run.nodeId());
    }
    return true;
  }

  private static boolean same(JsonNode filter, String value) {
    return !filter.isTextual() || filter.asText().isBlank() || filter.asText().equalsIgnoreCase(value);
  }

  /**
   * Makes "a job reaches me" start one of the person's workflows, narrowed to a blueprint and a stage
   * when given; a null organization takes the trigger off. The person must belong to the organization.
   */
  public WorkflowDto setTrigger(UUID userId, UUID workflowId, UUID ws, UUID blueprintId, String stage) {
    WorkflowRegistry workflows = registry.getIfAvailable();
    if (workflows == null || workflows.list(userId).stream().noneMatch(w -> w.id().equals(workflowId))) {
      throw new com.jizza.engine.api.error.NotFoundException("Workflow", workflowId);
    }
    if (ws == null) return workflows.setTriggerConfig(workflowId, null);
    if (directory.membership(ws, userId).filter(com.jizza.engine.api.workspace.Membership::active).isEmpty()
        || org.settings(ws).isEmpty()) {
      throw new com.jizza.engine.api.error.NotFoundException("Organization", ws);
    }
    var cfg = Json.obj().put("kind", KIND).put("organizationId", ws.toString());
    if (blueprintId != null) cfg.put("blueprintId", blueprintId.toString());
    if (stage != null && !stage.isBlank()) cfg.put("stage", stage.trim());
    return workflows.setTriggerConfig(workflowId, cfg);
  }

  /** The workflows the person has on this trigger for the organization. */
  public List<WorkflowDto> triggeredBy(UUID userId, UUID ws) {
    WorkflowRegistry workflows = registry.getIfAvailable();
    if (workflows == null) return List.of();
    List<WorkflowDto> out = new ArrayList<>();
    for (WorkflowDto w : workflows.list(userId)) {
      JsonNode t = w.triggerConfig();
      if (t != null && KIND.equals(t.path("kind").asText()) && same(t.path("organizationId"), ws.toString())) out.add(w);
    }
    return out;
  }

  /** Switches those workflows off for a person who left the organization; returns their names. */
  public List<String> switchOff(UUID userId, UUID ws) {
    WorkflowRegistry workflows = registry.getIfAvailable();
    List<String> names = new ArrayList<>();
    if (workflows == null) return names;
    for (WorkflowDto w : triggeredBy(userId, ws)) {
      // A workflow for any organization stays on for the others; only this one's own are turned off.
      if (!w.triggerConfig().path("organizationId").isTextual()) continue;
      if (!w.enabled()) continue;
      try {
        workflows.setEnabled(w.id(), false);
        names.add(w.name());
      } catch (RuntimeException e) {
        log.warn("Could not switch off workflow {} for a member who left", w.id(), e);
      }
    }
    return names;
  }
}
