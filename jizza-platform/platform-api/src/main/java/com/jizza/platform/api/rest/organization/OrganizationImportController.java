package com.jizza.platform.api.rest.organization;

import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.util.RequiresPermission;
import com.jizza.engine.api.util.StepUpRequired;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.usecase.organization.OrgImportUseCase;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Filling the tree from a file of people, then asking the planned people to join (spec 5.12). */
@RestController
@RequestMapping("/api/organization/import")
@RequiresPermission(Permissions.ORG_SEATS_MANAGE)
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrganizationImportController {

  private final OrgImportUseCase imports;

  public OrganizationImportController(OrgImportUseCase imports) {
    this.imports = imports;
  }

  /** {@code csv} is the file's text; {@code apply} false only shows what would change. */
  public record ImportRequest(String csv, boolean apply) {}

  @PostMapping
  public OrgImportUseCase.Result run(@RequestBody ImportRequest r) {
    return r.apply() ? imports.apply(CurrentWorkspace.access(), r.csv())
        : imports.preview(CurrentWorkspace.access(), r.csv());
  }

  @PostMapping("/invite-planned")
  @StepUpRequired
  @ResponseStatus(HttpStatus.ACCEPTED)
  public OrgImportUseCase.Progress invitePlanned() {
    return imports.startInvites(CurrentWorkspace.access());
  }

  @GetMapping("/invite-planned")
  public OrgImportUseCase.Progress progress() {
    return imports.progress(CurrentWorkspace.access());
  }
}
