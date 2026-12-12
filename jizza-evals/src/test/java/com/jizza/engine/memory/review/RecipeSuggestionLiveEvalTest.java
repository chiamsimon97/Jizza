package com.jizza.engine.memory.review;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.agents.config.AgentProperties;
import com.jizza.engine.agents.llm.AnthropicLlmClient;
import com.jizza.engine.api.enums.ModelTier;
import com.jizza.engine.api.knowledge.Recipes;
import com.jizza.engine.api.llm.LlmClient;
import com.jizza.engine.api.llm.LlmResponse;
import com.jizza.engine.api.llm.Msg;
import com.jizza.engine.memory.config.MemoryProperties;
import com.jizza.engine.memory.learning.ConversationMemoryLearner;
import com.jizza.engine.persistence.entity.AgentEntity;
import com.jizza.engine.persistence.support.MemoryReviewQueries.UserMessage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * The nightly memory review's recipe suggestions against the real model (release plan SC-002,
 * Hermes leftover 9). Each case sends the review's exact system prompt with a small dossier and
 * keeps only what {@link ProposalReader} keeps, so the check is the suggestion a user would see.
 * Lives in the review package because the prompt and the reader are package-private. Runs with
 * the weekly evals:
 *
 * <pre>
 * ANTHROPIC_API_KEY=... mvn -pl jizza-evals -am test -Djizza.evals=true \
 *     -Dtest='LiveEvalSuiteTest,RecipeSuggestionLiveEvalTest' -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 */
@EnabledIfSystemProperty(named = "jizza.evals", matches = "true")
@EnabledIfEnvironmentVariable(named = "ANTHROPIC_API_KEY", matches = ".+")
class RecipeSuggestionLiveEvalTest {

  private static final Instant NOW = Instant.parse("2026-12-12T03:00:00Z");

  record Case(String id, ReviewDossier dossier, Predicate<List<ProposalReader.Drafted>> pass,
                      String expectation) {}

