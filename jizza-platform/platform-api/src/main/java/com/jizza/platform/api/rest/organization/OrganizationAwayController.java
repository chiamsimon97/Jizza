package com.jizza.platform.api.rest.organization;

import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.api.util.RequiresPermission;
import com.jizza.engine.security.session.CurrentUser;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.usecase.organization.OrgSeatChangeUseCase;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Out-of-office dates and a stand-in (spec 2.3): a person sets their own from any account they belong to, an
 * Admin or someone holding org_seats_manage sets another member's, and the preview says what a leave would do
 * before it is saved.
 */
@RestController
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrganizationAwayController {

  private final OrgSeatChangeUseCase changes;

  public OrganizationAwayController(OrgSeatChangeUseCase changes) {
    this.changes = changes;
  }

  public record AwayRequest(LocalDate awayFrom, LocalDate awayTo, UUID standInUserId, Boolean moveUnstarted) {}

  public record PreviewRequest(UUID userId, LocalDate awayFrom, LocalDate awayTo, UUID standInUserId) {}

  @GetMapping("/api/me/org-profile/{workspaceId}")
  @AuthenticatedOnly
  public OrgSeatChangeUseCase.AwayView mine(@PathVariable UUID workspaceId) {
    return changes.profile(new Access(CurrentUser.userId(), workspaceId), null);
  }

  @PutMapping("/api/me/org-profile/{workspaceId}")
  @AuthenticatedOnly
  public OrgSeatChangeUseCase.AwayView setMine(@PathVariable UUID workspaceId, @RequestBody AwayRequest r) {
    return changes.setAway(new Access(CurrentUser.userId(), workspaceId), null, r.awayFrom(), r.awayTo(), r.standInUserId(),
        Boolean.TRUE.equals(r.moveUnstarted()));
  }

  @PostMapping("/api/organization/away-preview")
  @AuthenticatedOnly
  public OrgSeatChangeUseCase.Preview preview(@RequestBody PreviewRequest r) {
    return changes.preview(CurrentWorkspace.access(), r.userId(), r.awayFrom(), r.awayTo(), r.standInUserId());
  }

  @GetMapping("/api/organization/members/{userId}/away")
  @AuthenticatedOnly
  public OrgSeatChangeUseCase.AwayView of(@PathVariable UUID userId) {
    return changes.profile(CurrentWorkspace.access(), userId);
  }

  @PutMapping("/api/organization/members/{userId}/away")
  @RequiresPermission(Permissions.ORG_SEATS_MANAGE)
  public OrgSeatChangeUseCase.AwayView setOf(@PathVariable UUID userId, @RequestBody AwayRequest r) {
    return changes.setAway(CurrentWorkspace.access(), userId, r.awayFrom(), r.awayTo(), r.standInUserId(),
        Boolean.TRUE.equals(r.moveUnstarted()));
  }
}
