package com.jizza.platform.usecase.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.util.Json;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** With Org Blueprints switched off, no agent is offered or can run its Blueprints tools (JZ-51). */
class BlueprintToolProviderSwitchTest {

  private final AgentDirectory agents = mock(AgentDirectory.class);

  @SuppressWarnings("unchecked")
  private BlueprintToolProvider provider() {
    return new BlueprintToolProvider(agents, mock(com.jizza.engine.api.workspace.WorkspaceDirectory.class),
        mock(com.jizza.engine.api.organization.OrgStore.class), mock(com.jizza.engine.api.blueprint.JobStore.class), mock(JobUseCase.class),
        mock(org.springframework.beans.factory.ObjectProvider.class), mock(OrgUnitNoteUseCase.class),
        mock(JobPostDraftUseCase.class), mock(JobEvidence.class));
  }

  @Test
  void switchedOffItOffersNothingAndRefusesEveryCall() {
    BlueprintToolProvider tools = provider();
    UUID agent = UUID.randomUUID();

    assertThat(tools.toolsFor(agent)).isEmpty();
    assertThat(tools.supports(agent, BlueprintToolProvider.MY_WORK)).isFalse();
    assertThat(tools.invoke(agent, new ToolCall("c1", BlueprintToolProvider.MY_WORK, Json.obj())).ok())
        .isFalse();
    verify(agents, never()).byId(any());
  }

  @Test
  void switchedOnItKnowsItsTools() {
    BlueprintToolProvider tools = provider();
    tools.setEnabled(true);
    assertThat(tools.supports(UUID.randomUUID(), BlueprintToolProvider.MY_WORK)).isTrue();
  }
}
