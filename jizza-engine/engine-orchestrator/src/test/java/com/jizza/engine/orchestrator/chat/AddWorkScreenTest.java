package com.jizza.engine.orchestrator.chat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AddWorkScreenTest {

  @Test
  void theAddWorkPageAddsItsGuide() {
    String sent = JizzaOrchestrator.withScreen("Add this work to my agents: weekly sales report.",
        JizzaOrchestrator.ADD_WORK, null);
    assertThat(sent).startsWith("Add this work to my agents: weekly sales report.")
        .contains("apps_ways_in").contains("app_propose_agent").contains("app_propose_workflow")
        .contains("Never create, save or switch on anything yourself");
  }

  @Test
  void anotherPageGetsOnlyItsName() {
    assertThat(JizzaOrchestrator.withScreen("hi", "agents", null)).doesNotContain("apps_ways_in");
  }
}
