package com.jizza.engine.blueprint.check;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.blueprint.BlueprintGraph;
import com.jizza.engine.api.blueprint.Field;
import com.jizza.engine.api.blueprint.JobEngine;
import com.jizza.engine.api.blueprint.JobEngine.Advance;
import com.jizza.engine.api.blueprint.JobEngine.Chose;
import com.jizza.engine.api.blueprint.JobEngine.Complete;
import com.jizza.engine.api.blueprint.JobEngine.Effect;
import com.jizza.engine.api.blueprint.JobEngine.Enter;
import com.jizza.engine.api.blueprint.JobEngine.Input;
import com.jizza.engine.api.blueprint.JobEngine.SendBack;
import com.jizza.engine.api.blueprint.JobEngine.Tokens;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.blueprint.runtime.DefaultJobEngine;
import com.jizza.engine.workflow.sandbox.JexlSandbox;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The job state machine on the two blueprints of Appendix A.3: Fixture A's route (a fork, a Wait for
 * all, a hand-back) and Fixture B's (a Choose path per side, a gate, and send backs that run the
 * stages between again, each with a new attempt).
 */
class JobEngineTest {

  private final Acme acme = new Acme();
  private final JobEngine engine = new DefaultJobEngine(new JexlSandbox());

  /** A job being driven: tokens, record and attempts, advanced the way the job service does. */
  private final class Job {
    final BlueprintGraph graph;
    final List<Field> start;
    Tokens tokens = Tokens.empty();
    final Map<String, Integer> attempts = new HashMap<>();
    final com.fasterxml.jackson.databind.node.ObjectNode record = Json.obj();
    final List<String> open = new java.util.ArrayList<>();
    boolean done;

    Job(BlueprintGraph graph, List<Field> start) {
      this.graph = graph;
      this.start = start;
    }

    Input in() {
      return new Input(graph, start, Json.obj(), record, "normal", tokens, attempts);
    }

    List<Effect> begin() {
      return apply(engine.begin(in()));
    }

    List<Effect> finish(String node) {
      open.remove(node);
      return apply(engine.finished(in(), node));
    }

    Job set(String key, String value) {
      record.put(key, value);
      return this;
    }

    List<Effect> apply(Advance a) {
      tokens = a.tokens();
      for (Effect e : a.effects()) {
        if (e instanceof Enter enter) {
          attempts.put(enter.nodeId(), enter.attempt());
          open.add(enter.nodeId());
        }
        if (e instanceof Complete) done = true;
      }
      return a.effects();
    }

    SendBack sendBack(String from, String to) {
      SendBack plan = engine.sendBack(in(), from, to);
      if (plan.blocked().isEmpty()) {
        open.remove(from);
        apply(plan.advance());
      }
      return plan;
    }
  }

  private static List<String> entered(List<Effect> effects) {
    return effects.stream().filter(e -> e instanceof Enter).map(e -> ((Enter) e).nodeId() + "#" + ((Enter) e).attempt()).toList();
  }

  // ── Fixture A: Feature idea ───────────────────────────────────────────────

  @Test
  void featureIdeaRunsPmThenBaAndUiSideBySideThenEngineeringOnlyAfterBothThenHandsBack() {
    Job job = new Job(acme.featureIdea().graph(), acme.featureStart());
    assertThat(entered(job.begin())).containsExactly("pm#1");
    assertThat(entered(job.finish("pm"))).containsExactly("ba#1", "ui#1");
    // The later of the two enters Engineering, not the first.
    assertThat(job.finish("ui")).isEmpty();
    assertThat(job.open).containsExactly("ba");
    assertThat(entered(job.finish("ba"))).containsExactly("eng#1");
    assertThat(job.done).isFalse();
    List<Effect> last = job.finish("eng");
    assertThat(last).containsExactly(new Complete("done"));
    assertThat(job.done).isTrue();
    assertThat(job.attempts.values()).allMatch(n -> n == 1);
  }

