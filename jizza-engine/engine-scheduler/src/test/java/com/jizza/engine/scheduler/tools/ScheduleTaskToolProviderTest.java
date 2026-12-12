package com.jizza.engine.scheduler.tools;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.scheduler.ScheduledRun;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.util.Json;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ScheduleTaskToolProviderTest {

  private final UUID agent = UUID.randomUUID();

  @Test
  void aScheduledRunCannotScheduleMoreWork() {
    var tools = new ScheduleTaskToolProvider(null, null);
    assertThat(tools.toolsFor(agent)).hasSize(1);
    assertThat(ScheduledRun.during(UUID.randomUUID(), () -> tools.toolsFor(agent))).isEmpty();
    var refused = ScheduledRun.during(UUID.randomUUID(), () -> tools.invoke(agent,
        new ToolCall("1", ScheduleTaskToolProvider.SCHEDULE_TASK, Json.obj().put("title", "again"))));
    assertThat(refused.ok()).isFalse();
    assertThat(refused.error()).contains("cannot schedule more tasks");
    assertThat(ScheduledRun.active()).isFalse();
  }

  @Test
  void thePersonCanAllowIt() {
    var tools = new ScheduleTaskToolProvider(null, null);
    tools.setAllowInRuns(true);
    assertThat(ScheduledRun.during(UUID.randomUUID(), () -> tools.toolsFor(agent))).hasSize(1);
  }

  @Test
  void specialistsStartedFromTheRunInheritIt() throws Exception {
    var tools = new ScheduleTaskToolProvider(null, null);
    int seen = ScheduledRun.during(UUID.randomUUID(), () -> {
      try (var exec = java.util.concurrent.Executors.newThreadPerTaskExecutor(Thread.ofVirtual().factory())) {
        return exec.submit(() -> tools.toolsFor(agent).size()).get();
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
    });
    assertThat(seen).isZero();
  }
}
