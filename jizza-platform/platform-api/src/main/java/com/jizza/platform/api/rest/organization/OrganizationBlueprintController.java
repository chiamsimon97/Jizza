package com.jizza.platform.api.rest.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.usecase.organization.BlueprintDryRunUseCase;
import com.jizza.platform.usecase.organization.BlueprintUseCase;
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
 * Blueprints and their versions (spec 5.12). Open to every role: what each person sees and may change
 * comes from their positions through {@code OrgAccess}; a blueprint they may not see answers 404.
 */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/organization/blueprints")
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrganizationBlueprintController {

  private final BlueprintUseCase blueprints;

  private final BlueprintDryRunUseCase dryRuns;

  public OrganizationBlueprintController(BlueprintUseCase blueprints, BlueprintDryRunUseCase dryRuns) {
    this.blueprints = blueprints;
    this.dryRuns = dryRuns;
  }

  /** The published blueprint with the health-check warnings, which never block publishing. */
  public record Published(BlueprintUseCase.Summary summary, JsonNode startRule, BlueprintUseCase.VersionView draft,
                          BlueprintUseCase.VersionView published, List<BlueprintDryRunUseCase.Warning> health) {}

  public record CreateRequest(String name, String description, String kind, UUID ownerUnitId, String numberPrefix,
                              JsonNode startRule, Boolean allowConfidential) {}

  public record DraftRequest(String name, String description, String numberPrefix, JsonNode startRule,
                             Boolean allowConfidential, JsonNode graph, JsonNode startForm, JsonNode handBack,
                             JsonNode defaults) {}

  @GetMapping
  public List<BlueprintUseCase.Summary> list(@RequestParam(defaultValue = "false") boolean includeArchived) {
    return blueprints.list(CurrentWorkspace.access(), includeArchived);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public BlueprintUseCase.Detail create(@RequestBody CreateRequest r) {
    return blueprints.create(CurrentWorkspace.access(), new BlueprintUseCase.Create(r.name(), r.description(),
        r.kind(), r.ownerUnitId(), r.numberPrefix(), r.startRule(), r.allowConfidential()));
  }

  @GetMapping("/{id}")
  public BlueprintUseCase.Detail get(@PathVariable UUID id) {
    return blueprints.get(CurrentWorkspace.access(), id);
  }

  /** Saves the draft; the checks come back as a report of warnings and errors, never as a refusal. */
  @PutMapping("/{id}")
  public BlueprintUseCase.SaveResult saveDraft(@PathVariable UUID id, @RequestBody DraftRequest r) {
    return blueprints.saveDraft(CurrentWorkspace.access(), id, new BlueprintUseCase.Draft(r.name(), r.description(),
        r.numberPrefix(), r.startRule(), r.allowConfidential(), r.graph(), r.startForm(), r.handBack(), r.defaults()));
  }

  @DeleteMapping("/{id}/draft")
  public void discardDraft(@PathVariable UUID id) {
    blueprints.discardDraft(CurrentWorkspace.access(), id);
  }

  /** Publishing is refused (422) while the draft has an error, with every problem named. */
  @PostMapping("/{id}/publish")
  public Published publish(@PathVariable UUID id) {
    var detail = blueprints.publish(CurrentWorkspace.access(), id);
    return new Published(detail.summary(), detail.startRule(), detail.draft(), detail.published(),
        dryRuns.health(CurrentWorkspace.access(), id));
  }

  /** A pretend job along the route: who would get each stage and why. It writes nothing and sends nothing. */
  @PostMapping("/{id}/dry-run")
  public BlueprintDryRunUseCase.Result dryRun(@PathVariable UUID id, @RequestBody(required = false) BlueprintDryRunUseCase.Request r) {
    return dryRuns.dryRun(CurrentWorkspace.access(), id, r);
  }

  /** The draft over the start values of recent finished jobs, beside what really happened. Writes nothing, sends nothing. */
  @PostMapping("/{id}/replay")
  public BlueprintDryRunUseCase.ReplayResult replay(@PathVariable UUID id) {
    return dryRuns.replay(CurrentWorkspace.access(), id);
  }

  @GetMapping("/{id}/health")
  public List<BlueprintDryRunUseCase.Warning> health(@PathVariable UUID id) {
    return dryRuns.health(CurrentWorkspace.access(), id);
  }

  @PostMapping("/{id}/archive")
  public void archive(@PathVariable UUID id) {
    blueprints.archive(CurrentWorkspace.access(), id);
  }

  @GetMapping("/{id}/estimate")
  public BlueprintUseCase.RouteEstimate estimate(@PathVariable UUID id, @RequestParam(required = false) String priority) {
    return blueprints.estimate(CurrentWorkspace.access(), id, priority);
  }

  @GetMapping("/{id}/versions")
  public List<BlueprintUseCase.VersionView> versions(@PathVariable UUID id) {
    return blueprints.versions(CurrentWorkspace.access(), id);
  }

  @GetMapping("/{id}/used-by")
  public List<BlueprintUseCase.UsedBy> usedBy(@PathVariable UUID id) {
    return blueprints.usedBy(CurrentWorkspace.access(), id);
  }
}
