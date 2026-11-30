package com.jizza.platform.api.rest.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.organization.OrgRecords;
import com.jizza.engine.api.organization.OrgRecords.UnitKind;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.api.util.RequiresPermission;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.usecase.organization.OrgSettingsUseCase;
import com.jizza.platform.usecase.organization.OrgTreeUseCase;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Organization Blueprints, Phase 0: the switch, the account's settings and its org tree (spec 5.12).
 * Built behind {@code jizza.org-blueprints.enabled} ({@code JIZZA_ORG_BLUEPRINTS_ENABLED}), off by
 * default: while it is off this controller is not registered, every route answers 404 like any
 * unknown path, and the client hides the menus when the status route is not found.
 *
 * <p>Routes open to every role carry {@code @AuthenticatedOnly} and read through the organization
 * guard, which answers 404 for anyone who is not an active member; routes limited to owners and
 * admins carry the permission that says so.
 */
@RestController
@RequestMapping("/api/organization")
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrganizationController {

  private final OrgSettingsUseCase settings;
  private final OrgTreeUseCase tree;

  public OrganizationController(OrgSettingsUseCase settings, OrgTreeUseCase tree) {
    this.settings = settings;
    this.tree = tree;
  }

  public record UnitRequest(UUID parentId, UnitKind kind, String name) {}

  public record UnitUpdateRequest(String name, UnitKind kind, Integer sort, UUID parentId,
                                  UUID headSeatId, Boolean clearHead) {}

  public record SettingsRequest(JsonNode calendar, Boolean membersAgentsMayRead,
                                Boolean membersAgentsMayRemember, JsonNode escalation, String jobPrefix) {}

  @GetMapping("/blueprints-status")
  @AuthenticatedOnly
  public OrgSettingsUseCase.Status status() {
    return settings.status(CurrentWorkspace.access());
  }

  @GetMapping("/settings")
  @AuthenticatedOnly
  public OrgRecords.Settings settings() {
    return settings.get(CurrentWorkspace.access());
  }

  @PutMapping("/settings")
  @RequiresPermission(Permissions.ORG_SETTINGS_MANAGE)
  public OrgRecords.Settings updateSettings(@RequestBody SettingsRequest r) {
    return settings.update(CurrentWorkspace.access(), new OrgSettingsUseCase.Update(r.calendar(),
        r.membersAgentsMayRead(), r.membersAgentsMayRemember(), r.escalation(), r.jobPrefix()));
  }

  public record HolidayRequest(java.time.LocalDate day, String name) {}

  @GetMapping("/settings/holidays")
  @AuthenticatedOnly
  public java.util.List<OrgRecords.Holiday> holidays() {
    return settings.holidays(CurrentWorkspace.access());
  }

  @PostMapping("/settings/holidays")
  @RequiresPermission(Permissions.ORG_SETTINGS_MANAGE)
  @ResponseStatus(HttpStatus.CREATED)
  public OrgRecords.Holiday addHoliday(@RequestBody HolidayRequest r) {
    return settings.addHoliday(CurrentWorkspace.access(), r.day(), r.name());
  }

  @org.springframework.web.bind.annotation.DeleteMapping("/settings/holidays/{id}")
  @RequiresPermission(Permissions.ORG_SETTINGS_MANAGE)
  public void removeHoliday(@PathVariable UUID id) {
    settings.removeHoliday(CurrentWorkspace.access(), id);
  }

  @PostMapping("/settings/enable")
  @RequiresPermission(Permissions.ORG_SETTINGS_MANAGE)
  public OrgRecords.Settings enable() {
    return settings.enable(CurrentWorkspace.access());
  }

  @GetMapping("/tree")
  @AuthenticatedOnly
  public OrgTreeUseCase.TreeView tree() {
    return tree.tree(CurrentWorkspace.access());
  }

  @PostMapping("/units")
  @RequiresPermission(Permissions.ORG_TREE_MANAGE)
  @ResponseStatus(HttpStatus.CREATED)
  public OrgRecords.Unit createUnit(@RequestBody UnitRequest r) {
    return tree.createUnit(CurrentWorkspace.access(), r.parentId(), r.kind(), r.name());
  }

  @PutMapping("/units/{id}")
  @RequiresPermission(Permissions.ORG_TREE_MANAGE)
  public OrgRecords.Unit updateUnit(@PathVariable UUID id, @RequestBody UnitUpdateRequest r) {
    return tree.updateUnit(CurrentWorkspace.access(), id, new OrgTreeUseCase.UnitUpdate(r.name(),
        r.kind(), r.sort(), r.parentId(), r.headSeatId(), Boolean.TRUE.equals(r.clearHead())));
  }

  @PostMapping("/units/{id}/archive")
  @RequiresPermission(Permissions.ORG_TREE_MANAGE)
  public void archiveUnit(@PathVariable UUID id) {
    tree.archiveUnit(CurrentWorkspace.access(), id);
  }
}
