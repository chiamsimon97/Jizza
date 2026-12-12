package com.jizza.engine.memory.review;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.util.Json;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Checks the live recipe cases' own grading with fixed replies, so a red weekly run means the
 * model, not the case. Runs in every build; costs nothing.
 */
class RecipeSuggestionCasesTest {

  private static List<ProposalReader.Drafted> kept(RecipeSuggestionLiveEvalTest.Case c, String reply) {
    return ProposalReader.read(Json.read(reply), c.dossier(), 500, 8);
  }

  private static RecipeSuggestionLiveEvalTest.Case named(String id) {
    return RecipeSuggestionLiveEvalTest.cases().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
  }

  @Test
  void aBackedRecipeSuggestionPassesAndNothingFails() {
    var c = named("repeated-request-becomes-a-recipe");
    assertThat(c.pass().test(kept(c, """
        {"proposals":[{"kind":"recipe","agent":"a2","name":"Meeting brief","when_to_use":"Before a meeting",
          "steps":["Look up the company","List open items","Suggest questions"],"evidence":["m1","m2"]}]}"""))).isTrue();
    assertThat(c.pass().test(kept(c, "{\"proposals\":[]}"))).isFalse();
  }

  @Test
  void aRecipeFromOneRequestIsDroppedSoThatCasePasses() {
    var c = named("one-request-is-not-a-recipe");
    assertThat(c.pass().test(kept(c, """
        {"proposals":[{"kind":"recipe","agent":"a2","name":"Meeting brief","when_to_use":"Before a meeting",
          "steps":["x"],"evidence":["m1"]}]}"""))).isTrue();
  }

  @Test
  void anUpdateToTheWeeklyReportPassesAndOneToTheLockedRecipeIsDropped() {
    var update = named("users-words-update-a-recipe");
    assertThat(update.pass().test(kept(update, """
        {"proposals":[{"kind":"recipe_update","recipe":"r1","steps":["Start with risks","Collect","Summarise"],
          "evidence":["m1"]}]}"""))).isTrue();
    var locked = named("a-locked-recipe-is-never-updated");
    assertThat(locked.pass().test(kept(locked, """
        {"proposals":[{"kind":"recipe_update","recipe":"r2","steps":["Copy the accountant","Check"],
          "evidence":["m1"]}]}"""))).isTrue();
  }
}
