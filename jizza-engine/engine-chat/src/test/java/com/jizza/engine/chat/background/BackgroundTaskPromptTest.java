package com.jizza.engine.chat.background;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.jizza.engine.api.util.Json;
import org.junit.jupiter.api.Test;

class BackgroundTaskPromptTest {

  @Test
  void aRetriedPartIsToldWhichActionsMayAlreadyHaveHappened() {
    ArrayNode steps = (ArrayNode) Json.read("""
        [{"title":"Collect invoices","state":"done","result":"12 found"},
         {"title":"Email the summary","state":"pending","unconfirmed":["Send an email"]}]""");
    String prompt = BackgroundTaskService.prompt("Month end", "Do month end", steps, 1, true);
    assertThat(prompt).contains("cut off by a restart")
        .contains("never got their result: Send an email")
        .contains(BackgroundTaskService.STUCK);
  }

  @Test
  void aFreshPartGetsNoSuchWarning() {
    ArrayNode steps = (ArrayNode) Json.read("[{\"title\":\"Collect\",\"state\":\"pending\"}]");
    assertThat(BackgroundTaskService.prompt("T", "A", steps, 0, false)).doesNotContain("never got their result");
    assertThat(BackgroundTaskService.prompt("T", "A", steps, 0, true)).contains("cut off")
        .doesNotContain("never got their result");
  }
}
