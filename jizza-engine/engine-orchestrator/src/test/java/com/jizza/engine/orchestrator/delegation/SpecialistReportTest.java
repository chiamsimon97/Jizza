package com.jizza.engine.orchestrator.delegation;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.agent.AgentResult;
import com.jizza.engine.api.util.Json;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SpecialistReportTest {

  private static AgentResult result(String text, boolean cut, String error) {
    return new AgentResult(UUID.randomUUID(), "Vita", text, List.of(), cut, 0, 0, error);
  }

  @Test
  void readsTheTwoLinesAtTheEndAndTakesThemOff() {
    var node = Json.obj();
    String answer = SpecialistReport.read(result("Done it.\n**Status:** done\nLeft: none", false, null), node);
    assertThat(answer).isEqualTo("Done it.");
    assertThat(node.path("status").asText()).isEqualTo("done");
    assertThat(node.has("left")).isFalse();
  }

  @Test
  void aStatusLineInTheMiddleOfTheAnswerIsLeftAlone() {
    var node = Json.obj();
    String text = "Status: blocked was the old state.\nNow it works fine.";
    assertThat(SpecialistReport.read(result(text, false, null), node)).isEqualTo(text);
    assertThat(node.path("status").asText()).isEqualTo("done");
  }

  @Test
  void theRunItselfWinsOverWhatTheAnswerSays() {
    var cut = Json.obj();
    SpecialistReport.read(result("Half of it.\nStatus: done", true, null), cut);
    assertThat(cut.path("status").asText()).isEqualTo("partly");
    var stuck = Json.obj();
    SpecialistReport.read(result("STUCK: I need your bank login", false, null), stuck);
    assertThat(stuck.path("status").asText()).isEqualTo("blocked");
    var failed = Json.obj();
    SpecialistReport.read(result("", false, "model down"), failed);
    assertThat(failed.path("status").asText()).isEqualTo("failed");
  }

  @Test
  void theAskEndsWithTheTwoLines() {
    assertThat(SpecialistReport.ask("sleep trend")).startsWith("sleep trend").contains("Status:").contains("Left:");
  }
}
