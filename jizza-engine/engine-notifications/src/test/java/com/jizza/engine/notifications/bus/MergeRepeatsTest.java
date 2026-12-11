package com.jizza.engine.notifications.bus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.enums.NotificationKind;
import com.jizza.engine.api.event.InfoRaised;
import com.jizza.engine.api.notification.NotificationContext;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.notifications.config.NotificationProperties;
import com.jizza.engine.persistence.entity.NotificationEntity;
import com.jizza.engine.persistence.repository.NotificationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;

class MergeRepeatsTest {

  private final UUID userId = UUID.randomUUID();
  private final UUID agentId = UUID.randomUUID();
  private final List<NotificationEntity> saved = new ArrayList<>();
  private NotificationRepository repo;
  private ApplicationEventPublisher events;
  private NotificationProperties props;
  private DefaultNotificationBus bus;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    repo = mock(NotificationRepository.class);
    when(repo.save(any())).thenAnswer(inv -> {
      NotificationEntity e = inv.getArgument(0);
      if (e.getId() == null) {
        e.setId(UUID.randomUUID());
        e.setCreatedAt(Instant.now());
        saved.add(e);
      }
      return e;
    });
    when(repo.findOpenOfKindSince(eq(userId), eq(NotificationKind.INFO), any()))
        .thenAnswer(inv -> saved.stream().filter(e -> e.getCreatedAt().isAfter(inv.getArgument(2)))
            .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt())).toList());
    events = mock(ApplicationEventPublisher.class);
    props = new NotificationProperties();
    bus = new DefaultNotificationBus(repo, mock(AgentDirectory.class), mock(ObjectProvider.class),
        mock(ObjectProvider.class), mock(ObjectProvider.class), events, mock(AuditLog.class), props);
  }

  @Test
  void theSameNoteAgainJoinsTheFirstWithACount() {
    var first = bus.raise(NotificationKind.INFO, agentId, NotificationContext.info(userId,
        "Proposal X: 2 new comments"));
    var again = bus.raise(NotificationKind.INFO, agentId, NotificationContext.info(userId,
        "Proposal X: 5 new comments"));
    var third = bus.raise(NotificationKind.INFO, agentId, NotificationContext.info(userId,
        "Proposal X: 6 new comments"));

    assertThat(saved).hasSize(1);
    assertThat(third.id()).isEqualTo(first.id()).isEqualTo(again.id());
    assertThat(third.body()).isEqualTo("Proposal X: 6 new comments");
    assertThat(third.context().path("repeats").asInt()).isEqualTo(3);
    assertThat(third.context().path("firstAt").asText()).isNotBlank();
    // Only the first reached the phone.
    verify(events, org.mockito.Mockito.times(1)).publishEvent(any(InfoRaised.class));
  }

  @Test
  void aNamedSubjectMergesDifferentWording() {
    bus.raise(NotificationKind.INFO, agentId, new NotificationContext(userId, "Client replied",
        Json.obj().put("subject", "Proposal X"), null, null, null, null));
    bus.raise(NotificationKind.INFO, agentId, new NotificationContext(userId, "Revised dates sent",
        Json.obj().put("subject", "Proposal X"), null, null, null, null));
    assertThat(saved).hasSize(1);
    assertThat(saved.get(0).getContext().path("repeats").asInt()).isEqualTo(2);
  }

  @Test
  void differentNotesQuestionsAndHandOffsStayApart() {
    bus.raise(NotificationKind.INFO, agentId, NotificationContext.info(userId, "Proposal X updated"));
    bus.raise(NotificationKind.INFO, agentId, NotificationContext.info(userId, "Invoice 7 paid"));
    bus.raise(NotificationKind.INFO, UUID.randomUUID(), NotificationContext.info(userId, "Proposal X updated"));
    var handOff = new NotificationContext(userId, "Send this email yourself",
        Json.obj().put("handOff", true).put("tool", "send_email"), null, null, null, null);
    bus.raise(NotificationKind.INFO, agentId, handOff);
    bus.raise(NotificationKind.INFO, agentId, handOff);
    bus.raise(NotificationKind.PERMISSION_REQUEST, agentId, NotificationContext.info(userId, "May I?"));
    bus.raise(NotificationKind.PERMISSION_REQUEST, agentId, NotificationContext.info(userId, "May I?"));
    assertThat(saved).hasSize(7);
  }

  @Test
  void anOldNoteOrMergingSwitchedOffStartsAfresh() {
    bus.raise(NotificationKind.INFO, agentId, NotificationContext.info(userId, "Daily check done"));
    saved.get(0).setCreatedAt(Instant.now().minus(Duration.ofHours(7)));
    bus.raise(NotificationKind.INFO, agentId, NotificationContext.info(userId, "Daily check done"));
    props.setMergeRepeatsWithin(Duration.ZERO);
    bus.raise(NotificationKind.INFO, agentId, NotificationContext.info(userId, "Daily check done"));
    assertThat(saved).hasSize(3);
    verify(repo, never()).delete(any());
  }
}