  @Test
  void theOrderTheSideBySideStagesFinishInDoesNotMatter() {
    Job job = new Job(acme.featureIdea().graph(), acme.featureStart());
    job.begin();
    job.finish("pm");
    assertThat(job.finish("ba")).isEmpty();
    assertThat(entered(job.finish("ui"))).containsExactly("eng#1");
  }

  // ── Fixture B: Engineering delivery ───────────────────────────────────────

  private Job delivery(String needsBackend, String needsFrontend) {
    Job job = new Job(acme.engineeringDelivery().graph(), acme.deliveryStart());
    job.begin();
    job.set("needs_backend", needsBackend).set("needs_frontend", needsFrontend);
    return job;
  }

  @Test
  void headTriageDecidesWhichSideBySideStagesRunByAChoosePathPerSide() {
    Job both = delivery("yes", "yes");
    List<Effect> effects = both.finish("triage");
    assertThat(entered(effects)).containsExactlyInAnyOrder("backend#1", "frontend#1");
    assertThat(effects).contains(new Chose("cb", "yes", null), new Chose("cf", "yes", null));

    // Only frontend: the backend path counts as finished, so the Wait for all needs just the frontend.
    Job frontOnly = delivery("no", "yes");
    assertThat(entered(frontOnly.finish("triage"))).containsExactly("frontend#1");
    assertThat(entered(frontOnly.finish("frontend"))).containsExactly("review#1");

    Job neither = delivery("no", "no");
    assertThat(entered(neither.finish("triage"))).containsExactly("review#1");
  }

  @Test
  void aWaitForAllWaitsForEveryPathItsChoosePathsDidTake() {
    Job job = delivery("yes", "yes");
    job.finish("triage");
    assertThat(job.finish("frontend")).isEmpty();
    assertThat(entered(job.finish("backend"))).containsExactly("review#1");
  }

  @Test
  void aSendBackReRunsEveryStageBetweenTheTargetAndTheSenderEachWithANewAttempt() {
    Job job = delivery("yes", "yes");
    job.finish("triage");
    job.finish("frontend");
    job.finish("backend");
    job.finish("review");
    assertThat(job.open).containsExactly("qa");

    // QA sends back to Backend ("Mandate retry missing"): Backend, Code review and QA run again; Frontend's result stands.
    SendBack first = job.sendBack("qa", "backend");
    assertThat(first.reopened()).containsExactlyInAnyOrder("backend", "w1", "review", "qa");
    assertThat(first.blocked()).isEmpty();
    assertThat(entered(first.advance().effects())).containsExactly("backend#2");
    assertThat(job.finish("backend")).isNotEmpty();
    assertThat(job.open).as("the Wait for all fired again with Frontend's old result").containsExactly("review");
    assertThat(job.attempts.get("review")).isEqualTo(2);
    job.finish("review");
    assertThat(job.attempts.get("qa")).isEqualTo(2);

    // And again ("Timeout not handled"): third attempt of each, Frontend and Head triage still one.
    job.sendBack("qa", "backend");
    job.finish("backend");
    job.finish("review");
    assertThat(job.open).containsExactly("qa");
    assertThat(job.attempts).containsEntry("backend", 3).containsEntry("review", 3).containsEntry("qa", 3)
        .containsEntry("frontend", 1).containsEntry("triage", 1);
    assertThat(entered(job.finish("qa"))).containsExactly("signoff#1");
    assertThat(job.finish("signoff")).containsExactly(new Complete("done"));
    assertThat(job.attempts).containsEntry("signoff", 1);
  }

  @Test
  void aSendBackThatWouldStartASixthAttemptIsBlockedAndNamesTheStage() {
    Job job = delivery("yes", "yes");
    job.finish("triage");
    job.finish("frontend");
    job.finish("backend");
    job.finish("review");
    for (int i = 0; i < 4; i++) {
      job.sendBack("qa", "backend");
      job.finish("backend");
      job.finish("review");
    }
    assertThat(job.attempts.get("backend")).isEqualTo(5);
    SendBack refused = job.sendBack("qa", "backend");
    assertThat(refused.blocked()).contains("backend");
    assertThat(job.attempts.get("backend")).as("nothing changed").isEqualTo(5);
    assertThat(job.open).containsExactly("qa");
  }

