package com.jizza.evals;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.enums.ModelTier;
import com.jizza.engine.api.llm.LlmClient;
import com.jizza.engine.api.llm.LlmResponse;
import com.jizza.engine.api.llm.Msg;
import com.jizza.engine.api.structure.AgentStructure;
import com.jizza.engine.chat.thread.SpecialistRouter;
import com.jizza.engine.memory.learning.ConversationMemoryLearner;
import com.jizza.engine.persistence.entity.AgentEntity;
import com.jizza.platform.usecase.agent.AgentTeamUseCase;
import com.jizza.platform.usecase.cato.structure.CatoStructure;
import com.jizza.platform.usecase.finance.structure.KaiStructure;
import com.jizza.platform.usecase.vita.structure.VitaStructure;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Agent Structures evals (Cato spec, Phase 6): does a fact said in chat land in the right record
 * slot with the right values, and does a message go to the right specialist? Each case runs the
 * exact prompt the learner or the router sends, with Kai, Vita and Cato all switched on.
 */
public final class StructureEvals {

  /**
   * What a case expects. Learner: {@code slot} (with {@code values}, case-insensitive "contains"
   * for text, equal for numbers) and {@code alsoSlots} further facts in the same reply;
   * {@code noSlot} no fact goes to any record; {@code notSlot} no fact goes to that slot.
   * Router: {@code route}, a specialist key or "jizza".
   */
  public record Expect(String slot, JsonNode values, List<String> alsoSlots, Boolean noSlot,
                       String notSlot, String route) {}

  public record Case(String id, String kind, String message, Expect expect) {}

  public record Result(String id, String kind, int passed, int trials, List<String> failures) {
    public double rate() { return trials == 0 ? 0 : (double) passed / trials; }
  }

  static final Set<String> KINDS = Set.of("learner", "router");
  static final List<String> SPECIALISTS = List.of("finance", "health", "professional");

  private StructureEvals() {}

  public static List<Case> cases() {
    try (InputStream in = StructureEvals.class.getResourceAsStream("/structure-evals/cases.json")) {
      if (in == null) throw new IllegalStateException("structure-evals/cases.json is missing");
      return List.of(EvalCases.MAPPER.readValue(in, Case[].class));
    } catch (IOException e) {
      throw new IllegalStateException("Could not read structure-evals/cases.json: " + e.getMessage(), e);
    }
  }

  /** Kai, Vita and Cato, all switched on, as the learner and router see them. */
  public static List<AgentStructure> structures() {
    return List.of(new KaiStructure(null, true), new VitaStructure(null, null, true),
        new CatoStructure(null, true));
  }

  /** The built-in finance, health and professional specialists, as the router lists them. */
  public static List<AgentEntity> candidates() {
    List<AgentEntity> out = new ArrayList<>();
    for (var spec : AgentTeamUseCase.builtInTeam()) {
      if (!SPECIALISTS.contains(spec.key())) continue;
      AgentEntity a = new AgentEntity();
      a.setId(UUID.randomUUID());
      a.setKey(spec.key());
      a.setName(spec.name());
      a.setDescription(spec.description());
      out.add(a);
    }
    return out;
  }

  public static List<Msg> messages(Case c) {
    return "router".equals(c.kind())
        ? SpecialistRouter.evalMessages(true, candidates(), structures(), c.message())
        : ConversationMemoryLearner.evalMessages(c.message(), structures());
  }

  /** Null when the reply meets the case, else why not. */
  public static String grade(Case c, String reply) {
    Expect e = c.expect();
    if ("router".equals(c.kind())) {
      String got = SpecialistRouter.evalAnswer(reply, candidates());
      return got.equalsIgnoreCase(e.route()) ? null : "routed to " + got + ", expected " + e.route();
    }
    JsonNode parsed = ConversationMemoryLearner.parse(reply);
    if (parsed == null) return "no JSON in the reply";
    List<JsonNode> facts = new ArrayList<>();
    parsed.path("facts").forEach(facts::add);
    List<String> slots = facts.stream().map(f -> f.path("slot").asText("").strip())
        .filter(s -> !s.isEmpty()).toList();
    if (Boolean.TRUE.equals(e.noSlot()) && !slots.isEmpty()) return "put it in " + slots;
    if (e.notSlot() != null && slots.contains(e.notSlot())) return "put it in " + e.notSlot();
    if (e.slot() != null) {
      JsonNode match = facts.stream().filter(f -> e.slot().equals(f.path("slot").asText("").strip()))
          .filter(f -> valuesMatch(e.values(), f.path("values"))).findFirst().orElse(null);
      if (match == null) {
        return slots.contains(e.slot()) ? "values differ from " + e.values() + " in " + facts
            : "slots " + slots + ", expected " + e.slot();
      }
      List<String> rest = new ArrayList<>(slots);
      rest.remove(e.slot());
      for (String also : e.alsoSlots() == null ? List.<String>of() : e.alsoSlots()) {
        if (!rest.remove(also)) return "slots " + slots + ", expected another " + also;
      }
    }
    return null;
  }

  static boolean valuesMatch(JsonNode expected, JsonNode actual) {
    if (expected == null || expected.isNull() || expected.isMissingNode()) return true;
    var it = expected.fields();
    while (it.hasNext()) {
      var f = it.next();
      JsonNode got = actual.path(f.getKey());
      if (got.isMissingNode() || got.isNull()) return false;
      if (f.getValue().isNumber()) {
        if (!got.isNumber() && !got.asText().matches("-?\\d+(\\.\\d+)?")) return false;
        if (new java.math.BigDecimal(got.asText()).compareTo(f.getValue().decimalValue()) != 0) return false;
      } else if (!got.asText().toLowerCase(Locale.ROOT).contains(f.getValue().asText().toLowerCase(Locale.ROOT))) {
        return false;
      }
    }
    return true;
  }

  public static List<Result> run(LlmClient llm, int trials, String filter) {
    String model = llm.modelFor(ModelTier.ROUTING);
    List<Result> out = new ArrayList<>();
    for (Case c : cases()) {
      if (filter != null && !filter.isBlank() && !c.id().contains(filter.strip())) continue;
      int passed = 0;
      List<String> failures = new ArrayList<>();
      for (int i = 0; i < trials; i++) {
        String why;
        try {
          LlmResponse r = llm.complete(model, messages(c), List.of());
          why = grade(c, r.text());
        } catch (RuntimeException ex) {
          why = "the call failed: " + ex.getMessage();
        }
        if (why == null) passed++;
        else failures.add(why);
      }
      out.add(new Result(c.id(), c.kind(), passed, trials, failures));
    }
    return out;
  }

  /** A short Markdown report: overall rate per kind, then each case below 100%. */
  public static String report(List<Result> results) {
    StringBuilder md = new StringBuilder("# Agent Structures evals\n\n");
    for (String kind : List.of("learner", "router")) {
      int p = results.stream().filter(r -> r.kind().equals(kind)).mapToInt(Result::passed).sum();
      int t = results.stream().filter(r -> r.kind().equals(kind)).mapToInt(Result::trials).sum();
      md.append("- ").append(kind).append(": ").append(p).append(" of ").append(t).append(" passed\n");
    }
    md.append("\n| Case | Passed | Why it failed |\n|---|---|---|\n");
    for (Result r : results) {
      md.append("| ").append(r.id()).append(" | ").append(r.passed()).append("/").append(r.trials())
          .append(" | ").append(r.failures().isEmpty() ? "" : r.failures().getFirst().replace("|", "/"))
          .append(" |\n");
    }
    return md.toString();
  }
}
