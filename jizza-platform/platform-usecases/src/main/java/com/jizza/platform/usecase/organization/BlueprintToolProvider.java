package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.activity.Activity;
import com.jizza.engine.api.activity.ActivityTypes;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.autonomy.ActionTypeSource;
import com.jizza.engine.api.autonomy.GuardrailScope;
import com.jizza.engine.api.blueprint.JobStore;
import com.jizza.engine.api.dto.AgentDto;
import com.jizza.engine.api.enums.ActionType;
import com.jizza.engine.api.enums.AutonomyRule;
import com.jizza.engine.api.error.JizzaException;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.organization.OrgRecords;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.tool.JsonSchemas;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.tool.ToolProvider;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.tool.ToolSpec;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workflow.WorkflowRegistry;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * A person's own agent and workflows working on their Blueprints work, in their Individual account.
 *
 * <p>Every call acts as the person, at the person's own view level, through the same use case the
 * screens use, so a stage's rules (who may fill it, who may hand it back) hold here too. A call is
 * refused unless the person is an active member of the account, Blueprints is on for it, the
 * organization lets members' agents read its jobs, and the job is not confidential. What is done is
 * recorded on the job as done by the person's workflow or agent. Filling in and starting a stage are
 * allowed by default; handing back and sending back ask first.
 */
@Component
public class BlueprintToolProvider implements ToolProvider, ActionTypeSource {

  public static final String MY_WORK = "org_my_work";
  public static final String JOB_READ = "org_job_read";
  public static final String STAGE_FILL = "org_stage_fill";
  public static final String STAGE_START = "org_stage_start";
  public static final String STAGE_HAND_BACK = "org_stage_hand_back";
  public static final String STAGE_SEND_BACK = "org_stage_send_back";

  private static final Map<String, ActionType> TYPES = Map.of(
      MY_WORK, ActionType.READ,
      JOB_READ, ActionType.READ,
      STAGE_FILL, ActionType.UPDATE,
      STAGE_START, ActionType.UPDATE,
      STAGE_HAND_BACK, ActionType.SEND,
      STAGE_SEND_BACK, ActionType.SEND);

  private static final String REFUSED = "not allowed by ";

  private final AgentDirectory agents;
  private final WorkspaceDirectory directory;
  private final OrgStore org;
  private final JobStore jobs;
  private final JobUseCase jobUseCase;
  private final ObjectProvider<WorkflowRegistry> workflows;

  public BlueprintToolProvider(AgentDirectory agents, WorkspaceDirectory directory, OrgStore org, JobStore jobs,
                               JobUseCase jobUseCase, ObjectProvider<WorkflowRegistry> workflows) {
    this.agents = agents;
    this.directory = directory;
    this.org = org;
    this.jobs = jobs;
    this.jobUseCase = jobUseCase;
    this.workflows = workflows;
  }

  @Override
  public List<ToolSpec> toolsFor(UUID agentId) {
    Optional<AgentDto> agent = agents.byId(agentId);
    if (agent.isEmpty() || accounts(agent.get().userId()).isEmpty()) return List.of();
    ObjectNode org = JsonSchemas.string("The organization account. Needed only when the person is in more than one.");
    ObjectNode job = JsonSchemas.string("The job's id.");
    ObjectNode run = JsonSchemas.string("The stage's id; left out, the person's one open stage on the job.");
    return List.of(
        new ToolSpec(MY_WORK, "List the person's open stages in organization accounts that let agents read jobs: "
            + "job number, title, stage, due time. Confidential jobs are left out.",
            JsonSchemas.object(props("organizationId", org), List.of()), false, false),
        new ToolSpec(JOB_READ, "Read a job at the person's own view level: its fields, the stage's form, the "
            + "history. Not for confidential jobs.",
            JsonSchemas.object(props("organizationId", org, "jobId", job), List.of("jobId")), false, false),
        new ToolSpec(STAGE_FILL, "Save values into the stage's return fields as a draft, without handing it back.",
            JsonSchemas.object(props("organizationId", org, "jobId", job, "runId", run,
                "fields", JsonSchemas.objectSchema("The return fields, by key.")), List.of("jobId", "fields")),
            true, false),
        new ToolSpec(STAGE_START, "Mark the person's stage as started.",
            JsonSchemas.object(props("organizationId", org, "jobId", job, "runId", run), List.of("jobId")),
            true, false),
        new ToolSpec(STAGE_HAND_BACK, "Hand the stage back as done, with any remaining return fields.",
            JsonSchemas.object(props("organizationId", org, "jobId", job, "runId", run,
                "fields", JsonSchemas.objectSchema("Return fields still to fill, by key.")), List.of("jobId")),
            true, false),
        new ToolSpec(STAGE_SEND_BACK, "Send the stage back to an earlier stage, with a reason.",
            JsonSchemas.object(props("organizationId", org, "jobId", job, "runId", run,
                "target", JsonSchemas.string("The stage to send it back to; left out, the one before."),
                "reason", JsonSchemas.string("Why it is sent back.")), List.of("jobId", "reason")),
            true, false));
  }

