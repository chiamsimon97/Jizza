package com.jizza.engine.blueprint.check;

import static com.jizza.engine.blueprint.check.Draw.f;

import com.jizza.engine.api.blueprint.BlueprintCheck;
import com.jizza.engine.api.blueprint.BlueprintGraph;
import com.jizza.engine.api.blueprint.Field;
import com.jizza.engine.api.blueprint.FieldType;
import com.jizza.engine.blueprint.check.Draw.Stage;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Acme Soft's ids and the two blueprints of spec Appendix A.3 that Phase 2 runs: Feature idea and Engineering delivery. */
final class Acme {

  final UUID pm = UUID.randomUUID();
  final UUID ba = UUID.randomUUID();
  final UUID ui = UUID.randomUUID();
  final UUID eng = UUID.randomUUID();
  final UUID backend = UUID.randomUUID();
  final UUID frontend = UUID.randomUUID();
  final UUID qa = UUID.randomUUID();
  final UUID hr = UUID.randomUUID();
  final UUID pmHead = UUID.randomUUID();
  final UUID productManager = UUID.randomUUID();
  final UUID engineeringDelivery = UUID.randomUUID();
  final UUID featureIdea = UUID.randomUUID();

  Set<UUID> units() {
    return Set.of(pm, ba, ui, eng, backend, frontend, qa, hr);
  }

  /** The organization around the blueprints, with Engineering delivery published as a team blueprint. */
  BlueprintCheck.Context context() {
    Map<UUID, BlueprintCheck.TeamBlueprint> teams = new HashMap<>();
    teams.put(engineeringDelivery, new BlueprintCheck.TeamBlueprint(engineeringDelivery, "Engineering delivery", true, true,
        Set.of("build_link", "release_version", "effort_days", "known_limits")));
    return new BlueprintCheck.Context(units(), Set.of(), Set.of(pmHead, productManager), teams, null);
  }

  // ── Feature idea ──────────────────────────────────────────────────────────

  List<Field> featureStart() {
    return List.of(f("what", FieldType.TEXT, true), f("why", FieldType.LONG_TEXT, true), f("product", FieldType.TEXT, true));
  }

  List<Field> featureHandBack() {
    return List.of(choice("priority"), f("target_release", FieldType.TEXT, true), f("user_stories", FieldType.NUMBER, true),
        f("screens", FieldType.NUMBER, true), f("build_link", FieldType.LINK, true), f("release_version", FieldType.TEXT, true),
        f("effort_days", FieldType.NUMBER, true), f("known_limits", FieldType.LONG_TEXT, false));
  }

  static Field choice(String key) {
    return new Field(key, key, FieldType.CHOICE, true, false, false, List.of("P1", "P2", "P3"), List.of());
  }

  Draw featureIdea() {
    return Draw.blueprint().start()
        .stage("pm", Stage.to(Draw.unit(pm), "team_queue").label("PM").positions(pmHead, productManager)
            .needs("what", "why").returns(choice("priority"), f("target_release", FieldType.TEXT, true)).sendBack("start"))
        .side("s1")
        .stage("ba", Stage.to(Draw.unit(ba), "least_busy").label("BA").needs("what", "priority")
            .returns(f("user_stories", FieldType.NUMBER, true), f("stories_link", FieldType.LINK, false)).sendBack("pm"))
        .stage("ui", Stage.to(Draw.unit(ui), "round_robin").label("UI").needs("what").hint("user_stories")
            .returns(f("screens", FieldType.NUMBER, true), f("design_link", FieldType.LINK, false)).sendBack("pm"))
        .wait("w1")
        .stage("eng", Stage.to(Draw.unit(eng), "head_of_unit").label("Engineering").team(engineeringDelivery)
            .needs("user_stories", "screens", "priority")
            .returns(f("build_link", FieldType.LINK, true), f("release_version", FieldType.TEXT, true),
                f("effort_days", FieldType.NUMBER, true), f("known_limits", FieldType.LONG_TEXT, false))
            .sendBack("ba", "ui"))
        .handBack()
        .chain("start", "pm", "s1").edge("s1", "ba").edge("s1", "ui").edge("ba", "w1").edge("ui", "w1")
        .chain("w1", "eng", "done");
  }

  // ── Engineering delivery ──────────────────────────────────────────────────

  List<Field> deliveryStart() {
    return List.of(f("user_stories", FieldType.NUMBER, true), f("screens", FieldType.NUMBER, true), choice("priority"));
  }

  List<Field> deliveryHandBack() {
    return List.of(f("build_link", FieldType.LINK, true), f("release_version", FieldType.TEXT, true),
        f("effort_days", FieldType.NUMBER, true), f("known_limits", FieldType.LONG_TEXT, false));
  }

  static Field yesNo(String key) {
    return new Field(key, key, FieldType.CHOICE, true, false, false, List.of("yes", "no"), List.of());
  }

  Draw engineeringDelivery() {
    return Draw.blueprint().start()
        .stage("triage", Stage.to(Draw.unit(eng), "head_of_unit").label("Head triage").needs("user_stories", "priority")
            .returns(yesNo("needs_backend"), yesNo("needs_frontend")))
        .side("s1")
        .choose("cb", "yes", "record.needs_backend == 'yes'")
        .choose("cf", "yes", "record.needs_frontend == 'yes'")
        .stage("backend", Stage.to(Draw.unit(backend), "team_queue").label("Backend").needs("user_stories", "priority")
            .returns(f("backend_notes", FieldType.LONG_TEXT, false)).sendBack("triage"))
        .stage("frontend", Stage.to(Draw.unit(frontend), "head_of_unit").label("Frontend").needs("screens", "user_stories")
            .returns(f("frontend_notes", FieldType.LONG_TEXT, false)).sendBack("triage"))
        .wait("w1")
        .stage("review", Stage.to(Draw.unitAndBelow(eng), "team_queue").label("Code review")
            .exclude("backend", "frontend").returns(f("review_summary", FieldType.TEXT, true))
            .sendBack("backend", "frontend"))
        .gate("qa", Stage.to(Draw.unit(qa), "head_of_unit").label("QA sign-off").sendBack("backend", "frontend", "review"))
        .stage("signoff", Stage.to(Draw.unit(eng), "head_of_unit").label("Head sign-off").needs("review_summary")
            .returns(f("build_link", FieldType.LINK, true), f("release_version", FieldType.TEXT, true),
                f("effort_days", FieldType.NUMBER, true), f("known_limits", FieldType.LONG_TEXT, false))
            .sendBack("review"))
        .handBack()
        .chain("start", "triage", "s1").edge("s1", "cb").edge("s1", "cf")
        .edge("cb", "backend", "yes").edge("cb", "w1", "else").edge("cf", "frontend", "yes").edge("cf", "w1", "else")
        .edge("backend", "w1").edge("frontend", "w1")
        .chain("w1", "review", "qa", "signoff", "done");
  }

  BlueprintCheck.Definition featureDefinition(BlueprintGraph graph) {
    return new BlueprintCheck.Definition("Feature idea", "company", graph, featureStart(), featureHandBack());
  }

  BlueprintCheck.Definition deliveryDefinition(BlueprintGraph graph) {
    return new BlueprintCheck.Definition("Engineering delivery", "team", graph, deliveryStart(), deliveryHandBack());
  }
}
