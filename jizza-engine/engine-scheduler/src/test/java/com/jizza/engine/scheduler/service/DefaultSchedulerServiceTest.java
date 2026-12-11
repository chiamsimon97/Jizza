package com.jizza.engine.scheduler.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.enums.ScheduleType;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.scheduler.TaskSpec;
import com.jizza.engine.persistence.entity.ScheduledTaskEntity;
import com.jizza.engine.persistence.repository.ScheduledTaskRepository;
import com.jizza.engine.scheduler.config.SchedulerProperties;
import com.jizza.engine.scheduler.recurrence.RecurrenceCalculator;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DefaultSchedulerServiceTest {

  private final UUID userId = UUID.randomUUID();
  private final ScheduledTaskRepository tasks = mock(ScheduledTaskRepository.class);
  private final SchedulerProperties props = new SchedulerProperties();
  private DefaultSchedulerService service;

  @BeforeEach
  void setUp() {
    when(tasks.save(any())).thenAnswer(inv -> {
      ScheduledTaskEntity t = inv.getArgument(0);
      if (t.getId() == null) t.setId(UUID.randomUUID());
      return t;
    });
    service = new DefaultSchedulerService(tasks, new RecurrenceCalculator(),
        mock(AgentDirectory.class), mock(AuditLog.class), props);
  }

  private TaskSpec everyMorning() {
    return TaskSpec.recurring(userId, null, "Check mail", null, "0 0 9 * * *", "UTC", false);
  }

  @Test
  void aPersonCannotKeepMoreRecurringTasksThanTheCap() {
    props.setMaxActiveRecurringPerUser(3);
    when(tasks.countByUserIdAndScheduleTypeAndStatusIn(eq(userId), eq(ScheduleType.RECURRING),
        anyCollection())).thenReturn(3L);

    assertThatThrownBy(() -> service.schedule(everyMorning()))
        .isInstanceOf(ValidationException.class).hasMessageContaining("recurring tasks");
  }

  @Test
  void belowTheCapARecurringTaskIsScheduled() {
    when(tasks.countByUserIdAndScheduleTypeAndStatusIn(eq(userId), eq(ScheduleType.RECURRING),
        anyCollection())).thenReturn(2L);

    assertThat(service.schedule(everyMorning()).title()).isEqualTo("Check mail");
  }

  @Test
  void aPerSecondScheduleIsRefused() {
    assertThatThrownBy(() -> service.schedule(TaskSpec.recurring(userId, null, "Spin", null,
        "* * * * * *", "UTC", false)))
        .isInstanceOf(ValidationException.class).hasMessageContaining("more often");
  }
}
