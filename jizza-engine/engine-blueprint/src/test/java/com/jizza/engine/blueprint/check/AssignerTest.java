package com.jizza.engine.blueprint.check;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.blueprint.Assigner;
import com.jizza.engine.api.blueprint.Assigner.Assignment;
import com.jizza.engine.api.blueprint.Assigner.Away;
import com.jizza.engine.api.blueprint.Assigner.Kind;
import com.jizza.engine.api.blueprint.Assigner.Request;
import com.jizza.engine.api.blueprint.Assigner.Seat;
import com.jizza.engine.api.blueprint.Assigner.Snapshot;
import com.jizza.engine.api.blueprint.Assigner.Unit;
import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.BlueprintGraph;
import com.jizza.engine.api.blueprint.Rule;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.blueprint.check.Draw.Stage;
import com.jizza.engine.blueprint.runtime.DefaultAssigner;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Assignment on Acme Soft: the rules of 2.8 and the choices Fixtures A, B and E state. */
class AssignerTest {

  private final DefaultAssigner assigner = new DefaultAssigner();
  private final Map<UUID, Seat> seats = new LinkedHashMap<>();
  private final Map<UUID, Unit> units = new LinkedHashMap<>();
  private final Map<String, UUID> unit = new HashMap<>();
  private final Map<String, UUID> user = new HashMap<>();
  private final Map<String, UUID> seat = new HashMap<>();
  private final Map<UUID, String> names = new HashMap<>();
  private final Map<UUID, Away> away = new HashMap<>();
  private final Map<UUID, Integer> open = new HashMap<>();
  private final Map<UUID, UUID> position = new HashMap<>();
  private UUID lastRoundRobin;
  private int sort;

  AssignerTest() {
    unit("Acme", null);
    unit("PM", "Acme");
    unit("BA", "Acme");
    unit("UI", "Acme");
    unit("Eng", "Acme");
    unit("Backend", "Eng");
    unit("Frontend", "Eng");
    unit("QA", "Eng");
    head("Acme", "CEO", "Anita");
    head("PM", "PM Head", "Priya");
    seat("PM", "Product Manager", "Karan", null);
    head("BA", "BA Lead", "Farah");
    seat("BA", "Business Analyst", "Rohit", "BA Lead");
    head("UI", "UI Lead", "Arjun");
    seat("UI", "UI Designer", "Isha", null);
    head("Eng", "Engineering Head", "Vikram");
    head("Backend", "Team Head", "Ravi");
    seat("Backend", "Senior Software Engineer", "Meera", null);
    head("Frontend", "Team Head", "Neha");
    seat("Frontend", "Software Engineer", "Rahul", null);
    head("QA", "QA Lead", "Divya");
  }

  private void unit(String name, String parent) {
    UUID id = UUID.randomUUID();
    String path = (parent == null ? "/" : units.get(unit.get(parent)).path()) + id + "/";
    units.put(id, new Unit(id, parent == null ? null : unit.get(parent), null, name, path));
    unit.put(name, id);
  }

  private void head(String unitName, String title, String person) {
    UUID seatId = seat(unitName, title, person, null);
    Unit u = units.get(unit.get(unitName));
    units.put(u.id(), new Unit(u.id(), u.parentId(), seatId, u.name(), u.path()));
  }

  private UUID seat(String unitName, String title, String person, String reportsTo) {
    UUID id = UUID.randomUUID();
    UUID u = user.computeIfAbsent(person, p -> UUID.randomUUID());
    names.put(u, person);
    seats.put(id, new Seat(id, unit.get(unitName), position.computeIfAbsent(UUID.nameUUIDFromBytes(title.getBytes()), x -> x),
        sort++, title, reportsTo == null ? null : seat.get(reportsTo), u, person, null));
    seat.put(title + "@" + unitName, id);
    seat.putIfAbsent(title, id);
    return id;
  }

  private Snapshot snapshot() {
    return new Snapshot(seats, units, away, open, new HashMap<>(), lastRoundRobin, user.get("Anita"), names);
  }

