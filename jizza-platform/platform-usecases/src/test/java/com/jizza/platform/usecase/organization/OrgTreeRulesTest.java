package com.jizza.platform.usecase.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.organization.OrgRecords.UnitKind;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** The tree and seat rules, on the Acme Soft tree of spec section 10. */
class OrgTreeRulesTest {

  private final AcmeSoft acme = new AcmeSoft();

  @Test
  void acmeHasElevenUnitsOneRootAndEveryPathStartsAtTheRoot() {
    assertThat(acme.allUnits()).hasSize(11);
    assertThat(acme.allUnits().stream().filter(u -> u.parentId() == null)).hasSize(1);
    String root = acme.u("Acme Soft").path();
    assertThat(acme.allUnits()).allSatisfy(u -> assertThat(OrgTreeRules.inSubtree(u.path(), root)).isTrue());
    assertThat(acme.u("Backend squad").path())
        .startsWith(acme.u("Engineering").path()).endsWith(acme.u("Backend squad").id() + "/");
  }

  @Test
  void aSubtreeIsAUnitAndEveryUnitBelowIt() {
    String engineering = acme.u("Engineering").path();
    var below = acme.allUnits().stream()
        .filter(u -> OrgTreeRules.inSubtree(u.path(), engineering)).map(u -> u.name()).collect(Collectors.toSet());
    assertThat(below).containsExactlyInAnyOrder("Engineering", "Backend squad", "Frontend squad", "QA team");
    // A name that merely starts with the same characters is not in the subtree: ids end in a slash.
    assertThat(OrgTreeRules.inSubtree("/a/bc/", "/a/b/")).isFalse();
  }

  @Test
  void movingAUnitUnderItsOwnDescendantOrItselfIsRefused() {
    assertThatThrownBy(() -> OrgTreeRules.checkMove(acme.u("Engineering"), acme.u("QA team")))
        .isInstanceOf(ValidationException.class).hasMessageContaining("below");
    assertThatThrownBy(() -> OrgTreeRules.checkMove(acme.u("Engineering"), acme.u("Engineering")))
        .isInstanceOf(ValidationException.class);
    assertThatThrownBy(() -> OrgTreeRules.checkMove(acme.u("Acme Soft"), acme.u("HR")))
        .isInstanceOf(ValidationException.class).hasMessageContaining("top");
    OrgTreeRules.checkMove(acme.u("QA team"), acme.u("Delivery"));
  }

  @Test
  void movingBringsTheWholeSubtreeAlong() {
    String old = acme.u("Engineering").path();
    String moved = OrgTreeRules.pathOf(acme.u("Delivery").path(), acme.u("Engineering").id());
    String rebased = OrgTreeRules.rebase(acme.u("QA team").path(), old, moved);
    assertThat(rebased).isEqualTo(moved + acme.u("QA team").id() + "/");
    assertThat(OrgTreeRules.inSubtree(rebased, acme.u("Delivery").path())).isTrue();
  }

  @Test
  void onlyTheRootIsACompanyOrAHousehold() {
    OrgTreeRules.checkKind(UnitKind.COMPANY, true);
    OrgTreeRules.checkKind(UnitKind.SQUAD, false);
    assertThatThrownBy(() -> OrgTreeRules.checkKind(UnitKind.COMPANY, false))
        .isInstanceOf(ValidationException.class);
    assertThatThrownBy(() -> OrgTreeRules.checkKind(UnitKind.TEAM, true))
        .isInstanceOf(ValidationException.class);
  }

  @Test
  void aHeadSeatIsASeatOfTheUnitOrOfAUnitBelow() {
    // Engineering's head may sit in the Backend squad (a unit below it), never in HR.
    OrgTreeRules.checkHeadSeat(acme.u("Engineering"), acme.s("Backend squad", "Team Head"),
        acme.u("Backend squad"));
    OrgTreeRules.checkHeadSeat(acme.u("Engineering"), acme.s("Engineering", "Engineering Head"),
        acme.u("Engineering"));
    assertThatThrownBy(() -> OrgTreeRules.checkHeadSeat(acme.u("Engineering"),
        acme.s("HR", "HR Head"), acme.u("HR"))).isInstanceOf(ValidationException.class);
  }

