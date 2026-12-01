package com.jizza.platform.usecase.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jizza.engine.api.error.ValidationException;
import com.jizza.platform.usecase.organization.OrgImportPlanner.Plan;
import com.jizza.platform.usecase.organization.OrgImportPlanner.PositionRef;
import com.jizza.platform.usecase.organization.OrgImportPlanner.SeatRef;
import com.jizza.platform.usecase.organization.OrgImportPlanner.Snapshot;
import com.jizza.platform.usecase.organization.OrgImportPlanner.UnitRef;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The import file's parser and matcher (spec 5.12): row errors, the row cap and a second import changing nothing. */
class OrgImportPlannerTest {

  private static final String HEADER = "unit_path,unit_kind,seat_title,position,reports_to_email,holder_name,holder_email\n";
  private final UUID rootId = UUID.randomUUID();
  private final UUID memberPos = UUID.randomUUID();
  private final UUID leadPos = UUID.randomUUID();

  private Snapshot empty() {
    return new Snapshot(List.of(new UnitRef(rootId, null, "Acme", true)), List.of(),
        List.of(new PositionRef(memberPos, "Member"), new PositionRef(leadPos, "Team lead")));
  }

  /** What the account holds after the plan is applied, as a store would. */
  private Snapshot applied(Snapshot before, Plan plan) {
    List<UnitRef> units = new ArrayList<>(before.units());
    java.util.Map<String, UUID> ids = new java.util.HashMap<>();
    for (UnitRef u : before.units()) if (!u.root()) ids.put(u.name().toLowerCase(), u.id());
    for (var nu : plan.units()) {
      UUID id = UUID.randomUUID();
      UUID parent = nu.parentKey() == null ? rootId : ids.get(nu.parentKey().substring(nu.parentKey().lastIndexOf('/') + 1));
      units.add(new UnitRef(id, parent, nu.name(), false));
      ids.put(nu.key().substring(nu.key().lastIndexOf('/') + 1), id);
    }
    List<SeatRef> seats = new ArrayList<>(before.seats());
    for (var s : plan.seats()) {
      seats.add(new SeatRef(UUID.randomUUID(), ids.get(s.unitKey().substring(s.unitKey().lastIndexOf('/') + 1)), s.title(), true,
          s.holderName().isEmpty() ? null : s.holderName(), s.holderEmail().isEmpty() ? null : s.holderEmail(), null));
    }
    return new Snapshot(units, seats, before.positions());
  }

  private static String file(int rows) {
    StringBuilder sb = new StringBuilder(HEADER);
    for (int i = 0; i < rows; i++) {
      sb.append("Engineering / Team ").append(i % 10).append(",team,Developer ").append(i)
          .append(",Member,,Person ").append(i).append(",p").append(i).append("@acme.test\n");
    }
    return sb.toString();
  }

  @Test
  void aTwoHundredRowFileCreatesWhatIsMissingAndASecondRunChangesNothing() {
    var parsed = OrgImportPlanner.parse(file(200), 1000);
    assertThat(parsed.rows()).hasSize(200);
    Plan first = OrgImportPlanner.plan(parsed, empty());
    assertThat(first.errors()).isEmpty();
    assertThat(first.seats()).hasSize(200);
    assertThat(first.units()).hasSize(11); // Engineering and ten teams
    assertThat(first.fills()).isEmpty();

    Plan second = OrgImportPlanner.plan(OrgImportPlanner.parse(file(200), 1000), applied(empty(), first));
    assertThat(second.units()).isEmpty();
    assertThat(second.seats()).isEmpty();
    assertThat(second.fills()).isEmpty();
    assertThat(second.unchanged()).isEqualTo(200);
  }

  @Test
  void moreRowsThanTheLimitIsRefusedWholeAndTheLimitItselfPasses() {
    assertThat(OrgImportPlanner.parse(file(1000), 1000).rows()).hasSize(1000);
    assertThatThrownBy(() -> OrgImportPlanner.parse(file(1001), 1000))
        .isInstanceOf(ValidationException.class).hasMessageContaining("1000");
  }

