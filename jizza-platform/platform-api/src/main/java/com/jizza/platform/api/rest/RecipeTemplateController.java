package com.jizza.platform.api.rest;

import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.knowledge.Recipes.Recipe;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.api.util.RequiresPermission;
import com.jizza.engine.security.session.CurrentUser;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.api.rest.dto.Responses;
import com.jizza.platform.usecase.recipe.RecipeTemplateUseCase;
import com.jizza.platform.usecase.recipe.RecipeTemplateUseCase.Body;
import com.jizza.platform.usecase.recipe.RecipeTemplateUseCase.View;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Recipes an organization shares with its members. Owners and Admins manage them in the active
 * organization; a member adds one as their own copy and takes later versions when they want.
 */
@RestController
public class RecipeTemplateController {

  public record AddBody(UUID agentId) {}

  private final RecipeTemplateUseCase templates;

  public RecipeTemplateController(RecipeTemplateUseCase templates) {
    this.templates = templates;
  }

  @RequiresPermission(Permissions.AGENT_TEMPLATE_MANAGE)
  @GetMapping("/api/organization/recipe-templates")
  public List<View> list() {
    return templates.list(CurrentWorkspace.id());
  }

  @RequiresPermission(Permissions.AGENT_TEMPLATE_MANAGE)
  @PostMapping("/api/organization/recipe-templates")
  public View create(@RequestBody Body body) {
    return templates.create(CurrentUser.userId(), CurrentWorkspace.id(), body);
  }

  @RequiresPermission(Permissions.AGENT_TEMPLATE_MANAGE)
  @PutMapping("/api/organization/recipe-templates/{id}")
  public View update(@PathVariable UUID id, @RequestBody Body body) {
    return templates.update(CurrentUser.userId(), CurrentWorkspace.id(), id, body);
  }

  @RequiresPermission(Permissions.AGENT_TEMPLATE_MANAGE)
  @PostMapping("/api/organization/recipe-templates/{id}/publish")
  public View publish(@PathVariable UUID id) {
    return templates.publish(CurrentUser.userId(), CurrentWorkspace.id(), id, true);
  }

  @RequiresPermission(Permissions.AGENT_TEMPLATE_MANAGE)
  @PostMapping("/api/organization/recipe-templates/{id}/unpublish")
  public View unpublish(@PathVariable UUID id) {
    return templates.publish(CurrentUser.userId(), CurrentWorkspace.id(), id, false);
  }

  @RequiresPermission(Permissions.AGENT_TEMPLATE_MANAGE)
  @DeleteMapping("/api/organization/recipe-templates/{id}")
  public Responses.Message delete(@PathVariable UUID id) {
    templates.delete(CurrentUser.userId(), CurrentWorkspace.id(), id);
    return new Responses.Message("Recipe deleted.");
  }

  @AuthenticatedOnly
  @GetMapping("/api/recipe-templates")
  public List<View> available() {
    return templates.available(CurrentUser.userId());
  }

  @AuthenticatedOnly
  @PostMapping("/api/recipe-templates/{id}/add")
  public Recipe add(@PathVariable UUID id, @RequestBody(required = false) AddBody body) {
    return templates.addCopy(CurrentUser.userId(), id, body == null ? null : body.agentId());
  }

  @AuthenticatedOnly
  @PostMapping("/api/recipes/{id}/template-update")
  public Recipe takeUpdate(@PathVariable UUID id) {
    return templates.takeUpdate(CurrentUser.userId(), id);
  }
}
