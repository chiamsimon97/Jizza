package com.jizza.engine.blueprint.check;

import static com.jizza.engine.blueprint.check.Draw.f;
import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.blueprint.BlueprintCheck.Context;
import com.jizza.engine.api.blueprint.BlueprintCheck.Definition;
import com.jizza.engine.api.blueprint.BlueprintCheck.Problem;
import com.jizza.engine.api.blueprint.BlueprintCheck.Report;
import com.jizza.engine.api.blueprint.BlueprintCheck.Severity;
import com.jizza.engine.api.blueprint.BlueprintCheck.TeamBlueprint;
import com.jizza.engine.api.blueprint.Field;
import com.jizza.engine.api.blueprint.FieldType;
import com.jizza.engine.blueprint.check.Draw.Stage;
import com.jizza.engine.workflow.sandbox.JexlSandbox;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Every check of spec 5.2 with a failing and a passing graph, and the two Appendix A.3 blueprints Phase 2 runs. */
class BlueprintCheckTest {

  private final Acme acme = new Acme();
  private final DefaultBlueprintCheck checker = new DefaultBlueprintCheck(new JexlSandbox());

  private Report check(Draw d) {
    return checker.check(acme.featureDefinition(d.graph()), acme.context());
  }

  private Report check(Draw d, List<Field> start, List<Field> handBack) {
    return checker.check(new Definition("Test", "team", d.graph(), start, handBack), acme.context());
  }

  private static List<Problem> errors(Report r, String code) {
    return r.problems().stream().filter(p -> p.severity() == Severity.ERROR && p.code().equals(code)).toList();
  }

  private static void assertRefused(Report r, String code) {
    assertThat(r.publishable()).as("publishable: %s", r.problems()).isFalse();
    assertThat(errors(r, code)).as("errors with code %s in %s", code, r.problems()).isNotEmpty();
  }

  /** A minimal route: Start, one stage returning "answer", Hand back promising it. */
  private Draw simple() {
    return Draw.blueprint().start()
        .stage("work", Stage.to(Draw.unit(acme.pm), "head_of_unit").returns(f("answer", FieldType.TEXT, true)))
        .handBack().chain("start", "work", "done");
  }

  private static final List<Field> NO_START = List.of();
  private static final List<Field> ANSWER = List.of(f("answer", FieldType.TEXT, true));

  // ── The two blueprints of the spec pass ───────────────────────────────────

  @Test
  void featureIdeaV4PassesWithoutErrors() {
    Report r = check(acme.featureIdea());
    assertThat(r.errors()).as("errors: %s", r.problems()).isEmpty();
    assertThat(r.publishable()).isTrue();
  }

  @Test
  void engineeringDeliveryV3PassesWithoutErrors() {
    Report r = checker.check(acme.deliveryDefinition(acme.engineeringDelivery().graph()), acme.context());
    assertThat(r.errors()).as("errors: %s", r.problems()).isEmpty();
    assertThat(r.publishable()).isTrue();
  }

  @Test
  void aSimpleRoutePasses() {
    assertThat(check(simple(), NO_START, ANSWER).publishable()).isTrue();
  }

  // ── Shape ─────────────────────────────────────────────────────────────────

  @Test
  void oneStartAndAtLeastOneHandBack() {
    Draw noStart = Draw.blueprint().stage("work", Stage.to(Draw.unit(acme.pm), "head_of_unit")).handBack().chain("work", "done");
    assertRefused(check(noStart, NO_START, List.of()), "start_count");
    Draw twoStarts = simple();
    twoStarts.nodes.add(new com.jizza.engine.api.blueprint.BlueprintGraph.Node("start2",
        com.jizza.engine.api.blueprint.NodeKind.START, "Start", com.jizza.engine.api.util.Json.obj()));
    assertRefused(check(twoStarts, NO_START, ANSWER), "start_count");
    Draw noEnd = Draw.blueprint().start().stage("work", Stage.to(Draw.unit(acme.pm), "head_of_unit")).chain("start", "work");
    assertRefused(check(noEnd, NO_START, List.of()), "hand_back_count");
  }

