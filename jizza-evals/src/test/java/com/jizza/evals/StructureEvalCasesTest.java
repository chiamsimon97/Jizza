package com.jizza.evals;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.llm.Msg;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The Agent Structures cases are well-formed, name real slots, and are graded as intended. */
class StructureEvalCasesTest {

  private final List<StructureEvals.Case> cases = StructureEvals.cases();

  @Test
  void everyCaseNamesARealSlotOrSpecialist() {
    Set<String> slots = new HashSet<>();
    StructureEvals.structures().forEach(s -> s.slots().forEach(slot -> slots.add(slot.id())));
    Set<String> ids = new HashSet<>();
    for (var c : cases) {
      assertThat(ids.add(c.id())).as("unique id " + c.id()).isTrue();
      assertThat(StructureEvals.KINDS).as(c.id()).contains(c.kind());
      assertThat(c.message()).as(c.id()).isNotBlank();
      var e = c.expect();
      if (c.kind().equals("router")) {
        assertThat(e.route()).as(c.id()).isIn("jizza", "finance", "health", "professional");
      } else {
        assertThat(e.slot() != null || Boolean.TRUE.equals(e.noSlot()) || e.notSlot() != null).as(c.id()).isTrue();
        if (e.slot() != null) assertThat(slots).as(c.id()).contains(e.slot());
        if (e.notSlot() != null) assertThat(slots).as(c.id()).contains(e.notSlot());
        if (e.alsoSlots() != null) assertThat(slots).as(c.id()).containsAll(e.alsoSlots());
      }
    }
    assertThat(cases).extracting(StructureEvals.Case::kind).contains("learner", "router");
  }

  @Test
  void theCasesUseTheProductionPrompts() {
    var learner = cases.stream().filter(c -> c.kind().equals("learner")).findFirst().orElseThrow();
    List<Msg> m = StructureEvals.messages(learner);
    assertThat(m.get(0).text()).contains("Agent records");
    assertThat(m.get(1).text()).contains("professional.certification").contains(learner.message());

    var router = cases.stream().filter(c -> c.kind().equals("router")).findFirst().orElseThrow();
    List<Msg> r = StructureEvals.messages(router);
    assertThat(r.get(0).text()).contains("Specialist Router").contains("Work and career");
    assertThat(r.get(1).text()).contains("professional").contains(router.message());
  }

  @Test
  void gradingReadsSlotsValuesAndRoutes() {
    var cert = byId("learn-cert");
    assertThat(StructureEvals.grade(cert, """
        {"facts":[{"content":"Passed AWS SAA","slot":"professional.certification",
          "values":{"name":"AWS Certified Solutions Architect – Associate"}}]}""")).isNull();
    assertThat(StructureEvals.grade(cert, "{\"facts\":[{\"content\":\"Passed AWS\"}]}")).contains("expected");

    var two = byId("learn-skills-two");
    assertThat(StructureEvals.grade(two, """
        {"facts":[{"slot":"professional.skill","values":{"name":"Kotlin"}}]}""")).contains("another");
    assertThat(StructureEvals.grade(two, """
        {"facts":[{"slot":"professional.skill","values":{"name":"Kotlin"}},
                  {"slot":"professional.skill","values":{"name":"Rust"}}]}""")).isNull();

    var pay = byId("learn-pay");
    assertThat(StructureEvals.grade(pay, """
        {"facts":[{"slot":"professional.compensation","values":{"kind":"ctc","amount":"3200000"}}]}""")).isNull();

    assertThat(StructureEvals.grade(byId("learn-not-work"), "{\"facts\":[{\"content\":\"Likes coffee\"}]}")).isNull();
    assertThat(StructureEvals.grade(byId("route-cert"), "{\"answer\":\"professional\"}")).isNull();
    assertThat(StructureEvals.grade(byId("route-small-talk"), "{\"answer\":\"professional\"}")).contains("jizza");
  }

  private StructureEvals.Case byId(String id) {
    return cases.stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
  }
}
