package com.jizza.platform.api.rest.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.organization.TemplateCatalog;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.api.util.RequiresPermission;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.usecase.organization.BlueprintRepeatUseCase;
import com.jizza.platform.usecase.organization.TemplateInstallUseCase;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Template packs (spec 2.11, 5.9) and repeating jobs (spec 2.6). Installing is for the Owner and Admins;
 * repeats are open to every role and follow the blueprint: what a person may see or start decides what
 * they may do, and a blueprint they cannot see answers 404.
 */
@RestController
@RequestMapping("/api/organization")
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrganizationTemplateController {

  private final TemplateInstallUseCase templates;
  private final BlueprintRepeatUseCase repeats;

  public OrganizationTemplateController(TemplateInstallUseCase templates, BlueprintRepeatUseCase repeats) {
    this.templates = templates;
    this.repeats = repeats;
  }

  public record InstallRequest(String mode) {}

  @GetMapping("/templates")
  @RequiresPermission(Permissions.ORG_TEMPLATES_INSTALL)
  public TemplateInstallUseCase.Listing list() {
    return templates.list(CurrentWorkspace.access());
  }

  @GetMapping("/templates/installs")
  @RequiresPermission(Permissions.ORG_TEMPLATES_INSTALL)
  public List<TemplateCatalog.Install> installs() {
    return templates.installs(CurrentWorkspace.access());
  }

  @PostMapping("/templates/{key}/install")
  @RequiresPermission(Permissions.ORG_TEMPLATES_INSTALL)
  @ResponseStatus(HttpStatus.CREATED)
  public JsonNode install(@PathVariable String key, @RequestBody(required = false) InstallRequest r) {
    return templates.install(CurrentWorkspace.access(), key, r == null ? null : r.mode());
  }

  @GetMapping("/blueprints/{id}/repeats")
  @AuthenticatedOnly
  public List<BlueprintRepeatUseCase.RepeatView> listRepeats(@PathVariable UUID id) {
    return repeats.list(CurrentWorkspace.access(), id);
  }

  @PostMapping("/blueprints/{id}/repeats")
  @AuthenticatedOnly
  @ResponseStatus(HttpStatus.CREATED)
  public BlueprintRepeatUseCase.RepeatView createRepeat(@PathVariable UUID id, @RequestBody BlueprintRepeatUseCase.RepeatIn r) {
    return repeats.create(CurrentWorkspace.access(), id, r);
  }

  @PutMapping("/blueprints/{id}/repeats/{repeatId}")
  @AuthenticatedOnly
  public BlueprintRepeatUseCase.RepeatView updateRepeat(@PathVariable UUID id, @PathVariable UUID repeatId,
                                                        @RequestBody BlueprintRepeatUseCase.RepeatIn r) {
    return repeats.update(CurrentWorkspace.access(), id, repeatId, r);
  }

  @DeleteMapping("/blueprints/{id}/repeats/{repeatId}")
  @AuthenticatedOnly
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteRepeat(@PathVariable UUID id, @PathVariable UUID repeatId) {
    repeats.delete(CurrentWorkspace.access(), id, repeatId);
  }
}
