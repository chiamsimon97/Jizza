package com.jizza.platform.api.rest.organization;

import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.api.util.RequiresPermission;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.usecase.organization.OrgAccessUseCase;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What a person can do in the organization, and why (spec 5.1, 5.12). */
@RestController
@RequestMapping("/api/organization/access")
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrganizationAccessController {

  private final OrgAccessUseCase access;

  public OrganizationAccessController(OrgAccessUseCase access) {
    this.access = access;
  }

  /** The caller's own grants. The client builds its Blueprints menus and buttons from this. */
  @GetMapping("/me")
  @AuthenticatedOnly
  public OrgAccessUseCase.AccessView me() {
    return access.me(CurrentWorkspace.access());
  }

  /** "Check a person": another member's grants with the position behind each. */
  @GetMapping("/{userId}")
  @RequiresPermission(Permissions.ORG_POSITIONS_MANAGE)
  public OrgAccessUseCase.AccessView of(@PathVariable UUID userId) {
    return access.of(CurrentWorkspace.access(), userId);
  }
}
