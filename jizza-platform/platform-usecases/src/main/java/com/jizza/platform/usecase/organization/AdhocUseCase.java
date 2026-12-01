package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.blueprint.BlueprintCheck;
import com.jizza.engine.api.blueprint.BlueprintStore;
import com.jizza.engine.api.blueprint.BlueprintStore.Blueprint;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ad-hoc jobs (spec 2.6, 5.14): the built-in Ad-hoc blueprint, "Do it" once and pass it on, and turning
 * a finished ad-hoc job's trail into a draft blueprint. Nothing here calls a model: the draft is the
 * trail itself, one stage for each pass, in order.
 */
@Service
public class AdhocUseCase {

  public static final String NAME = "Ad-hoc";
  static final String KIND = "adhoc";
  static final String STAGE = "do_it";
  static final String UNIT_FIELD = "unit";
  static final String OUTCOME = "outcome";
  /** Passing it on again and again is allowed, up to this many passes on one job. */
  static final int MAX_PASSES = 20;

  /** What the person may set when they turn a finished job into a blueprint; all optional. */
  public record ToBlueprint(String name, String kind, UUID ownerUnitId) {}

  private final OrgGuard guard;
  private final OrgStore org;
  private final BlueprintStore blueprints;
  private final BlueprintUseCase blueprintUseCase;
  private final JobUseCase jobs;

  public AdhocUseCase(OrgGuard guard, OrgStore org, BlueprintStore blueprints, BlueprintUseCase blueprintUseCase, JobUseCase jobs) {
    this.guard = guard;
    this.org = org;
    this.blueprints = blueprints;
    this.blueprintUseCase = blueprintUseCase;
    this.jobs = jobs;
  }

  /** Makes sure the account has its Ad-hoc blueprint, published. Safe to call again and again. */
  @Transactional
  public void ensure(UUID ws) {
    if (org.settings(ws).isEmpty()) return;
    org.lock(ws);
    if (blueprints.blueprints(ws).stream().anyMatch(b -> KIND.equals(b.kind()))) return;
    Unit root = org.root(ws).orElse(null);
    if (root == null) return;
    if (blueprints.blueprints(ws).stream().anyMatch(b -> !b.archived() && NAME.equalsIgnoreCase(b.name()))) return;
    ObjectNode rule = Json.obj();
    rule.putArray("positions");
    rule.putArray("units");
    rule.put("everyoneInScope", true);
    Blueprint bp = blueprints.insertBlueprint(ws, root.id(), NAME,
        "Pick the unit that should do it. They do it, or pass it on to someone else.", KIND, "ADHOC", rule, true,
        null, null, "Jizza");
    ObjectNode graph = Json.obj();
    ArrayNode nodes = graph.putArray("nodes");
    nodes.addObject().put("id", "start").put("kind", "start").put("label", "Start").putObject("config");
    ObjectNode stage = nodes.addObject().put("id", STAGE).put("kind", "stage").put("label", "Do it");
    ObjectNode config = stage.putObject("config");
    config.putObject("target").put("kind", "unit_in_field").put("field", UNIT_FIELD);
    config.put("rule", "head_of_unit");
    config.putArray("needs");
    config.putArray("returns").add(outcome());
    config.putArray("sendBackTo");
    config.put("maxAttempts", MAX_PASSES + 1);
    nodes.addObject().put("id", "done").put("kind", "hand_back").put("label", "Hand back").putObject("config");
    ArrayNode edges = graph.putArray("edges");
    edges.addObject().put("from", "start").put("to", STAGE).putNull("branch");
    edges.addObject().put("from", STAGE).put("to", "done").putNull("branch");
    ArrayNode startForm = Json.mapper().createArrayNode();
    startForm.add(field(UNIT_FIELD, "Who should do it", "unit", true));
    startForm.add(field("details", "Details", "long_text", false));
    ArrayNode handBack = Json.mapper().createArrayNode();
    handBack.add(outcome());
    var report = blueprintUseCase.report(ws, bp, graph, startForm, handBack);
    blueprints.saveDraft(ws, bp.id(), graph, startForm, handBack, Json.obj(), Json.toNode(report));
    if (report.publishable()) {
      blueprints.publishDraft(ws, bp.id(), null, "Jizza", Json.toNode(report));
    } else {
      throw new IllegalStateException("The built-in Ad-hoc blueprint does not pass its own check: " + describe(report));
    }
  }

