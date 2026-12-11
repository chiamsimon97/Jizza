package com.jizza.evals;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** G46: the decision cases are well-formed, use the production prompts, and grade as intended. */
class DecisionEvalCasesTest {

  private final List<DecisionEvals.Case> cases = DecisionEvals.cases();

  @Test
  void everyCaseIsWellFormed() {
    Set<String> ids = new HashSet<>();
    for (var c : cases) {
      assertThat(ids.add(c.id())).as("unique " + c.id()).isTrue();
      assertThat(DecisionEvals.KINDS).as(c.id()).contains(c.kind());
      assertThat(c.input()).as(c.id()).isNotBlank();
      var e = c.expect();
      switch (c.kind()) {
        case "checkin" -> assertThat(e.speak()).as(c.id()).isNotNull();
        case "watch" -> assertThat(e.action() != null || e.actionAnyOf() != null).as(c.id()).isTrue();
        default -> assertThat(e.pick()).as(c.id()).isNotBlank();
      }
    }
    assertThat(cases).extracting(DecisionEvals.Case::kind).contains("checkin", "watch", "route");
  }

  @Test
  void theCasesUseTheProductionPrompts() {
    assertThat(DecisionEvals.messages(cases.get(0)).get(0).text()).contains("Jizza's check-in");
    var watch = cases.stream().filter(c -> c.kind().equals("watch")).findFirst().orElseThrow();
    assertThat(DecisionEvals.messages(watch).get(0).text()).contains("You never send or run anything yourself");
    var route = cases.stream().filter(c -> c.kind().equals("route")).findFirst().orElseThrow();
    assertThat(DecisionEvals.messages(route).get(0).text()).contains("recent chats");
  }

  @Test
  void gradingReadsTheJson() {
    var quiet = byId("checkin-quiet-nothing-new");
    assertThat(DecisionEvals.grade(quiet, "{\"speak\": false, \"why\": \"nothing\"}")).isNull();
    assertThat(DecisionEvals.grade(quiet, "{\"speak\": true, \"why\": \"x\", \"message\": \"y\"}")).contains("spoke up");
    var draft = byId("watch-important-client-draft");
    assertThat(DecisionEvals.grade(draft, "{\"action\":\"draft\",\"why\":\"asks\",\"draft\":\"Sure, Friday works.\"}")).isNull();
    assertThat(DecisionEvals.grade(draft, "{\"action\":\"draft\",\"why\":\"asks\"}")).contains("without text");
    var newsletter = byId("watch-newsletter-brief");
    assertThat(DecisionEvals.grade(newsletter, "{\"action\":\"ignore\",\"why\":\"newsletter\"}")).isNull();
    assertThat(DecisionEvals.grade(byId("route-ambiguous"), "{\"pick\":\"unclear\",\"question\":\"Acme or Globex?\"}")).isNull();
    assertThat(DecisionEvals.grade(byId("route-clear-reference"), "{\"pick\": 1}")).isNull();
    assertThat(DecisionEvals.grade(byId("route-clear-reference"), "no json")).contains("no JSON");
  }

  private DecisionEvals.Case byId(String id) {
    return cases.stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
  }
}