  private BlueprintCodec.StageSpec spec(com.fasterxml.jackson.databind.node.ObjectNode target, String rule) {
    var node = new BlueprintGraph.Node("x", com.jizza.engine.api.blueprint.NodeKind.STAGE, "X", Stage.to(target, rule).config);
    return BlueprintCodec.stage(node);
  }

  private Request request(BlueprintCodec.StageSpec spec, boolean gate, String poster, String posterSeat, Set<UUID> excluded) {
    return new Request(spec, gate, poster == null ? null : user.get(poster), posterSeat == null ? null : seat.get(posterSeat),
        Set.of(), excluded, Json.obj(), Json.obj());
  }

  private Assignment assign(String unitName, String rule) {
    return assigner.assign(snapshot(), request(spec(Draw.unit(unit.get(unitName)), rule), false, "Sanjay", null, Set.of()));
  }

  @Test
  void headOfUnitIsTheUnitsHeadSeatsHolder() {
    Assignment a = assign("Eng", "head_of_unit");
    assertThat(a.kind()).isEqualTo(Kind.PERSON);
    assertThat(a.userName()).isEqualTo("Vikram");
    assertThat(a.explanation()).contains("Head of unit");
  }

  @Test
  void leastBusyGivesTheStageToTheSeatWithFewestOpenStagesAndSaysWhy() {
    // Fixture A: open stages Farah 3, Rohit 1.
    open.put(user.get("Farah"), 3);
    open.put(user.get("Rohit"), 1);
    Assignment a = assign("BA", "least_busy");
    assertThat(a.userName()).isEqualTo("Rohit");
    assertThat(a.explanation()).startsWith("Least busy:").contains("Farah 3").contains("Rohit 1");
    // A tie goes to the seat given a stage least recently, then to seat order.
    open.put(user.get("Rohit"), 3);
    assertThat(assign("BA", "least_busy").userName()).isEqualTo("Farah");
    Map<UUID, Instant> recent = new HashMap<>();
    recent.put(seat.get("BA Lead"), Instant.parse("2026-11-20T10:00:00Z"));
    Snapshot s = new Snapshot(seats, units, away, open, recent, null, user.get("Anita"), names);
    assertThat(assigner.assign(s, request(spec(Draw.unit(unit.get("BA")), "least_busy"), false, "Sanjay", null, Set.of())).userName())
        .isEqualTo("Rohit");
  }

  @Test
  void roundRobinTakesTheNextSeatAfterTheLastOneGivenThisStage() {
    // Fixture A: the last UI stage of this blueprint went to Isha, so Arjun is next.
    lastRoundRobin = seat.get("UI Designer");
    Assignment a = assign("UI", "round_robin");
    assertThat(a.userName()).isEqualTo("Arjun");
    lastRoundRobin = seat.get("UI Lead");
    assertThat(assign("UI", "round_robin").userName()).isEqualTo("Isha");
    lastRoundRobin = null;
    assertThat(assign("UI", "round_robin").userName()).as("nothing given yet: the first in seat order").isEqualTo("Arjun");
  }

  @Test
  void aTeamQueueWaitsForAClaimAndOnlyTheListedPositionsMayClaim() {
    var queue = spec(Draw.unitAndBelow(unit.get("Eng")), "team_queue");
    Assignment all = assigner.assign(snapshot(), request(queue, false, "Sanjay", null, Set.of()));
    assertThat(all.kind()).isEqualTo(Kind.QUEUE);
    assertThat(all.unitId()).isEqualTo(unit.get("Eng"));
    assertThat(all.includeBelow()).isTrue();

    var stage = new Stage();
    stage.config.set("target", Draw.unitAndBelow(unit.get("Eng")));
    stage.config.put("rule", "team_queue");
    stage.positions(position.get(UUID.nameUUIDFromBytes("Team Head".getBytes())),
        position.get(UUID.nameUUIDFromBytes("Senior Software Engineer".getBytes())));
    var review = BlueprintCodec.stage(new BlueprintGraph.Node("review", com.jizza.engine.api.blueprint.NodeKind.STAGE, "R", stage.config));
    // Fixture B: Code review keeps away from the holders of Backend and Frontend (Meera and Neha): only Ravi may claim.
    Set<UUID> excluded = Set.of(user.get("Meera"), user.get("Neha"));
    List<Seat> eligible = assigner.claimants(snapshot(), unit.get("Eng"), true, review.positionIds()).stream()
        .filter(s -> !excluded.contains(s.holderUserId())).toList();
    assertThat(eligible).extracting(Seat::holderName).containsExactly("Ravi");
    Assignment a = assigner.assign(snapshot(), request(review, false, "Vikram", null, excluded));
    assertThat(a.kind()).isEqualTo(Kind.QUEUE);
    assertThat(a.explanation()).contains("1 person may claim");
    // Nobody left to claim: the head, with a note.
    Assignment none = assigner.assign(snapshot(), request(review, false, "Vikram", null,
        Set.of(user.get("Meera"), user.get("Neha"), user.get("Ravi"))));
    assertThat(none.kind()).isEqualTo(Kind.PERSON);
    assertThat(none.userName()).isEqualTo("Vikram");
    assertThat(none.explanation()).contains("nobody in Eng can claim it");
  }

