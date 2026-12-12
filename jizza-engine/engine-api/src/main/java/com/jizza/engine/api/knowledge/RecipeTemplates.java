package com.jizza.engine.api.knowledge;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Recipes an organization shares with its members. A template is a definition: a member who adds
 * one gets a personal copy ({@link Recipes#ORG}) and chooses whether to take each later version.
 */
public interface RecipeTemplates {

  record Template(UUID id, UUID workspaceId, String name, String whenToUse, String steps,
                  String answerFormat, List<String> apps, int version, boolean published,
                  Instant updatedAt) {}

  List<Template> list(UUID workspaceId);

  Optional<Template> find(UUID templateId);

  /** Published templates of these organizations, by name. */
  List<Template> published(Collection<UUID> workspaceIds);

  Template create(UUID workspaceId, UUID userId, Recipes.Draft draft);

  /** Null fields keep what is there. The version goes up only when the text changes. */
  Template update(UUID templateId, Recipes.Draft draft);

  Template setPublished(UUID templateId, boolean published);

  void delete(UUID templateId);

  /** The member's copies of this template, by agent: used to offer each organization recipe once. */
  List<UUID> copiedTo(UUID userId, UUID templateId);
}