  @Test
  void aUnitWithSeatsOrChildrenIsArchivedNeverDeleted() {
    assertThatThrownBy(() -> OrgTreeRules.checkArchiveUnit(acme.u("Engineering"), 3, 1))
        .isInstanceOf(ConflictException.class).hasMessageContaining("3 units");
    assertThatThrownBy(() -> OrgTreeRules.checkArchiveUnit(acme.u("HR"), 0, 1))
        .isInstanceOf(ConflictException.class).hasMessageContaining("seat");
    assertThatThrownBy(() -> OrgTreeRules.checkArchiveUnit(acme.u("Acme Soft"), 0, 0))
        .isInstanceOf(ConflictException.class).hasMessageContaining("top");
    OrgTreeRules.checkArchiveUnit(acme.u("Delivery"), 0, 0);
  }

  @Test
  void aSeatReportsToItsUnitHeadAndAHeadReportsUpTheTree() {
    var units = acme.units.values().stream()
        .collect(Collectors.toMap(u -> u.id(), u -> u));
    assertThat(OrgTreeRules.defaultReportsTo(acme.s("Backend squad", "Software Engineer"), units))
        .isEqualTo(acme.s("Backend squad", "Team Head").id());
    // A head reports to the parent unit's head: the Backend Team Head to the Engineering Head.
    assertThat(OrgTreeRules.defaultReportsTo(acme.s("Backend squad", "Team Head"), units))
        .isEqualTo(acme.s("Engineering", "Engineering Head").id());
    // The CEO reports to nobody.
    assertThat(OrgTreeRules.defaultReportsTo(acme.s("Acme Soft", "CEO"), units)).isNull();
  }

  @Test
  void vacantSeatsAreThoseWithNoHolderAndAPlannedHolderIsNotAHolder() {
    var qa = acme.s("QA team", "QA Engineer");
    assertThat(qa.vacant()).isTrue();
    assertThat(qa.plannedHolderName()).isEqualTo("Kavya");
    assertThat(qa.holderName()).isNull();
    assertThat(acme.seats.values().stream().filter(s -> s.vacant())).hasSize(1);
  }

  @Test
  void whoseSeatsEmptyWhenAPersonLeaves() {
    var meera = acme.s("Backend squad", "Senior Software Engineer");
    var seats = OrgTreeRules.heldBy(acme.seats.values(), meera.holderUserId());
    assertThat(seats).containsExactly(meera);
    assertThat(OrgTreeRules.heldBy(acme.seats.values(), UUID.randomUUID())).isEmpty();
  }

  @Test
  void namesAreTrimmedRequiredAndBounded() {
    assertThat(OrgTreeRules.cleanName("  Support  ", "Name")).isEqualTo("Support");
    assertThatThrownBy(() -> OrgTreeRules.cleanName("   ", "Name")).isInstanceOf(ValidationException.class);
    assertThatThrownBy(() -> OrgTreeRules.cleanName(null, "Name")).isInstanceOf(ValidationException.class);
    assertThatThrownBy(() -> OrgTreeRules.cleanName("x".repeat(101), "Name"))
        .isInstanceOf(ValidationException.class);
  }

  @Test
  void aHandOverNeedsANoteAndADifferentPerson() {
    var meera = acme.s("Backend squad", "Senior Software Engineer");
    UUID sneha = UUID.randomUUID();
    OrgTreeRules.checkHandOver(meera, sneha, "Checkout flag work is half done");
    assertThatThrownBy(() -> OrgTreeRules.checkHandOver(meera, sneha, " "))
        .isInstanceOf(ValidationException.class).hasMessageContaining("note");
    assertThatThrownBy(() -> OrgTreeRules.checkHandOver(meera, meera.holderUserId(), "same"))
        .isInstanceOf(ValidationException.class);
    assertThatThrownBy(() -> OrgTreeRules.checkHandOver(acme.s("QA team", "QA Engineer"), sneha, "note"))
        .isInstanceOf(ValidationException.class).hasMessageContaining("vacant");
  }
}
