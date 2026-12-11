package com.jizza.engine.api.knowledge;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * G14: an agent's recipes, written instructions for open-ended work, kept apart from fixed
 * workflows. The agent follows the one that matches the request and says which it used.
 */
public interface Recipes {

  record Recipe(UUID id, UUID agentId, String name, String whenToUse, String steps,
                String answerFormat, List<String> apps, boolean enabled, int uses,
                Instant lastUsedAt, Instant updatedAt) {}

  /** Null fields keep what is there when updating. */
  record Draft(String name, String whenToUse, String steps, String answerFormat,
               List<String> apps, Boolean enabled) {}

  List<Recipe> list(UUID userId, UUID agentId);

  Recipe create(UUID userId, UUID agentId, Draft draft);

  Recipe update(UUID userId, UUID recipeId, Draft draft);

  void delete(UUID userId, UUID recipeId);

  /** The recipe that best matches a request, if any matches well enough. */
  java.util.Optional<Recipe> match(UUID agentId, String request);

  /** Counts a use. */
  void used(UUID recipeId);
}