  /** Turns the trail of a finished ad-hoc job into a draft blueprint: one stage for each pass. */
  @Transactional
  public BlueprintUseCase.Detail toBlueprint(Access who, UUID jobId, ToBlueprint in) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    JobUseCase.JobView job = jobs.get(who, jobId);
    Blueprint source = blueprints.blueprint(ws, job.blueprint().id()).orElseThrow(() -> new NotFoundException("Job", jobId));
    if (!KIND.equals(source.kind())) throw new ValidationException("Only an ad-hoc job can be made into a blueprint.");
    if (!"done".equals(job.status())) throw new ConflictException("Finish the job first: a blueprint is made from a job that was handed back.");
    if (!"full".equals(job.level())) throw new NotFoundException("Job", jobId);

    List<JobUseCase.StageView> passes = job.stages().stream().filter(s -> STAGE.equals(s.nodeId()) && "done".equals(s.status()))
        .sorted((a, b) -> Integer.compare(a.attempt(), b.attempt())).toList();
    if (passes.isEmpty()) throw new ConflictException("This job has no finished stage to copy.");

    ObjectNode graph = Json.obj();
    ArrayNode nodes = graph.putArray("nodes");
    ArrayNode edges = graph.putArray("edges");
    nodes.addObject().put("id", "start").put("kind", "start").put("label", "Start").putObject("config");
    String previous = "start";
    ObjectNode outcome = outcome();
    for (int i = 0; i < passes.size(); i++) {
      JobUseCase.StageView pass = passes.get(i);
      String id = "pass_" + (i + 1);
      ObjectNode stage = nodes.addObject().put("id", id).put("kind", "stage");
      String unitName = pass.unitName() == null || pass.unitName().isBlank() ? "Step " + (i + 1) : pass.unitName();
      stage.put("label", (i + 1) + ". " + unitName);
      ObjectNode config = stage.putObject("config");
      ObjectNode target = config.putObject("target").put("kind", "unit");
      if (pass.unitId() != null) target.put("unitId", pass.unitId().toString());
      config.put("rule", "head_of_unit");
      config.putArray("needs");
      ArrayNode returns = config.putArray("returns");
      if (i == passes.size() - 1) returns.add(outcome);
      config.putArray("sendBackTo");
      edges.addObject().put("from", previous).put("to", id).putNull("branch");
      previous = id;
    }
    nodes.addObject().put("id", "done").put("kind", "hand_back").put("label", "Hand back").putObject("config");
    edges.addObject().put("from", previous).put("to", "done").putNull("branch");
    ArrayNode startForm = Json.mapper().createArrayNode();
    startForm.add(field("details", "Details", "long_text", false));
    ArrayNode handBack = Json.mapper().createArrayNode();
    handBack.add(outcome);

    String kind = in == null || in.kind() == null || in.kind().isBlank() ? "team" : in.kind();
    UUID owner = in == null || in.ownerUnitId() == null ? passes.get(0).unitId() : in.ownerUnitId();
    String name = in == null || in.name() == null || in.name().isBlank() ? "From " + job.number() + ": " + job.title() : in.name().trim();
    if (name.length() > 100) name = name.substring(0, 100).trim();
    BlueprintUseCase.Detail created = blueprintUseCase.create(who, new BlueprintUseCase.Create(name,
        "Made from " + job.number() + " by " + ctx.actorName() + ". Check each stage before publishing.", kind, owner, null, null, false));
    blueprintUseCase.saveDraft(who, created.summary().id(), new BlueprintUseCase.Draft(null, null, null, null, null, graph, startForm,
        handBack, Json.obj()));
    guard.changed(ctx, "blueprint_from_job", name, null, Json.obj().put("jobId", jobId.toString()).put("stages", passes.size()));
    return blueprintUseCase.get(who, created.summary().id());
  }

  private static ObjectNode outcome() {
    return field(OUTCOME, "What was done", "long_text", true);
  }

  private static ObjectNode field(String key, String label, String type, boolean required) {
    ObjectNode f = Json.obj();
    f.put("key", key).put("label", label).put("type", type).put("required", required);
    return f;
  }

  private static String describe(BlueprintCheck.Report report) {
    List<String> errors = new ArrayList<>();
    for (var problem : report.errors()) errors.add(problem.message());
    return String.join("; ", errors);
  }
}