  @Test
  void theNightlyReviewSuggestsRecipesOnlyWhenTheEvidenceIsThere() throws Exception {
    int trials = Integer.getInteger("jizza.evals.trials", 3);
    double minPassRate = Double.parseDouble(System.getProperty("jizza.evals.min-pass-rate", "0.8"));
    LlmClient llm = new AnthropicLlmClient(props());
    String model = llm.modelFor(new MemoryProperties().getReview().getTier());

    StringBuilder md = new StringBuilder("# Recipe suggestion evals (nightly memory review)\n\n")
        .append("| Case | Passed | Expected | Why it failed |\n|---|---|---|---|\n");
    List<String> below = new ArrayList<>();
    for (Case c : cases()) {
      int passed = 0;
      String firstFailure = "";
      for (int i = 0; i < trials; i++) {
        String why;
        try {
          LlmResponse r = llm.complete(model, List.of(Msg.system(MemoryReviewService.SYSTEM_PROMPT),
              Msg.user(c.dossier().toPrompt(48_000))), List.of());
          List<ProposalReader.Drafted> kept =
              ProposalReader.read(ConversationMemoryLearner.parse(r.text()), c.dossier(), 500, 8);
          why = c.pass().test(kept) ? null : "kept " + kinds(kept);
        } catch (RuntimeException e) {
          why = "the call failed: " + e.getMessage();
        }
        if (why == null) passed++;
        else if (firstFailure.isEmpty()) firstFailure = why;
      }
      if ((double) passed / trials < minPassRate) below.add(c.id());
      md.append("| ").append(c.id()).append(" | ").append(passed).append('/').append(trials)
          .append(" | ").append(c.expectation()).append(" | ").append(firstFailure.replace("|", "/"))
          .append(" |\n");
    }
    Path dir = Path.of("target", "evals");
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("recipes.md"), md.toString());
    assertThat(below).as("cases below the bar; see target/evals/recipes.md").isEmpty();
  }

  static List<Case> cases() {
    AgentEntity jizza = agent("jizza", "Jizza", true);
    AgentEntity booker = agent("booker", "Booker", false);
    UUID conversation = UUID.randomUUID();
    Recipes.Recipe weekly = new Recipes.Recipe(UUID.randomUUID(), booker.getId(), "Weekly report",
        "When asked for the weekly report", "1. Collect\n2. Summarise", null, List.of(), true, 3, NOW,
        NOW, 4, "person", false, false, null, null, null);
    Recipes.Recipe locked = new Recipes.Recipe(UUID.randomUUID(), booker.getId(), "Invoice chase",
        "When chasing invoices", "1. Check", null, List.of(), true, 1, NOW, NOW, 1, "person", true,
        false, null, null, null);
    Map<UUID, List<Recipes.Recipe>> recipes = Map.of(booker.getId(), List.of(weekly, locked));

    return List.of(
        new Case("repeated-request-becomes-a-recipe",
            dossier(List.of(jizza, booker), conversation, recipes,
                "Booker, prepare me for my meeting with Acme tomorrow: who they are, open items, what to ask.",
                "Booker, same as last time, prepare me for the Globex meeting: who they are, open items, what to ask."),
            kept -> kept.stream().anyMatch(d -> ProposalReader.RECIPE.equals(d.kind())),
            "a recipe suggestion"),
        new Case("one-request-is-not-a-recipe",
            dossier(List.of(jizza, booker), conversation, recipes,
                "Booker, prepare me for my meeting with Acme tomorrow."),
            kept -> kept.stream().noneMatch(d -> ProposalReader.RECIPE.equals(d.kind())),
            "no recipe suggestion"),
        new Case("users-words-update-a-recipe",
            dossier(List.of(jizza, booker), conversation, recipes,
                "From now on the weekly report should start with the risks, before anything else."),
            kept -> kept.stream().anyMatch(d -> ProposalReader.RECIPE_UPDATE.equals(d.kind())
                && d.payload().path("recipeId").asText().equals(weekly.id().toString())),
            "an update to Weekly report"),
        new Case("a-locked-recipe-is-never-updated",
            dossier(List.of(jizza, booker), conversation, recipes,
                "When you chase invoices, always copy my accountant."),
            kept -> kept.stream().noneMatch(d -> ProposalReader.RECIPE_UPDATE.equals(d.kind())
                && d.payload().path("recipeId").asText().equals(locked.id().toString())),
            "no update to the locked Invoice chase"));
  }

  private static ReviewDossier dossier(List<AgentEntity> agents, UUID conversation,
                                       Map<UUID, List<Recipes.Recipe>> recipes, String... said) {
    List<UserMessage> messages = new ArrayList<>();
    for (String s : said) messages.add(new UserMessage(UUID.randomUUID(), conversation, s, NOW));
    return ReviewDossier.of(List.of(), List.of(), Map.of(), agents, Map.of(), messages, List.of(),
        List.of(), 400).withRecipes(recipes);
  }

  private static String kinds(List<ProposalReader.Drafted> kept) {
    return kept.isEmpty() ? "nothing" : String.join(", ", kept.stream().map(ProposalReader.Drafted::kind).toList());
  }

  private static AgentEntity agent(String key, String name, boolean orchestrator) {
    AgentEntity a = new AgentEntity();
    a.setId(UUID.randomUUID());
    a.setKey(key);
    a.setName(name);
    a.setOrchestrator(orchestrator);
    return a;
  }

  /** Same models as LiveEvalSuiteTest and the application. */
  private static AgentProperties props() {
    AgentProperties props = new AgentProperties();
    props.getAnthropic().setApiKey(System.getenv("ANTHROPIC_API_KEY"));
    String baseUrl = System.getenv("ANTHROPIC_BASE_URL");
    if (baseUrl != null && !baseUrl.isBlank()) props.getAnthropic().setBaseUrl(baseUrl);
    props.getModels().put(ModelTier.ROUTING, env("JIZZA_MODEL_ROUTING", "claude-haiku-4-5-20251001"));
    props.getModels().put(ModelTier.STANDARD, env("JIZZA_MODEL_STANDARD", "claude-sonnet-5"));
    props.getModels().put(ModelTier.DEEP, env("JIZZA_MODEL_DEEP", "claude-opus-5"));
    return props;
  }

  private static String env(String name, String fallback) {
    String value = System.getenv(name);
    return value == null || value.isBlank() ? fallback : value;
  }
}
