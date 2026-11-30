package com.jizza.engine.memory.learning;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.memory.OrgContentScope;
import com.jizza.engine.api.memory.OrgMemoryRules;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

class OrgLearningTest {

  private final UUID user = UUID.randomUUID();
  private final UUID ws = UUID.randomUUID();

  private static OrgLearning learning(OrgMemoryRules rules) {
    var factory = new StaticListableBeanFactory();
    if (rules != null) factory.addBean("rules", rules);
    return new OrgLearning(factory.getBeanProvider(OrgMemoryRules.class));
  }

  private static OrgMemoryRules rules(boolean mayRemember) {
    return new OrgMemoryRules() {
      @Override public boolean mayRemember(UUID userId, UUID workspaceId) { return mayRemember; }
      @Override public String accountName(UUID workspaceId) { return "Acme"; }
    };
  }

  @Test
  void anOrdinaryRunIsAlwaysLearnedFromAndNotTagged() {
    assertThat(learning(null).mayLearn(user)).isTrue();
    assertThat(OrgLearning.tag("chat:1")).isEqualTo("chat:1");
  }

  @Test
  void aRunOnOrganizationContentIsLearnedFromOnlyWhenTheAccountAllowsIt() {
    try (var scope = OrgContentScope.open(ws)) {
      assertThat(learning(rules(false)).mayLearn(user)).isFalse();
      assertThat(learning(null).mayLearn(user)).isFalse();
      assertThat(learning(rules(true)).mayLearn(user)).isTrue();
    }
  }

  @Test
  void whatIsLearnedThereIsTaggedWithTheAccountAndReadsBack() {
    try (var scope = OrgContentScope.open(ws)) {
      String tagged = OrgLearning.tag("job:7");
      assertThat(tagged).isEqualTo("org:" + ws + ";job:7");
      assertThat(OrgLearning.accountOf(tagged)).contains(ws);
    }
  }
}