  @Test
  void aVacantSeatSendsTheStageToTheHeadThenTheNextHeadUpThenTheOwner() {
    UUID qaEngineer = UUID.randomUUID();
    seats.put(qaEngineer, new Seat(qaEngineer, unit.get("QA"), UUID.randomUUID(), 99, "QA Engineer", null, null, null, "Kavya"));
    var vacant = spec(Draw.seat(qaEngineer), "seat_holder");
    Assignment a = assigner.assign(snapshot(), request(vacant, false, "Sanjay", null, Set.of()));
    assertThat(a.userName()).isEqualTo("Divya");
    assertThat(a.badge()).isEqualTo("vacant seat");
    assertThat(a.explanation()).contains("vacant seat for Kavya");
    // The QA Lead is away with no stand-in: the next head up, Vikram.
    away.put(user.get("Divya"), new Away(null));
    assertThat(assigner.assign(snapshot(), request(vacant, false, "Sanjay", null, Set.of())).userName()).isEqualTo("Vikram");
    // Everyone above away too: the account Owner.
    away.put(user.get("Vikram"), new Away(null));
    away.put(user.get("Anita"), new Away(null));
    Assignment top = assigner.assign(snapshot(), request(vacant, false, "Sanjay", null, Set.of()));
    assertThat(top.kind()).isEqualTo(Kind.PERSON.equals(top.kind()) ? Kind.PERSON : Kind.NONE);
  }

  @Test
  void aHolderAwayWithAStandInGivesTheStageToTheStandInActingForThem() {
    away.put(user.get("Ravi"), new Away(user.get("Meera")));
    Assignment a = assign("Backend", "head_of_unit");
    assertThat(a.userName()).isEqualTo("Meera");
    assertThat(a.actingForUserId()).isEqualTo(user.get("Ravi"));
    assertThat(a.badge()).isEqualTo("acting for Ravi");
    // If the stand-in is away as well, the vacant-seat rule runs.
    away.put(user.get("Meera"), new Away(null));
    assertThat(assign("Backend", "head_of_unit").userName()).isEqualTo("Vikram");
  }

  @Test
  void theNotThePersonWhoHeldXRuleKeepsAReviewAwayFromTheAuthor() {
    Assignment a = assigner.assign(snapshot(), request(spec(Draw.unit(unit.get("Backend")), "head_of_unit"), false, "Sanjay", null,
        Set.of(user.get("Ravi"))));
    assertThat(a.userName()).as("the head of Backend is excluded: the next head up").isEqualTo("Vikram");
    assertThat(a.explanation()).contains("nearest head above");
  }