  @Test
  void aSendBackFromASideBySideStageLeavesTheOtherPathsResultsAlone() {
    Job job = new Job(acme.featureIdea().graph(), acme.featureStart());
    job.begin();
    job.finish("pm");
    job.finish("ba");
    SendBack plan = job.sendBack("ui", "pm");
    assertThat(plan.reopened()).containsExactlyInAnyOrder("pm", "s1", "ui");
    assertThat(job.open).containsExactly("pm");
    assertThat(entered(job.finish("pm"))).as("only the sent-back path starts again").containsExactly("ui#2");
    assertThat(job.attempts).containsEntry("ba", 1).containsEntry("pm", 2).containsEntry("ui", 2);
    assertThat(entered(job.finish("ui"))).containsExactly("eng#1");
  }

  @Test
  void sendingBackToStartWaitsOnThePosterWhoSendsItOnAgain() {
    Job job = new Job(acme.featureIdea().graph(), acme.featureStart());
    job.begin();
    job.finish("pm");
    SendBack plan = job.sendBack("ba", "start");
    assertThat(plan.advance().effects()).isEmpty();
    assertThat(job.tokens.awaitingPoster()).isTrue();
    assertThat(entered(job.apply(engine.resend(job.in())))).containsExactly("pm#2");
    assertThat(job.tokens.awaitingPoster()).isFalse();
  }

  @Test
  void aConditionThatCannotBeReadCountsAsFalseAndSaysSo() {
    Job job = new Job(acme.engineeringDelivery().graph(), acme.deliveryStart());
    job.begin();
    // needs_backend was never filled: an empty value, so "yes" is false and the default path is taken.
    List<Effect> effects = job.finish("triage");
    assertThat(effects).contains(new Chose("cb", "else", null));
    assertThat(entered(effects)).as("no backend, no frontend: straight to code review").containsExactly("review#1");
  }

  @Test
  void aNotifyStepContinuesAtOnceAndAChoosePathTakesTheFirstCaseThatHolds() {
    var d = Draw.blueprint().start()
        .choose("c", "big", "start.amount > 100", "mid", "start.amount > 10")
        .notify("n", Draw.unit(acme.eng))
        .stage("a", Draw.Stage.to(Draw.unit(acme.pm), "head_of_unit"))
        .stage("b", Draw.Stage.to(Draw.unit(acme.pm), "head_of_unit"))
        .handBack()
        .chain("start", "c").edge("c", "n", "big").edge("c", "a", "mid").edge("c", "b", "else")
        .chain("n", "a").chain("a", "done").chain("b", "done");
    List<Field> form = List.of(Draw.f("amount", com.jizza.engine.api.blueprint.FieldType.NUMBER, true));
    for (var c : new Object[][] {{500, List.of("a#1"), true}, {50, List.of("a#1"), false}, {5, List.of("b#1"), false}}) {
      var values = Json.obj().put("amount", (Integer) c[0]);
      Advance a = engine.begin(new Input(d.graph(), form, values, Json.obj(), "normal", Tokens.empty(), Map.of()));
      assertThat(entered(a.effects())).isEqualTo(c[1]);
      assertThat(a.effects().stream().anyMatch(e -> e instanceof JobEngine.Notify)).isEqualTo(c[2]);
    }
  }

  @Test
  void tokensRoundTripThroughJson() {
    Job job = delivery("yes", "yes");
    job.finish("triage");
    JsonNode json = job.tokens.toJson();
    assertThat(Tokens.from(json)).isEqualTo(job.tokens);
    assertThat(Tokens.from(null)).isEqualTo(Tokens.empty());
  }
}
