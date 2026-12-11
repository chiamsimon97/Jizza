package com.jizza.engine.autonomy.guardrail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.jizza.engine.api.util.Json;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class GuardrailConditionsRegexTest {

  private final GuardrailConditions conditions = new GuardrailConditions();
  private final String evil = "a".repeat(40) + "!";

  @Test
  void aBacktrackingPatternOnModelWrittenArgumentsFinishesAndIsNotMet() {
    assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
      assertThat(conditions.conditionHolds("args.text =~ '(a+)+$'",
          Json.obj().put("text", evil))).isFalse();
      assertThat(conditions.conditionHolds("args.text.matches('(a+)+$')",
          Json.obj().put("text", evil))).isFalse();
    });
  }

  @Test
  void ordinaryConditionsStillHold() {
    assertThat(conditions.conditionHolds("args.symbol =~ 'V[A-Z]+'",
        Json.obj().put("symbol", "VOO"))).isTrue();
    assertThat(conditions.conditionHolds("args.symbol =~ ['VOO','VTI']",
        Json.obj().put("symbol", "VTI"))).isTrue();
  }
}