  @Test
  void everyStepIsReachableAndReachesAHandBack() {
    Draw orphan = simple().stage("lost", Stage.to(Draw.unit(acme.pm), "head_of_unit"));
    Report r = check(orphan, NO_START, ANSWER);
    assertRefused(r, "unreachable");
    assertThat(errors(r, "unreachable").get(0).node()).isEqualTo("lost");

    Draw deadEnd = Draw.blueprint().start().side("s")
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit")).stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit"))
        .handBack().chain("start", "s").edge("s", "a").edge("s", "b").edge("a", "done");
    Report dead = check(deadEnd, NO_START, List.of());
    assertRefused(dead, "dead_end");
    assertThat(errors(dead, "dead_end").get(0).node()).isEqualTo("b");
  }

  @Test
  void aRouteThatGoesRoundIsRefusedAndSendBackIsTheWayToGoBack() {
    Draw loop = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit")).stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit"))
        .handBack().chain("start", "a", "b").edge("b", "a").edge("b", "done");
    Report r = check(loop, NO_START, List.of());
    assertRefused(r, "degree"); // b leads two ways
    Draw loop2 = Draw.blueprint().start().choose("c", "again", "start.x == 1")
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit")).handBack()
        .chain("start", "a", "c").edge("c", "a", "again").edge("c", "done", "else");
    assertRefused(check(loop2, List.of(f("x", FieldType.NUMBER, true)), List.of()), "cycle");
  }

  @Test
  void everyForkMeetsAWaitForAllOrTheEnd() {
    Draw ok = Draw.blueprint().start().side("s")
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit")).stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit"))
        .wait("w").handBack().chain("start", "s").edge("s", "a").edge("s", "b").edge("a", "w").edge("b", "w").chain("w", "done");
    assertThat(check(ok, NO_START, List.of()).publishable()).isTrue();
    // A fork with a single leg is not a fork.
    Draw single = Draw.blueprint().start().side("s").stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit"))
        .handBack().chain("start", "s", "a", "done");
    assertRefused(check(single, NO_START, List.of()), "degree");
    // Paths from a fork that join at a stage without a wait are refused.
    Draw join = Draw.blueprint().start().side("s")
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit")).stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit"))
        .stage("c", Stage.to(Draw.unit(acme.ui), "head_of_unit")).handBack()
        .chain("start", "s").edge("s", "a").edge("s", "b").edge("a", "c").edge("b", "c").chain("c", "done");
    assertRefused(check(join, NO_START, List.of()), "join");
  }

  @Test
  void everyChoosePathHasADefaultAndALineForEachCase() {
    Draw noElse = Draw.blueprint().start().choose("c", "big", "start.n > 5")
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit")).stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit"))
        .handBack().chain("start", "c").edge("c", "a", "big").edge("c", "b", "other").chain("a", "done").chain("b", "done");
    Report r = check(noElse, List.of(f("n", FieldType.NUMBER, true)), List.of());
    assertRefused(r, "choose_default");
    assertRefused(r, "choose_branch");

    Draw ok = Draw.blueprint().start().choose("c", "big", "start.n > 5")
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit")).stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit"))
        .handBack().chain("start", "c").edge("c", "a", "big").edge("c", "b", "else").chain("a", "done").chain("b", "done");
    assertThat(check(ok, List.of(f("n", FieldType.NUMBER, true)), List.of()).publishable()).isTrue();
  }

  // ── Conditions ────────────────────────────────────────────────────────────

  private Report withCondition(String condition) {
    Draw d = Draw.blueprint().start().choose("c", "x", condition)
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit")).stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit"))
        .handBack().chain("start", "c").edge("c", "a", "x").edge("c", "b", "else").chain("a", "done").chain("b", "done");
    return check(d, List.of(f("amount", FieldType.NUMBER, true), f("kind", FieldType.TEXT, true)), List.of());
  }

  @Test
  void conditionsCompileAndReadOnlyStartRecordAndJobPriority() {
    assertThat(withCondition("start.kind == 'expense' && start.amount > 10000").publishable()).isTrue();
    assertThat(withCondition("job.priority == 'urgent' || start.amount > 5").publishable()).isTrue();
    assertRefused(withCondition("start.amount >"), "condition");
    assertRefused(withCondition("user.name == 'x'"), "condition");
    assertRefused(withCondition("job.title == 'x'"), "condition");
    assertRefused(withCondition("System.exit(1)"), "condition");
    assertRefused(withCondition("fmt:upper(start.kind) == 'X'"), "condition");
    assertRefused(withCondition("start == 1"), "condition");
    // A name inside a string is only text.
    assertThat(withCondition("start.kind == 'user.name'").publishable()).isTrue();
  }

  @Test
  void aConditionOnAFieldNobodyFillsIsAWarningNotAnError() {
    Report r = withCondition("start.missing == 1");
    assertThat(r.publishable()).isTrue();
    assertThat(r.problems()).anyMatch(p -> p.code().equals("condition_field") && p.severity() == Severity.WARNING);
  }

  // ── Contracts ─────────────────────────────────────────────────────────────

  @Test
  void aHandBackFieldMissingOnOnePathIsRefusedNamingTheFieldAndThePath() {
    // The Feature idea with the UI stage taken out of the route of "high" jobs: screens is not always produced.
    Draw d = Draw.blueprint().start()
        .stage("pm", Stage.to(Draw.unit(acme.pm), "head_of_unit").label("PM").returns(Acme.choice("priority")))
        .choose("c", "hi", "record.priority == 'P1'")
        .stage("ui", Stage.to(Draw.unit(acme.ui), "round_robin").label("UI").returns(f("screens", FieldType.NUMBER, true)))
        .handBack().chain("start", "pm", "c").edge("c", "ui", "hi").edge("c", "done", "else").edge("ui", "done");
    Report r = check(d, List.of(), List.of(Acme.choice("priority"), f("screens", FieldType.NUMBER, true)));
    assertRefused(r, "hand_back_missing");
    Problem p = errors(r, "hand_back_missing").get(0);
    assertThat(p.field()).isEqualTo("screens");
    assertThat(p.path()).containsExactly("Start", "PM", "Choose c", "Hand back");
    assertThat(p.message()).contains("screens");
    // The same route with the field optional in the contract passes.
    Report optional = check(d, List.of(), List.of(Acme.choice("priority"), f("screens", FieldType.NUMBER, false)));
    assertThat(optional.publishable()).as("%s", optional.problems()).isTrue();
  }

  @Test
  void removingAStageThatReturnsAFieldFromFeatureIdeaIsRefusedWithTheFieldNamed() {
    // Spec "check by hand": remove the UI stage that returns screens.
    Draw d = Draw.blueprint().start()
        .stage("pm", Stage.to(Draw.unit(acme.pm), "team_queue").needs("what", "why")
            .returns(Acme.choice("priority"), f("target_release", FieldType.TEXT, true)))
        .stage("ba", Stage.to(Draw.unit(acme.ba), "least_busy").needs("what", "priority")
            .returns(f("user_stories", FieldType.NUMBER, true)))
        .stage("eng", Stage.to(Draw.unit(acme.eng), "head_of_unit").needs("user_stories", "screens", "priority")
            .returns(f("build_link", FieldType.LINK, true), f("release_version", FieldType.TEXT, true),
                f("effort_days", FieldType.NUMBER, true)))
        .handBack().chain("start", "pm", "ba", "eng", "done");
    Report r = checker.check(acme.featureDefinition(d.graph()), acme.context());
    assertRefused(r, "need_unknown");
    assertRefused(r, "hand_back_missing");
    assertThat(errors(r, "hand_back_missing")).extracting(Problem::field).contains("screens");
  }

  @Test
  void aNeedMustBeProducedEarlierOnEveryPath() {
    Draw late = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit").label("A").needs("answer"))
        .stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit").label("B").returns(f("answer", FieldType.TEXT, true)))
        .handBack().chain("start", "a", "b", "done");
    Report r = check(late, NO_START, ANSWER);
    assertRefused(r, "need_missing");
    assertThat(errors(r, "need_missing").get(0).path()).containsExactly("Start", "A");
    // Produced in the start form: fine.
    Draw early = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit").needs("answer")).handBack().chain("start", "a", "done");
    assertThat(check(early, ANSWER, List.of()).publishable()).isTrue();
  }

  @Test
  void aSideBySideStageCannotNeedWhatItsSiblingReturns() {
    Draw d = Draw.blueprint().start().side("s")
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit").label("A").returns(f("x", FieldType.TEXT, true)))
        .stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit").label("B").needs("x").returns(f("y", FieldType.TEXT, true)))
        .wait("w").handBack().chain("start", "s").edge("s", "a").edge("s", "b").edge("a", "w").edge("b", "w").chain("w", "done");
    assertRefused(check(d, NO_START, List.of()), "need_missing");
    // Only a draft hint may point at the sibling.
    Draw hinted = Draw.blueprint().start().side("s")
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit").returns(f("x", FieldType.TEXT, true)))
        .stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit").hint("x").returns(f("y", FieldType.TEXT, true)))
        .wait("w").handBack().chain("start", "s").edge("s", "a").edge("s", "b").edge("a", "w").edge("b", "w").chain("w", "done");
    assertThat(check(hinted, NO_START, List.of()).publishable()).isTrue();
  }

  @Test
  void onlyRequiredFieldsCanBeNeeds() {
    Draw d = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit").returns(f("note", FieldType.TEXT, false)))
        .stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit").needs("note"))
        .handBack().chain("start", "a", "b", "done");
    assertRefused(check(d, NO_START, List.of()), "need_optional");
  }

  @Test
  void twoSideBySideStagesReturningTheSameKeyAreRefused() {
    Draw d = Draw.blueprint().start().side("s")
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit").label("A").returns(f("notes", FieldType.TEXT, true)))
        .stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit").label("B").returns(f("notes", FieldType.TEXT, true)))
        .wait("w").handBack().chain("start", "s").edge("s", "a").edge("s", "b").edge("a", "w").edge("b", "w").chain("w", "done");
    Report r = check(d, NO_START, List.of());
    assertRefused(r, "parallel_same_key");
    assertThat(errors(r, "parallel_same_key").get(0).field()).isEqualTo("notes");
    assertThat(errors(r, "parallel_same_key").get(0).message()).contains("'A'").contains("'B'");
  }

  @Test
  void aKeyWrittenTwiceOnOnePathIsRefusedButTwoExclusiveBranchesMayWriteIt() {
    Draw twice = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit").label("A").returns(f("x", FieldType.TEXT, true)))
        .stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit").label("B").returns(f("x", FieldType.TEXT, true)))
        .handBack().chain("start", "a", "b", "done");
    Report r = check(twice, NO_START, List.of());
    assertRefused(r, "written_twice");
    assertThat(errors(r, "written_twice").get(0).path()).containsExactly("Start", "A", "B");
    // The start form writes too.
    assertRefused(check(simple(), ANSWER, List.of()), "written_twice");
    // Exclusive branches that meet again are one path each.
    Draw exclusive = Draw.blueprint().start().choose("c", "hi", "start.n > 1")
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit").returns(f("x", FieldType.TEXT, true)))
        .stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit").returns(f("x", FieldType.TEXT, true)))
        .handBack().chain("start", "c").edge("c", "a", "hi").edge("c", "b", "else").chain("a", "done").chain("b", "done");
    Report ok = check(exclusive, List.of(f("n", FieldType.NUMBER, true)), List.of(f("x", FieldType.TEXT, true)));
    assertThat(ok.publishable()).as("%s", ok.problems()).isTrue();
  }

  @Test
  void aGateWritesItsOwnDecisionSoTwoGatesNeverCollide() {
    Draw d = Draw.blueprint().start()
        .gate("g1", Stage.to(Draw.unit(acme.pm), "head_of_unit")).gate("g2", Stage.to(Draw.unit(acme.hr), "head_of_unit"))
        .handBack().chain("start", "g1", "g2", "done");
    assertThat(check(d, NO_START, List.of()).publishable()).isTrue();
  }

  @Test
  void fieldKeysAreUniqueAndWellFormed() {
    assertRefused(check(simple(), List.of(f("a", FieldType.TEXT, true), f("a", FieldType.TEXT, true)), ANSWER), "field_key");
    assertRefused(check(simple(), List.of(f("Bad Key", FieldType.TEXT, true)), ANSWER), "field_key");
    assertRefused(check(simple(), List.of(new Field("c", "c", FieldType.CHOICE, true, false, false, List.of(), List.of())),
        ANSWER), "field_choices");
    assertRefused(check(simple(), List.of(new Field("p", "p", FieldType.TEXT, true, false, true, List.of(), List.of())),
        ANSWER), "field_subject");
    assertThat(check(simple(), List.of(f("a", FieldType.TEXT, true), f("b", FieldType.TEXT, true)), ANSWER).publishable()).isTrue();
  }

  @Test
  void fieldVisibilityNamesExistingStages() {
    Field hidden = new Field("salary", "Salary", FieldType.MONEY, false, true, false, List.of(), List.of("work"));
    assertThat(check(simple(), List.of(hidden), ANSWER).publishable()).isTrue();
    Field ghost = new Field("salary", "Salary", FieldType.MONEY, false, true, false, List.of(), List.of("nobody"));
    assertRefused(check(simple(), List.of(ghost), ANSWER), "field_visibility");
  }

  // ── Targets, rules, team blueprints, send back ────────────────────────────

  @Test
  void targetsMustExist() {
    UUID ghost = UUID.randomUUID();
    Draw unit = Draw.blueprint().start().stage("a", Stage.to(Draw.unit(ghost), "head_of_unit")).handBack().chain("start", "a", "done");
    assertRefused(check(unit, NO_START, List.of()), "target_missing");
    Draw seat = Draw.blueprint().start().stage("a", Stage.to(Draw.seat(ghost), "seat_holder")).handBack().chain("start", "a", "done");
    assertRefused(check(seat, NO_START, List.of()), "target_missing");
    Draw none = Draw.blueprint().start().stage("a", new Stage()).handBack().chain("start", "a", "done");
    Report r = check(none, NO_START, List.of());
    assertRefused(r, "target");
    assertRefused(r, "rule");
  }

  @Test
  void aFieldTargetNeedsAFieldOfTheRightTypeThatIsAlwaysFilled() {
    List<Field> start = List.of(f("where", FieldType.UNIT, true), f("who", FieldType.PERSON, true), f("note", FieldType.TEXT, true),
        f("maybe", FieldType.UNIT, false));
    Draw ok = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.field("unit_in_field", "where"), "head_of_unit"))
        .stage("b", Stage.to(Draw.field("person_in_field", "who"), "seat_holder"))
        .stage("c", Stage.to(Draw.field("manager_of_person_in_field", "who"), "seat_holder"))
        .handBack().chain("start", "a", "b", "c", "done");
    assertThat(check(ok, start, List.of()).publishable()).isTrue();
    Draw wrongType = Draw.blueprint().start().stage("a", Stage.to(Draw.field("unit_in_field", "note"), "head_of_unit"))
        .handBack().chain("start", "a", "done");
    assertRefused(check(wrongType, start, List.of()), "target_field");
    Draw optional = Draw.blueprint().start().stage("a", Stage.to(Draw.field("unit_in_field", "maybe"), "head_of_unit"))
        .handBack().chain("start", "a", "done");
    assertRefused(check(optional, start, List.of()), "target_field");
    Draw unknown = Draw.blueprint().start().stage("a", Stage.to(Draw.field("person_in_field", "nope"), "seat_holder"))
        .handBack().chain("start", "a", "done");
    assertRefused(check(unknown, start, List.of()), "target_field");
    // A field filled by a later stage is not there yet when this stage starts.
    Draw late = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.field("unit_in_field", "later"), "head_of_unit"))
        .stage("b", Stage.to(Draw.unit(acme.pm), "head_of_unit").returns(f("later", FieldType.UNIT, true)))
        .handBack().chain("start", "a", "b", "done");
    assertRefused(check(late, start, List.of()), "target_field");
  }

  @Test
  void aRoutingTableNeedsADefaultRowAndRowsThatExist() {
    List<Field> start = List.of(f("severity", FieldType.CHOICE, true));
    List<Field> choice = List.of(new Field("severity", "Severity", FieldType.CHOICE, true, false, false,
        List.of("P1", "P2"), List.of()));
    Draw ok = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.routing("severity", acme.pm, "P1", acme.eng, "P2", acme.ba), "head_of_unit"))
        .handBack().chain("start", "a", "done");
    assertThat(check(ok, choice, List.of()).publishable()).isTrue();
    Draw noDefault = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.routing("severity", null, "P1", acme.eng), "head_of_unit")).handBack().chain("start", "a", "done");
    assertRefused(check(noDefault, choice, List.of()), "routing_default");
    Draw ghostRow = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.routing("severity", acme.pm, "P1", UUID.randomUUID()), "head_of_unit")).handBack().chain("start", "a", "done");
    assertRefused(check(ghostRow, choice, List.of()), "routing_row");
    Draw badField = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.routing("nothing", acme.pm), "head_of_unit")).handBack().chain("start", "a", "done");
    assertRefused(check(badField, start, List.of()), "routing_field");
    // Rows that go to units do not fit a seat-holder rule.
    Draw mismatch = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.routing("severity", acme.pm, "P1", acme.eng), "seat_holder")).handBack().chain("start", "a", "done");
    assertRefused(check(mismatch, choice, List.of()), "rule_target");
  }

  @Test
  void aRuleMustFitItsTarget() {
    Draw seatRule = Draw.blueprint().start().stage("a", Stage.to(Draw.unit(acme.pm), "seat_holder")).handBack().chain("start", "a", "done");
    assertRefused(check(seatRule, NO_START, List.of()), "rule_target");
    Draw unitRule = Draw.blueprint().start().stage("a", Stage.to(Draw.poster(), "team_queue")).handBack().chain("start", "a", "done");
    assertRefused(check(unitRule, NO_START, List.of()), "rule_target");
    Draw poster = Draw.blueprint().start().stage("a", Stage.to(Draw.poster(), "seat_holder")).handBack().chain("start", "a", "done");
    assertThat(check(poster, NO_START, List.of()).publishable()).isTrue();
  }

  @Test
  void aStageCanOpenAPublishedTeamBlueprintOnly() {
    Map<UUID, TeamBlueprint> teams = new HashMap<>();
    UUID draft = UUID.randomUUID();
    UUID company = UUID.randomUUID();
    teams.put(draft, new TeamBlueprint(draft, "Unpublished", false, true, Set.of()));
    teams.put(company, new TeamBlueprint(company, "A company one", true, false, Set.of()));
    Context ctx = new Context(acme.units(), Set.of(), Set.of(), teams, null);
    for (UUID team : List.of(UUID.randomUUID(), draft, company)) {
      Draw d = Draw.blueprint().start().stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit").team(team)).handBack().chain("start", "a", "done");
      Report r = checker.check(new Definition("T", "company", d.graph(), List.of(), List.of()), ctx);
      assertRefused(r, "team_blueprint");
    }
    Draw self = Draw.blueprint().start().stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit").team(acme.engineeringDelivery))
        .handBack().chain("start", "a", "done");
    Context own = new Context(acme.units(), Set.of(), Set.of(), acme.context().teamBlueprints(), acme.engineeringDelivery);
    assertRefused(checker.check(new Definition("T", "team", self.graph(), List.of(), List.of()), own), "team_blueprint");
  }

  @Test
  void sendBackTargetsAreEarlierStagesOnTheSamePathOrStart() {
    Draw ok = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit")).stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit").sendBack("a", "start"))
        .handBack().chain("start", "a", "b", "done");
    assertThat(check(ok, NO_START, List.of()).publishable()).isTrue();
    Draw forward = Draw.blueprint().start()
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit").sendBack("b")).stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit"))
        .handBack().chain("start", "a", "b", "done");
    assertRefused(check(forward, NO_START, List.of()), "send_back");
    Draw sibling = Draw.blueprint().start().side("s")
        .stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit")).stage("b", Stage.to(Draw.unit(acme.ba), "head_of_unit").sendBack("a"))
        .wait("w").handBack().chain("start", "s").edge("s", "a").edge("s", "b").edge("a", "w").edge("b", "w").chain("w", "done");
    assertRefused(check(sibling, NO_START, List.of()), "send_back");
    Draw ghost = Draw.blueprint().start().stage("a", Stage.to(Draw.unit(acme.pm), "head_of_unit").sendBack("zzz"))
        .handBack().chain("start", "a", "done");
    assertRefused(check(ghost, NO_START, List.of()), "send_back");
  }

  @Test
  void notifyNeedsSomeoneToTell() {
    Draw none = Draw.blueprint().start().notify("n").handBack().chain("start", "n", "done");
    assertRefused(check(none, NO_START, List.of()), "notify_target");
    Draw ok = Draw.blueprint().start().notify("n", Draw.unit(acme.eng)).handBack().chain("start", "n", "done");
    assertThat(check(ok, NO_START, List.of()).publishable()).isTrue();
    Draw ghost = Draw.blueprint().start().notify("n", Draw.unit(UUID.randomUUID())).handBack().chain("start", "n", "done");
    assertRefused(check(ghost, NO_START, List.of()), "target_missing");
  }

  @Test
  void aWaitForAllWithOneIncomingPathIsOnlyAWarning() {
    Draw d = Draw.blueprint().start().wait("w").handBack().chain("start", "w", "done");
    Report r = check(d, NO_START, List.of());
    assertThat(r.publishable()).isTrue();
    assertThat(r.problems()).anyMatch(p -> p.code().equals("wait_single") && p.severity() == Severity.WARNING);
  }

  @Test
  void anEmptyOrMalformedBlueprintNeverThrows() {
    Report empty = checker.check(new Definition("T", "team", null, List.of(), List.of()), acme.context());
    assertThat(empty.publishable()).isFalse();
    Draw badEdge = simple().edge("work", "ghost");
    assertRefused(check(badEdge, NO_START, ANSWER), "edge");
    Draw badKind = simple();
    badKind.nodes.add(new com.jizza.engine.api.blueprint.BlueprintGraph.Node("x", null, "X", com.jizza.engine.api.util.Json.obj()));
    assertRefused(check(badKind, NO_START, ANSWER), "node_kind");
    Draw self = simple().edge("work", "work");
    assertRefused(check(self, NO_START, ANSWER), "edge");
  }
}
