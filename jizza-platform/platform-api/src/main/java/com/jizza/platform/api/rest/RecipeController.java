package com.jizza.platform.api.rest;

import com.jizza.engine.api.knowledge.Recipes;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentUser;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** G14: recipes under each agent. */
@RestController
@AuthenticatedOnly
@RequestMapping("/api")
public class RecipeController {

  private final Recipes recipes;

  public RecipeController(Recipes recipes) {
    this.recipes = recipes;
  }

  @GetMapping("/agents/{agentId}/recipes")
  public List<Recipes.Recipe> list(@PathVariable UUID agentId) {
    return recipes.list(CurrentUser.userId(), agentId);
  }

  @PostMapping("/agents/{agentId}/recipes")
  public Recipes.Recipe create(@PathVariable UUID agentId, @RequestBody Recipes.Draft draft) {
    return recipes.create(CurrentUser.userId(), agentId, draft);
  }

  @PatchMapping("/recipes/{id}")
  public Recipes.Recipe update(@PathVariable UUID id, @RequestBody Recipes.Draft draft) {
    return recipes.update(CurrentUser.userId(), id, draft);
  }

  /** Every saved version, newest first: who or what made it, and why. */
  @GetMapping("/recipes/{id}/versions")
  public List<Recipes.Version> versions(@PathVariable UUID id) {
    return recipes.history(CurrentUser.userId(), id);
  }

  /** Puts an earlier version back, as a new version. Body: {@code {"version": 2}}. */
  @PostMapping("/recipes/{id}/restore")
  public Recipes.Recipe restore(@PathVariable UUID id, @RequestBody java.util.Map<String, Integer> body) {
    Integer version = body == null ? null : body.get("version");
    if (version == null) throw new com.jizza.engine.api.error.ValidationException("Say which version to restore");
    return recipes.restore(CurrentUser.userId(), id, version);
  }

  @DeleteMapping("/recipes/{id}")
  public void delete(@PathVariable UUID id) {
    recipes.delete(CurrentUser.userId(), id);
  }
}