  @Override
  public boolean supports(UUID agentId, String toolName) {
    return TYPES.containsKey(toolName);
  }

  @Override
  public boolean redactArguments(String toolName) {
    return true;
  }

  @Override
  public Optional<ActionType> actionTypeOf(UUID agentId, String toolRef) {
    return Optional.ofNullable(TYPES.get(toolRef));
  }

  @Override
  public Optional<AutonomyRule> defaultRule(UUID agentId, String toolRef) {
    return switch (toolRef == null ? "" : toolRef) {
      case STAGE_FILL, STAGE_START -> Optional.of(AutonomyRule.ALLOW);
      case STAGE_HAND_BACK, STAGE_SEND_BACK -> Optional.of(AutonomyRule.ASK);
      default -> Optional.empty();
    };
  }

  @Override
  public ToolResult invoke(UUID agentId, ToolCall call) {
    Optional<AgentDto> agent = agents.byId(agentId);
    if (agent.isEmpty()) return ToolResult.error("Unknown agent");
    UUID user = agent.get().userId();
    JsonNode args = call.args() == null ? Json.obj() : call.args();
    List<Membership> mine = accounts(user);
    Membership account;
    try {
      account = account(user, args, mine);
    } catch (IllegalArgumentException e) {
      return ToolResult.error(e.getMessage());
    }
    if (account == null) return ToolResult.error(REFUSED + "the organization");
    String blocked = blocked(account);
    if (blocked != null) return ToolResult.error(blocked);
    Access who = new Access(user, account.workspaceId());
    try (OrgGuard.Via via = OrgGuard.via(label(agent.get()))) {
      ToolResult result = run(call.name(), args, who, user, mine);
      if (result.ok()) {
        Activity.emit(ActivityTypes.ORG_CONTENT, agentId, agent.get().name(),
            p -> p.put("workspaceId", account.workspaceId().toString()));
      }
      return result;
    } catch (JizzaException e) {
      return ToolResult.error(e.getMessage());
    }
  }

  private ToolResult run(String tool, JsonNode args, Access who, UUID user, List<Membership> mine) {
    return switch (tool) {
      case MY_WORK -> ToolResult.ok(myWork(who, user));
      case JOB_READ -> {
        UUID jobId = uuid(args, "jobId");
        if (jobId == null) yield ToolResult.error("jobId is needed");
        String why = confidential(who, jobId);
        if (why != null) yield ToolResult.error(why);
        yield ToolResult.ok(Json.toNode(jobUseCase.get(who, jobId)));
      }
      case STAGE_FILL, STAGE_START, STAGE_HAND_BACK, STAGE_SEND_BACK -> stage(tool, args, who, user);
      default -> ToolResult.error("Unknown organization tool " + tool);
    };
  }

