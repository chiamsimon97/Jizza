package com.jizza.platform.api.rest.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.organization.OrgRecords;
import com.jizza.engine.api.organization.OrgRecords.GrantScope;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.api.util.RequiresPermission;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.usecase.organization.OrgPositionUseCase;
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

/** The organization's levels and positions with their grants (spec 2.4, 2.5). */
@RestController
@RequestMapping("/api/organization")
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrganizationPositionController {

  private final OrgPositionUseCase positions;

  public OrganizationPositionController(OrgPositionUseCase positions) {
    this.positions = positions;
  }

  public record LevelRequest(Integer rank, String name, GrantScope startingScope) {}

  public record PositionRequest(String name, UUID levelId, GrantScope scope, JsonNode grants) {}

  @GetMapping("/levels")
  @AuthenticatedOnly
  public List<OrgRecords.Level> levels() {
    return positions.levels(CurrentWorkspace.access());
  }

  @PostMapping("/levels")
  @RequiresPermission(Permissions.ORG_POSITIONS_MANAGE)
  @ResponseStatus(HttpStatus.CREATED)
  public OrgRecords.Level createLevel(@RequestBody LevelRequest r) {
    return positions.createLevel(CurrentWorkspace.access(), r.rank(), r.name(), r.startingScope());
  }

  @PutMapping("/levels/{id}")
  @RequiresPermission(Permissions.ORG_POSITIONS_MANAGE)
  public OrgRecords.Level updateLevel(@PathVariable UUID id, @RequestBody LevelRequest r) {
    return positions.updateLevel(CurrentWorkspace.access(), id, r.rank(), r.name(), r.startingScope());
  }

  @DeleteMapping("/levels/{id}")
  @RequiresPermission(Permissions.ORG_POSITIONS_MANAGE)
  public void deleteLevel(@PathVariable UUID id) {
    positions.deleteLevel(CurrentWorkspace.access(), id);
  }

  @GetMapping("/positions")
  @AuthenticatedOnly
  public List<OrgRecords.Position> positions() {
    return positions.positions(CurrentWorkspace.access());
  }

  @PostMapping("/positions")
  @RequiresPermission(Permissions.ORG_POSITIONS_MANAGE)
  @ResponseStatus(HttpStatus.CREATED)
  public OrgRecords.Position createPosition(@RequestBody PositionRequest r) {
    return positions.createPosition(CurrentWorkspace.access(), r.name(), r.levelId(), r.scope(), r.grants());
  }

  @PutMapping("/positions/{id}")
  @RequiresPermission(Permissions.ORG_POSITIONS_MANAGE)
  public OrgRecords.Position updatePosition(@PathVariable UUID id, @RequestBody PositionRequest r) {
    return positions.updatePosition(CurrentWorkspace.access(), id, r.name(), r.levelId(), r.scope(), r.grants());
  }

  @DeleteMapping("/positions/{id}")
  @RequiresPermission(Permissions.ORG_POSITIONS_MANAGE)
  public void deletePosition(@PathVariable UUID id) {
    positions.deletePosition(CurrentWorkspace.access(), id);
  }
}
