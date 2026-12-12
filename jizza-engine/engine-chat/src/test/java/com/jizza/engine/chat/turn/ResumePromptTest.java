package com.jizza.engine.chat.turn;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A chat reply continued after a restart (G21) gets the background-task rule for unconfirmed actions. */
class ResumePromptTest {

  @Test
  void anActionWithNoResultIsNamedAndMustNotBeRepeatedBlindly() {
    Map<String, String> labels = new LinkedHashMap<>();
    Map<String, String> states = new LinkedHashMap<>();
    labels.put("a", "Find the invoice");
    states.put("a", "done");
    labels.put("b", "Submit the expense form");
    states.put("b", "started");
    String prompt = TurnRunner.resumePrompt("File my expense", labels, states);
    assertThat(prompt)
        .contains("- Find the invoice: finished")
        .contains("- Submit the expense form: was running when Jizza stopped")
        .contains("never got their result: Submit the expense form")
        .contains("Do not repeat any of them unless you can see for certain that it did not happen")
        .contains("ask them to check")
        .contains("<message>File my expense</message>");
  }

  @Test
  void finishedAndFailedStepsAreNotCalledUnconfirmed() {
    Map<String, String> labels = new LinkedHashMap<>(Map.of("a", "Read the calendar", "b", "Send a reply"));
    Map<String, String> states = new LinkedHashMap<>(Map.of("a", "done", "b", "failed"));
    assertThat(TurnRunner.resumePrompt("Plan my week", labels, states))
        .contains("Steps from before the restart")
        .doesNotContain("never got their result");
  }

  @Test
  void aReplyCutOffBeforeAnyStepSaysSo() {
    assertThat(TurnRunner.resumePrompt("Hi", new LinkedHashMap<>(), new LinkedHashMap<>()))
        .contains("No step had finished yet.")
        .doesNotContain("never got their result");
  }
}