  @Test
  void badRowsAreReportedWithTheirLineAndTheGoodOnesStillCount() {
    String csv = HEADER
        + "Engineering,team,Developer,Member,,Asha,asha@acme.test\n"
        + ",team,No unit,Member,,,\n"
        + "Engineering,team,Bad mail,Member,,Ben,not-an-email\n"
        + "Engineering,team,No position,Wizard,,,\n"
        + "Engineering,team,Dup,Member,,Cy,asha@acme.test\n"
        + "Engineering,castle,Odd kind,Member,,,\n";
    Plan plan = OrgImportPlanner.plan(OrgImportPlanner.parse(csv, 1000), empty());
    assertThat(plan.seats()).hasSize(1);
    assertThat(plan.errors()).extracting(OrgImportPlanner.RowError::line).containsExactlyInAnyOrder(3, 4, 5, 6, 7);
  }

  @Test
  void quotedValuesMayHoldCommasAndQuotesAndTheCompanyNameMayLeadAPath() {
    String csv = HEADER + "\"Acme > Sales, EMEA\",,\"Head \"\"of\"\" sales\",Team lead,,,\n";
    Plan plan = OrgImportPlanner.plan(OrgImportPlanner.parse(csv, 1000), empty());
    assertThat(plan.errors()).isEmpty();
    assertThat(plan.units()).extracting(OrgImportPlanner.NewUnit::name).containsExactly("Sales, EMEA");
    assertThat(plan.seats().get(0).title()).isEqualTo("Head \"of\" sales");
  }

  @Test
  void aMissingRequiredColumnOrAnEmptyFileIsRefused() {
    assertThatThrownBy(() -> OrgImportPlanner.parse("unit_path,position\nA,B\n", 1000)).isInstanceOf(ValidationException.class);
    assertThatThrownBy(() -> OrgImportPlanner.parse("  ", 1000)).isInstanceOf(ValidationException.class);
  }

  @Test
  void aPlannedNameIsFilledIntoAnEmptyExistingSeatButNeverOverwritten() {
    UUID eng = UUID.randomUUID();
    UUID seat = UUID.randomUUID();
    UUID taken = UUID.randomUUID();
    Snapshot now = new Snapshot(
        List.of(new UnitRef(rootId, null, "Acme", true), new UnitRef(eng, rootId, "Engineering", false)),
        List.of(new SeatRef(seat, eng, "Developer", true, null, null, null),
            new SeatRef(taken, eng, "Tester", true, "Old", "old@acme.test", null)),
        List.of(new PositionRef(memberPos, "Member")));
    String csv = HEADER + "Engineering,,Developer,Member,,Asha,asha@acme.test\nEngineering,,Tester,Member,,New,new@acme.test\n";
    Plan plan = OrgImportPlanner.plan(OrgImportPlanner.parse(csv, 1000), now);
    assertThat(plan.fills()).hasSize(1);
    assertThat(plan.fills().get(0).seatId()).isEqualTo(seat);
    assertThat(plan.unchanged()).isEqualTo(1);
    assertThat(plan.seats()).isEmpty();
  }

  @Test
  void aSeatReportingToALaterOrUnknownEmailIsNotedAndNotFailed() {
    String csv = HEADER
        + "Engineering,,Dev,Member,boss@acme.test,Asha,asha@acme.test\n"
        + "Engineering,,Boss,Team lead,,Bo,boss@acme.test\n";
    Plan plan = OrgImportPlanner.plan(OrgImportPlanner.parse(csv, 1000), empty());
    assertThat(plan.errors()).isEmpty();
    assertThat(plan.notes()).hasSize(1);
    assertThat(plan.notes().get(0).line()).isEqualTo(2);
  }
}