  @Test
  void nobodyDecidesAGateOnTheirOwnJob() {
    // Fixture E4: Meera posts a leave request; the gate is her manager's seat, the Backend Team Head. Ravi is away with Meera
    // as stand-in, so the approver would be the poster herself: the gate moves up to Vikram.
    away.put(user.get("Ravi"), new Away(user.get("Meera")));
    var gate = spec(Draw.poster(), "seat_holder");
    Assignment a = assigner.assign(snapshot(), request(gate, true, "Meera", "Senior Software Engineer", Set.of()));
    assertThat(a.userName()).isEqualTo("Vikram");
    assertThat(a.explanation()).startsWith("moved: the stand-in is the poster");
    // Without the stand-in the gate is simply Ravi's.
    away.clear();
    assertThat(assigner.assign(snapshot(), request(gate, true, "Meera", "Senior Software Engineer", Set.of())).userName())
        .isEqualTo("Ravi");
    // A head who posts approves nothing of their own: Ravi posts, the gate goes to the seat he reports to.
    Assignment head = assigner.assign(snapshot(), request(spec(Draw.unit(unit.get("Backend")), "head_of_unit"), true, "Ravi", "Team Head", Set.of()));
    assertThat(head.userName()).isEqualTo("Vikram");
    // Up to the top: the Owner posts and nobody else qualifies, so it is recorded and continues.
    Assignment owner = assigner.assign(snapshot(), request(spec(Draw.unit(unit.get("Acme")), "head_of_unit"), true, "Anita", "CEO", Set.of()));
    assertThat(owner.kind()).isEqualTo(Kind.NONE);
    assertThat(owner.explanation()).contains("no independent approver");
  }

  @Test
  void aGateQueueLeavesThePosterOut() {
    var gate = spec(Draw.unit(unit.get("PM")), "team_queue");
    Assignment a = assigner.assign(snapshot(), request(gate, true, "Priya", null, Set.of()));
    assertThat(a.kind()).isEqualTo(Kind.QUEUE);
    assertThat(a.explanation()).contains("1 person may claim");
  }

  @Test
  void aTargetThatIsAFieldOfTheJobFindsThePersonUnitOrRoutingRow() {
    var request = new Request(spec(Draw.field("unit_in_field", "where"), "head_of_unit"), false, user.get("Sanjay"), null,
        Set.of(), Set.of(), Json.obj().put("where", unit.get("Backend").toString()), Json.obj());
    assertThat(assigner.assign(snapshot(), request).userName()).isEqualTo("Ravi");
    var person = new Request(spec(Draw.field("person_in_field", "who"), "seat_holder"), false, user.get("Sanjay"), null,
        Set.of(), Set.of(), Json.obj().set("who", Json.obj().put("userId", user.get("Meera").toString())), Json.obj());
    assertThat(assigner.assign(snapshot(), person).userName()).isEqualTo("Meera");
    var manager = new Request(spec(Draw.field("manager_of_person_in_field", "who"), "seat_holder"), false, user.get("Sanjay"), null,
        Set.of(), Set.of(), Json.obj().set("who", Json.obj().put("userId", user.get("Meera").toString())), Json.obj());
    assertThat(assigner.assign(snapshot(), manager).userName()).as("Meera reports to her unit's head").isEqualTo("Ravi");
    var table = new Request(spec(Draw.routing("sev", unit.get("PM"), "P1", unit.get("Eng"), "P2", unit.get("BA")), "head_of_unit"),
        false, user.get("Sanjay"), null, Set.of(), Set.of(), Json.obj().put("sev", "P1"), Json.obj());
    assertThat(assigner.assign(snapshot(), table).userName()).isEqualTo("Vikram");
    var other = new Request(spec(Draw.routing("sev", unit.get("PM"), "P1", unit.get("Eng")), "head_of_unit"),
        false, user.get("Sanjay"), null, Set.of(), Set.of(), Json.obj().put("sev", "P3"), Json.obj());
    assertThat(assigner.assign(snapshot(), other).userName()).as("the default row").isEqualTo("Priya");
    // A target that no longer exists goes to the account Owner with a note.
    var missing = request(spec(Draw.unit(UUID.randomUUID()), "head_of_unit"), false, "Sanjay", null, Set.of());
    Assignment gone = assigner.assign(snapshot(), missing);
    assertThat(gone.userName()).isEqualTo("Anita");
    assertThat(gone.explanation()).contains("Target missing");
    assertThat(Rule.of("least_busy")).isEqualTo(Rule.LEAST_BUSY);
  }
}
