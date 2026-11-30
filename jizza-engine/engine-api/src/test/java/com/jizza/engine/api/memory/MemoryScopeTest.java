package com.jizza.engine.api.memory;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.enums.DataClassification;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MemoryScopeTest {

  @Test
  void healthAndFinancialFactsAreHiddenOnlyInAnOrganizationScope() {
    MemoryScope normal = MemoryScope.everyDomain();
    MemoryScope inOrg = normal.withoutSensitive();
    assertThat(normal.sees(List.of(), false, DataClassification.HEALTH)).isTrue();
    assertThat(inOrg.sees(List.of(), false, DataClassification.HEALTH)).isFalse();
    assertThat(inOrg.sees(List.of(), false, DataClassification.FINANCIAL)).isFalse();
    assertThat(inOrg.sees(List.of(), false, DataClassification.NONE)).isTrue();
    assertThat(inOrg.sees(List.of(), false, null)).isTrue();
  }

  @Test
  void theOrganizationScopeNeverLoosensWhatWasAlreadyHidden() {
    MemoryScope inOrg = MemoryScope.sharedOnly().withoutSensitive();
    assertThat(inOrg.sees(List.of("work"), false, DataClassification.NONE)).isFalse();
    assertThat(inOrg.sees(List.of(), true, DataClassification.NONE)).isFalse();
  }

  @Test
  void aScopeOpensAndClosesAndTagsParseBack() {
    UUID ws = UUID.randomUUID();
    assertThat(OrgContentScope.active()).isFalse();
    try (var handle = OrgContentScope.open(ws)) {
      assertThat(OrgContentScope.active()).isTrue();
      assertThat(OrgContentScope.current().orElseThrow().workspaceId()).isEqualTo(ws);
    }
    assertThat(OrgContentScope.active()).isFalse();
    assertThat(OrgContentScope.accountOf(OrgContentScope.SOURCE_PREFIX + ws + ";job:1")).contains(ws);
    assertThat(OrgContentScope.accountOf("chat:1")).isEmpty();
    assertThat(OrgContentScope.accountOf(null)).isEmpty();
  }
}
