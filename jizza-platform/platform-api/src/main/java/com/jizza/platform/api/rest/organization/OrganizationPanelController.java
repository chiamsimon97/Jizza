package com.jizza.platform.api.rest.organization;

import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.usecase.organization.OrgPanelUseCase;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The metro map's data and "Where work waits" (spec 5.11, 7.4). What a person gets is cut in SQL by their own
 * scope: the panel by what they may see of each job, the insights by their {@code org_insights_view} scope (a person
 * without it gets 403). A confidential job reaches only the people on it.
 */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/organization")
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrganizationPanelController {

  private final OrgPanelUseCase panel;

  public OrganizationPanelController(OrgPanelUseCase panel) {
    this.panel = panel;
  }

  @GetMapping("/panel")
  public OrgPanelUseCase.Panel panel() {
    return panel.panel(CurrentWorkspace.access());
  }

  @GetMapping("/insights")
  public OrgPanelUseCase.Insights insights() {
    return panel.insights(CurrentWorkspace.access());
  }
}
