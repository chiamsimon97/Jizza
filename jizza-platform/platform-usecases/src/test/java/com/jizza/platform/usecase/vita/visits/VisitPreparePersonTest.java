package com.jizza.platform.usecase.vita.visits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.finance.FinanceStore.PersonRow;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.vita.VitaRecords;
import com.jizza.platform.usecase.vita.sharing.VitaScopeResolver.Grant;
import com.jizza.platform.usecase.vita.sharing.VitaScopeResolver.PersonScope;
import com.jizza.platform.usecase.vita.sharing.VitaScopeResolver.VitaScope;
import com.jizza.platform.usecase.vita.sharing.VitaSection;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** JZ-34: the visit page's person block holds profile fields only for whoever may see the profile. */
class VisitPreparePersonTest {

  private final UUID owner = UUID.randomUUID();
  private final UUID helper = UUID.randomUUID();
  private final VitaRecords records = mock(VitaRecords.class);
  private final VitaVisitUseCase visits = new VitaVisitUseCase(records, null, null, null, null, null, null, null, null);
  private final PersonRow amma = new PersonRow(UUID.randomUUID(), owner, "Amma", "parent", "individual",
      LocalDate.of(1950, 3, 1), false, true, "active", 0, null, null);

  private PersonScope as(Map<VitaSection, String> sections) {
    return new PersonScope(new VitaScope(helper, owner, true), amma, new Grant(sections, false));
  }

  @Test
  void aCaregiverWithoutTheProfileSeesTheNameOnly() {
    when(records.list(eq("vita_profile"), eq(owner), anyMap())).thenReturn(List.of(
        (ObjectNode) Json.obj().put("bloodGroup", "O+").put("sexAtBirth", "female").put("heightCm", 150)));

    ObjectNode person = visits.person(as(Map.of(VitaSection.VISITS, "view")), LocalDate.of(2026, 12, 1));

    assertThat(person.path("name").asText()).isEqualTo("Amma");
    assertThat(person.has("dob")).isFalse();
    assertThat(person.has("age")).isFalse();
    assertThat(person.has("bloodGroup")).isFalse();
    assertThat(person.has("sexAtBirth")).isFalse();
    assertThat(person.has("heightCm")).isFalse();
  }

  @Test
  void theProfileSectionStillShowsThem() {
    when(records.list(eq("vita_profile"), eq(owner), any())).thenReturn(List.of(
        (ObjectNode) Json.obj().put("bloodGroup", "O+").put("sexAtBirth", "female").put("heightCm", 150)));

    ObjectNode person = visits.person(as(Map.of(VitaSection.VISITS, "view", VitaSection.PROFILE, "view")),
        LocalDate.of(2026, 12, 1));

    assertThat(person.path("bloodGroup").asText()).isEqualTo("O+");
    assertThat(person.path("dob").asText()).isEqualTo("1950-03-01");
  }
}
