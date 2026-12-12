package com.jizza.platform.usecase.agent;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.agent.CapabilityRegistry;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.authz.PermissionEvaluator;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.dto.AgentDto;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.orchestrator.AgentStore;
import com.jizza.engine.api.orchestrator.AgentTemplateStore;
import com.jizza.engine.api.orchestrator.AgentTemplateStore.Template;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** JZ-52: taking a template's update has the same checks as installing it. */
class AgentTemplateUpdateAccessTest {

  private final UUID user = UUID.randomUUID();
  private final UUID org = UUID.randomUUID();
  private final UUID agentId = UUID.randomUUID();
  private final UUID templateId = UUID.randomUUID();
  private final AgentTemplateStore templates = mock(AgentTemplateStore.class);
  private final CustomAgentUseCase custom = mock(CustomAgentUseCase.class);
  private final AgentStore store = mock(AgentStore.class);
  private final PermissionEvaluator permissions = mock(PermissionEvaluator.class);
  private final AgentTemplateUseCase useCase = new AgentTemplateUseCase(templates, custom, mock(AgentDirectory.class),
      store, mock(WorkspaceDirectory.class), permissions, null, mock(CapabilityRegistry.class), mock(AuditLog.class));

  private void agentFrom(String status) {
    AgentDto agent = mock(AgentDto.class);
    when(agent.id()).thenReturn(agentId);
    when(agent.name()).thenReturn("Helper");
    when(agent.originTemplateId()).thenReturn(templateId);
    when(custom.owned(user, agentId)).thenReturn(agent);
    when(templates.find(templateId)).thenReturn(Optional.of(new Template(templateId, org, "Helper", null,
        Json.obj(), status, 2, UUID.randomUUID(), Instant.now())));
  }

  @Test
  void aDraftTemplateIsNotTaken() {
    agentFrom("draft");
    when(permissions.isAllowed(user, org, Permissions.AGENT_TEMPLATE_INSTALL)).thenReturn(true);
    assertThatThrownBy(() -> useCase.applyUpdate(user, agentId, () -> true)).isInstanceOf(NotFoundException.class);
    verify(store, never()).updateCustom(any(), any());
  }

  @Test
  void someoneWhoMayNoLongerInstallGetsNothingNew() {
    agentFrom("published");
    when(permissions.isAllowed(user, org, Permissions.AGENT_TEMPLATE_INSTALL)).thenReturn(false);
    assertThatThrownBy(() -> useCase.applyUpdate(user, agentId, () -> true)).isInstanceOf(NotFoundException.class);
    verify(store, never()).updateCustom(any(), any());
  }
}