  private ToolResult stage(String tool, JsonNode args, Access who, UUID user) {
    UUID jobId = uuid(args, "jobId");
    if (jobId == null) return ToolResult.error("jobId is needed");
    String why = confidential(who, jobId);
    if (why != null) return ToolResult.error(why);
    UUID runId = uuid(args, "runId");
    if (runId == null) {
      List<JobStore.Run> open = jobs.openRunsOf(who.workspaceId(), user).stream()
          .filter(r -> jobId.equals(r.jobId())).toList();
      if (open.size() != 1) {
        return ToolResult.error(open.isEmpty() ? "You have no open stage on this job."
            : "You have more than one open stage on this job; say which with runId.");
      }
      runId = open.get(0).id();
    }
    JsonNode fields = args.hasNonNull("fields") && args.get("fields").isObject() ? args.get("fields") : Json.obj();
    JobUseCase.JobView view = switch (tool) {
      case STAGE_FILL -> jobUseCase.saveDraft(who, jobId, runId, fields);
      case STAGE_START -> jobUseCase.start(who, jobId, runId);
      case STAGE_HAND_BACK -> jobUseCase.handBack(who, jobId, runId, fields);
      default -> jobUseCase.sendBack(who, jobId, runId,
          args.hasNonNull("target") ? args.get("target").asText() : null, args.path("reason").asText(""));
    };
    ObjectNode out = Json.obj();
    out.put("job", view.number()).put("status", view.status());
    out.put("done", switch (tool) {
      case STAGE_FILL -> "Saved as a draft.";
      case STAGE_START -> "Started.";
      case STAGE_HAND_BACK -> "Handed back.";
      default -> "Sent back.";
    });
    return ToolResult.ok(out);
  }

  private JsonNode myWork(Access who, UUID user) {
    ObjectNode out = Json.obj();
    ArrayNode items = out.putArray("items");
    for (JobUseCase.WorkGroup group : jobUseCase.myWork(user).groups()) {
      if (!group.workspaceId().equals(who.workspaceId())) continue;
      for (JobUseCase.WorkItem w : group.assigned()) {
        if (jobs.job(who.workspaceId(), w.jobId()).map(JobStore.Job::confidential).orElse(true)) continue;
        items.addObject().put("organization", group.account()).put("organizationId", group.workspaceId().toString())
            .put("jobId", w.jobId().toString()).put("runId", w.runId().toString())
            .put("job", w.jobNumber()).put("title", w.jobTitle()).put("stage", w.stage())
            .put("status", w.status()).put("dueAt", w.dueAt() == null ? null : w.dueAt().toString());
      }
    }
    return out;
  }

  /** Why a call may not read or touch the job, or null. */
  private String confidential(Access who, UUID jobId) {
    Optional<JobStore.Job> job = jobs.job(who.workspaceId(), jobId);
    if (job.isEmpty()) return "That job was not found.";
    if (job.get().confidential()) return REFUSED + "this job: it is confidential";
    return null;
  }

  /** The organizations a person's agent may work in: active member, Blueprints on, agents may read. */
  private List<Membership> accounts(UUID user) {
    List<Membership> out = new ArrayList<>();
    for (Membership m : directory.membershipsOf(user)) {
      if (m.active() && m.workspaceType().hasMembers() && org.settings(m.workspaceId()).isPresent()) out.add(m);
    }
    return out;
  }

  private Membership account(UUID user, JsonNode args, List<Membership> mine) {
    UUID named = uuid(args, "organizationId");
    if (named != null) {
      return mine.stream().filter(m -> m.workspaceId().equals(named)).findFirst().orElse(null);
    }
    if (mine.size() == 1) return mine.get(0);
    if (mine.isEmpty()) return null;
    throw new IllegalArgumentException("You are in more than one organization: say which with organizationId.");
  }

  private String blocked(Membership account) {
    Optional<OrgRecords.Settings> settings = org.settings(account.workspaceId());
    if (settings.isEmpty() || !settings.get().agentsMayRead()) return REFUSED + account.workspaceName();
    return null;
  }

  private String label(AgentDto agent) {
    GuardrailScope.Frame frame = GuardrailScope.current();
    if (frame != null && frame.workflowId() != null) {
      WorkflowRegistry registry = workflows.getIfAvailable();
      if (registry != null) {
        return registry.find(frame.workflowId()).map(w -> "workflow " + w.name()).orElse("workflow");
      }
      return "workflow";
    }
    return "agent";
  }

  private static UUID uuid(JsonNode args, String key) {
    if (args == null || !args.hasNonNull(key)) return null;
    try {
      return UUID.fromString(args.get(key).asText());
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static Map<String, JsonNode> props(Object... pairs) {
    Map<String, JsonNode> map = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], (JsonNode) pairs[i + 1]);
    return map;
  }
}
