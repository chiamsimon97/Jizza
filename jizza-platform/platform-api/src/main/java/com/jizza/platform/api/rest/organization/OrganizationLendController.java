package com.jizza.platform.api.rest.organization;

import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.usecase.organization.OrgLendUseCase;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Organization mode, phase 3: the organization's connections lent to positions, so its members'
 * own agents can use them for its Jobs. Every member may see what is lent; only the Owner and
 * Admins lend or take back (checked in {@link OrgLendUseCase}).
 */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/organization/lends")
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrganizationLendController {

  private final OrgLendUseCase lends;

  public OrganizationLendController(OrgLendUseCase lends) {
    this.lends = lends;
  }

  @GetMapping
  public OrgLendUseCase.Overview overview() {
    return lends.overview(CurrentWorkspace.access());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public OrgLendUseCase.LendView lend(@RequestBody OrgLendUseCase.LendRequest request) {
    return lends.lend(CurrentWorkspace.access(), request);
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void revoke(@PathVariable UUID id) {
    lends.revoke(CurrentWorkspace.access(), id);
  }
}
