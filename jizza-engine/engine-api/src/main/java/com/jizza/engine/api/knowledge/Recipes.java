package com.jizza.engine.api.knowledge;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * G14: an agent's recipes, written instructions for open-ended work, kept apart from fixed
 * workflows. The agent follows the one that matches the request and says which it used.
 *
 * <p>Every change is a numbered version that can be restored. A recipe says where it came from:
 * {@code person} (written or edited by the person), {@code review} (suggested by the nightly
 * memory review and approved by the person) or {@code org} (a copy of an organization's recipe
 * template). Nothing reaches a recipe without the person's say: a suggestion waits for approval,
 * and a template update waits for the person to take it. A locked recipe takes neither.
 */
public interface Recipes {

  /** Recipe sources. */
  String PERSON = "person";
  String REVIEW = "review";
  String ORG = "org";

  /** Days without use after which a recipe is shown as unused (never switched off by itself). */
  int UNUSED_AFTER_DAYS = 60;

  record Recipe(UUID id, UUID agentId, String name, String whenToUse, String steps,
                String answerFormat, List<String> apps, boolean enabled, int uses,
                Instant lastUsedAt, Instant updatedAt, int version, String source, boolean locked,
                boolean unused, UUID templateId, Integer templateVersion, Integer templateLatest) {

    /** The shape older callers built, before versions. */
    public Recipe(UUID id, UUID agentId, String name, String whenToUse, String steps,
                  String answerFormat, List<String> apps, boolean enabled, int uses,
                  Instant lastUsedAt, Instant updatedAt) {
      this(id, agentId, name, whenToUse, steps, answerFormat, apps, enabled, uses, lastUsedAt,
          updatedAt, 1, PERSON, false, false, null, null, null);
    }

    /** An organization template this copy came from has a newer version the person has not taken. */
    public boolean updateAvailable() {
      return templateId != null && templateLatest != null && templateVersion != null
          && templateLatest > templateVersion;
    }
  }

  /** Null fields keep what is there when updating. */
  record Draft(String name, String whenToUse, String steps, String answerFormat,
               List<String> apps, Boolean enabled, Boolean locked) {

    public Draft(String name, String whenToUse, String steps, String answerFormat,
                 List<String> apps, Boolean enabled) {
      this(name, whenToUse, steps, answerFormat, apps, enabled, null);
    }
  }

  /** One saved version of a recipe. */
  record Version(int version, String name, String whenToUse, String steps, String answerFormat,
                 List<String> apps, String source, String reason, Instant at) {}

  List<Recipe> list(UUID userId, UUID agentId);

  Recipe create(UUID userId, UUID agentId, Draft draft);

  /** The person's own edit: a new version, source {@code person}. */
  Recipe update(UUID userId, UUID recipeId, Draft draft);

  void delete(UUID userId, UUID recipeId);

  /** A new recipe from somewhere other than the person's own typing, once they approved it. */
  Recipe add(UUID userId, UUID agentId, Draft draft, String source, String reason,
             UUID templateId, Integer templateVersion);

  /**
   * A change the person approved that came from a suggestion or a template. Refused when the recipe
   * is locked, or when it changed since the suggestion was made ({@code expectedVersion}).
   */
  Recipe revise(UUID userId, UUID recipeId, int expectedVersion, Draft draft, String source,
                String reason, Integer templateVersion);

  /** Every version, newest first. */
  List<Version> history(UUID userId, UUID recipeId);

  /** One of the user's recipes; not found when it isn't theirs. */
  Recipe get(UUID userId, UUID recipeId);

  /** Puts an earlier version's text back, as a new version. */
  Recipe restore(UUID userId, UUID recipeId, int version);

  /** The recipe that best matches a request, if any matches well enough. */
  java.util.Optional<Recipe> match(UUID agentId, String request);

  /** The agent's enabled recipes, for the memory review to compare against. */
  default List<Recipe> forAgent(UUID agentId) { return List.of(); }

  /** Counts a use. */
  void used(UUID recipeId);
}
