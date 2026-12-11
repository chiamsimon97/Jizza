package com.jizza.platform.usecase.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.dto.WebhookSubscriptionDto;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.webhook.WebhookRegistry;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Subscribing and unsubscribing: ownership is checked, both actions are audited. */
class WebhookUseCaseTest {

  private final UUID userId = UUID.randomUUID();
  private final UUID subscriptionId = UUID.randomUUID();
  private WebhookRegistry webhooks;
  private AuditLog audit;
  private WebhookUseCase useCase;

  private WebhookSubscriptionDto dto() {
    return new WebhookSubscriptionDto(subscriptionId, userId, null, null, "token-abc", true);
  }

  @BeforeEach
  void setUp() {
    webhooks = mock(WebhookRegistry.class);
    when(webhooks.find(subscriptionId)).thenReturn(Optional.of(dto()));
    when(webhooks.subscribe(any(), any(), any(), any())).thenReturn(dto());
    audit = mock(AuditLog.class);
    workflows = mock(com.jizza.engine.api.workflow.WorkflowRegistry.class);
    connections = mock(com.jizza.engine.api.connector.ConnectionStore.class);
    directory = mock(com.jizza.engine.api.workspace.WorkspaceDirectory.class);
    useCase = new WebhookUseCase(webhooks, audit, workflows, connections, directory);
  }

  private com.jizza.engine.api.workflow.WorkflowRegistry workflows;
  private com.jizza.engine.api.connector.ConnectionStore connections;
  private com.jizza.engine.api.workspace.WorkspaceDirectory directory;

  private com.jizza.engine.api.dto.WorkflowDto workflowOf(UUID id, UUID owner) {
    var w = mock(com.jizza.engine.api.dto.WorkflowDto.class);
    when(w.id()).thenReturn(id);
    when(w.userId()).thenReturn(owner);
    when(workflows.find(id)).thenReturn(Optional.of(w));
    return w;
  }

  @Test
  void someoneElsesWorkflowCannotBeGivenAnEndpoint() {
    UUID theirs = UUID.randomUUID();
    workflowOf(theirs, UUID.randomUUID());

    assertThatThrownBy(() -> useCase.subscribe(userId, null, theirs, null))
        .isInstanceOf(NotFoundException.class);
    verify(webhooks, never()).subscribe(any(), any(), any(), any());
  }

  @Test
  void ownWorkflowGetsAnEndpointAndTheCallerCannotPickTheVersion() {
    UUID mine = UUID.randomUUID();
    workflowOf(mine, userId);

    useCase.subscribe(userId, null, mine,
        com.jizza.engine.api.util.Json.obj().put("type", "hmac_sha256").put("version", 1));

    verify(webhooks).subscribe(eq(userId), eq(null), eq(mine),
        org.mockito.ArgumentMatchers.argThat(c -> c != null && !c.has("version") && c.has("type")));
  }

  @Test
  void aConnectionInAnotherAccountCannotBeUsed() {
    UUID connection = UUID.randomUUID();
    var dto = mock(com.jizza.engine.api.dto.ConnectionDto.class);
    when(dto.userId()).thenReturn(UUID.randomUUID());
    when(dto.workspaceId()).thenReturn(UUID.randomUUID());
    when(connections.find(connection)).thenReturn(Optional.of(dto));
    when(directory.membership(any(), any())).thenReturn(Optional.empty());

    assertThatThrownBy(() -> useCase.subscribe(userId, connection, null, null))
        .isInstanceOf(NotFoundException.class);
  }

  @Test
  void subscribingDelegatesAndAudits() {
    useCase.subscribe(userId, null, null, null);

    verify(webhooks).subscribe(userId, null, null, null);
    verify(audit).record(eq(userId), any(), any(), eq("webhook.subscribed"), any(), any());
  }

  @Test
  void unsubscribingChecksOwnershipDelegatesAndAudits() {
    useCase.unsubscribe(userId, subscriptionId);

    verify(webhooks).unsubscribe(subscriptionId);
    verify(audit).record(eq(userId), any(), any(), eq("webhook.unsubscribed"), any(), any());
  }

  @Test
  void anotherUsersEndpointCannotBeUnsubscribed() {
    UUID somebodyElse = UUID.randomUUID();

    assertThatThrownBy(() -> useCase.unsubscribe(somebodyElse, subscriptionId))
        .isInstanceOf(NotFoundException.class);

    verify(webhooks, never()).unsubscribe(any());
  }
}
