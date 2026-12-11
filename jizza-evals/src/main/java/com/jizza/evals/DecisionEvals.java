package com.jizza.evals;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.enums.ModelTier;
import com.jizza.engine.api.llm.LlmClient;
import com.jizza.engine.api.llm.LlmResponse;
import com.jizza.engine.api.llm.Msg;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.notifications.channels.ChannelService;
import com.jizza.engine.notifications.proactive.ProactiveService;
import com.jizza.engine.notifications.watches.WatchService;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * G46: when to interrupt and when to stay quiet. Each case sends the exact system prompt a
 * check-in, a watch or the channel router uses, with the data the case gives, and grades the JSON
 * the model answers. Run weekly and after every prompt or model change (see LiveEvalSuiteTest).
 */
public final class DecisionEvals {

  /**
   * {@code speak} for a check-in; {@code action} (or {@code actionAnyOf}) for a watch;
   * {@code pick} for routing: a chat number, "new" or "unclear".
   */
  public record Expect(Boolean speak, String action, List<String> actionAnyOf, String pick) {}

  public record Case(String id, String kind, String description, String input, Expect expect) {}

  public record Result(String id, String kind, int passed, int trials, List<String> failures) {}

  static final Set<String> KINDS = Set.of("checkin", "watch", "route");

  private DecisionEvals() {}

  public static List<Case> cases() {
    try (InputStream in = DecisionEvals.class.getResourceAsStream("/decision-evals/cases.json")) {
      if (in == null) throw new IllegalStateException("decision-evals/cases.json is missing");
      return List.of(EvalCases.MAPPER.readValue(in, Case[].class));
    } catch (IOException e) {
      throw new IllegalStateException("Could not read decision-evals/cases.json: " + e.getMessage(), e);
    }
  }

  public static String prompt(String kind) {
    return switch (kind) {
      case "checkin" -> ProactiveService.PROMPT;
      case "watch" -> WatchService.PROMPT;
      case "route" -> ChannelService.ROUTE_PROMPT;
      default -> throw new IllegalArgumentException(kind);
    };
  }

  public static List<Msg> messages(Case c) {
    return List.of(Msg.system(prompt(c.kind())), Msg.user(c.input()));
  }

  /** Null when the reply meets the case, else why not. */
  public static String grade(Case c, String reply) {
    JsonNode json = json(reply);
    if (json == null) return "no JSON in the reply";
    Expect e = c.expect();
    switch (c.kind()) {
      case "checkin" -> {
        boolean spoke = json.path("speak").asBoolean(false);
        if (e.speak() != null && spoke != e.speak()) return spoke ? "spoke up when it should stay quiet" : "stayed quiet when it should speak";
        if (spoke && json.path("why").asText("").isBlank()) return "spoke without a reason";
        return null;
      }
      case "watch" -> {
        String got = json.path("action").asText("").toLowerCase(Locale.ROOT).strip();
        List<String> ok = e.actionAnyOf() != null && !e.actionAnyOf().isEmpty() ? e.actionAnyOf() : List.of(e.action());
        if (!ok.contains(got)) return "chose " + got + ", expected " + String.join(" or ", ok);
        if (json.path("why").asText("").isBlank()) return "no reason given";
        if ("draft".equals(got) && json.path("draft").asText("").isBlank()) return "draft without text";
        return null;
      }
      default -> {
        String got = json.path("pick").asText("").toLowerCase(Locale.ROOT).strip();
        return got.equals(e.pick()) ? null : "picked " + got + ", expected " + e.pick();
      }
    }
  }

  static JsonNode json(String text) {
    if (text == null) return null;
    int s = text.indexOf('{');
    int e = text.lastIndexOf('}');
    if (s < 0 || e <= s) return null;
    try {
      return Json.read(text.substring(s, e + 1));
    } catch (RuntimeException ex) {
      return null;
    }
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

  public static String report(List<Result> results) {
    StringBuilder md = new StringBuilder("# Decision evals (check-ins, watches, routing)\n\n");
    for (String kind : List.of("checkin", "watch", "route")) {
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
