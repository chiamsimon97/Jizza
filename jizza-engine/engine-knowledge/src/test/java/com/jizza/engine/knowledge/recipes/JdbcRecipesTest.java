package com.jizza.engine.knowledge.recipes;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.knowledge.Recipes.Recipe;
import com.jizza.engine.knowledge.context.DefaultWorkingNotesProvider;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JdbcRecipesTest {

  private static Recipe recipe(String name, String when) {
    return new Recipe(UUID.randomUUID(), UUID.randomUUID(), name, when, "1. Look it up", "Five bullets",
        List.of("Gmail"), true, 0, null, Instant.now());
  }

  @Test
  void theRecipeMatchingTheRequestIsPicked() {
    Recipe brief = recipe("Meeting brief", "When I ask to prepare for a meeting or a call");
    Recipe invoice = recipe("Invoice chase", "When an invoice is overdue and I want to chase the client");
    List<Recipe> all = List.of(brief, invoice);

    assertThat(JdbcRecipes.best(all, "Prepare me for tomorrow's meeting with Acme")).contains(brief);
    assertThat(JdbcRecipes.best(all, "Use the invoice chase for Acme")).contains(invoice);
    assertThat(JdbcRecipes.best(all, "What's the weather?")).isEmpty();
    // One shared word is not enough.
    assertThat(JdbcRecipes.best(all, "Call mum")).isEmpty();
  }

  @Test
  void theAgentIsToldToFollowItAndSaySo() {
    String text = DefaultWorkingNotesProviderAccess.render(recipe("Meeting brief", "Before meetings"));
    assertThat(text).contains("Using your Meeting brief recipe").contains("Steps:").contains("Five bullets")
        .contains("Use only these apps for it: Gmail");
  }

  /** Reaches the package-private renderer. */
  static final class DefaultWorkingNotesProviderAccess {
    static String render(Recipe r) {
      return DefaultWorkingNotesProvider.renderRecipe(r);
    }
  }
}
