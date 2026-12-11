package com.jizza.engine.notifications.bus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.enums.NotificationKind;
import com.jizza.engine.api.enums.NotificationStatus;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.notifications.config.NotificationProperties;
import com.jizza.engine.persistence.entity.NotificationEntity;
import com.jizza.engine.persistence.repository.NotificationRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;

class EmailLinkTest {

  private final UUID agentId = UUID.randomUUID();
  private NotificationRepository repo;
  private AgentDirectory agents;
  private DefaultNotificationBus bus;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    repo = mock(NotificationRepository.class);
    agents = mock(AgentDirectory.class);
    when(agents.nameOf(agentId)).thenReturn("Kai");
    when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));
    bus = new DefaultNotificationBus(repo, agents, mock(ObjectProvider.class),
        mock(ObjectProvider.class), mock(ObjectProvider.class), mock(ApplicationEventPublisher.class),
        mock(AuditLog.class), new NotificationProperties());
  }

  private NotificationEntity item(NotificationKind kind) {
    NotificationEntity e = new NotificationEntity();
    e.setId(UUID.randomUUID());
    e.setUserId(UUID.randomUUID());
    e.setSourceAgentId(agentId);
    e.setKind(kind);
    e.setStatus(NotificationStatus.UNREAD);
    e.setBody("Pay the electricity bill of 2,400?");
    e.setContext(Json.obj().put("secretDetail", "account 1234"));
    e.setCreatedAt(Instant.now());
    when(repo.findById(e.getId())).thenReturn(Optional.of(e));
    return e;
  }

  @Test
  void theLinkKeepsOnlyAHashAndShowsWhoIsWaitingWithoutDetails() {
    NotificationEntity e = item(NotificationKind.PERMISSION_REQUEST);
    String secret = DefaultNotificationBus.issueEmailLink(e);

    assertThat(e.getContext().toString()).doesNotContain(secret);
    assertThat(e.getContext().path("secretDetail").asText()).isEqualTo("account 1234");
    var view = bus.emailLink(e.getId(), secret);
    assertThat(view.from()).isEqualTo("Kai");
    assertThat(view.state()).isEqualTo("waiting");
    assertThat(view.canDecline()).isTrue();
    assertThat(view.toString()).doesNotContain("1234").doesNotContain("electricity");
  }

  @Test
  void aWrongOrMissingSecretFindsNothing() {
    NotificationEntity e = item(NotificationKind.PERMISSION_REQUEST);
    DefaultNotificationBus.issueEmailLink(e);
    assertThatThrownBy(() -> bus.emailLink(e.getId(), "guess")).isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> bus.emailLink(e.getId(), "")).isInstanceOf(NotFoundException.class);
    NotificationEntity never = item(NotificationKind.PERMISSION_REQUEST);
    assertThatThrownBy(() -> bus.emailLink(never.getId(), "x")).isInstanceOf(NotFoundException.class);
  }

  @Test
  void aNewEmailReplacesTheOldLink() {
    NotificationEntity e = item(NotificationKind.PERMISSION_REQUEST);
    String old = DefaultNotificationBus.issueEmailLink(e);
    String fresh = DefaultNotificationBus.issueEmailLink(e);
    assertThatThrownBy(() -> bus.emailLink(e.getId(), old)).isInstanceOf(NotFoundException.class);
    assertThat(bus.emailLink(e.getId(), fresh).state()).isEqualTo("waiting");
  }

  @Test
  void aQuestionThatNeedsAWrittenAnswerCannotBeDeclinedFromTheLink() {
    NotificationEntity e = item(NotificationKind.INSTRUCTION_REQUIRED);
    String secret = DefaultNotificationBus.issueEmailLink(e);
    assertThat(bus.emailLink(e.getId(), secret).canDecline()).isFalse();
    assertThatThrownBy(() -> bus.declineByEmailLink(e.getId(), secret, null))
        .isInstanceOf(ValidationException.class);
  }

  @Test
  void anAnsweredItemIsReportedAsAnswered() {
    NotificationEntity e = item(NotificationKind.PERMISSION_REQUEST);
    String secret = DefaultNotificationBus.issueEmailLink(e);
    e.setStatus(NotificationStatus.DENIED);
    assertThat(bus.declineByEmailLink(e.getId(), secret, "no").state()).isEqualTo("answered");
  }
}
