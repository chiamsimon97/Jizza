package com.jizza.engine.scheduler.run;

import com.jizza.engine.api.enums.ScheduleType;
import com.jizza.engine.api.enums.TaskStatus;
import com.jizza.engine.persistence.entity.ScheduledTaskEntity;
import com.jizza.engine.persistence.repository.ScheduledTaskRepository;
import com.jizza.engine.scheduler.config.SchedulerProperties;
import com.jizza.engine.scheduler.recurrence.RecurrenceCalculator;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Wakes on {@code next_run_at} and runs what is due (R29/R30).
 *
 * <p>Two layers keep a task from double-firing: ShedLock means only one process polls at a time,
 * and {@link TaskRunner#claim} flips the row to {@code running} in its own committed transaction,
 * so even a lock hand-off mid-poll cannot produce two runs.
 *
 * <p>Claimed tasks run on a small pool rather than inside the poll, so one person's slow agent run
 * does not hold up everyone else's schedules. Due tasks are taken in turn across people, and each
 * person has at most a few running at once; whatever does not fit waits for the next poll.
 */
@Component
public class TaskDispatcher {

  private static final Logger log = LoggerFactory.getLogger(TaskDispatcher.class);

  private final ScheduledTaskRepository tasks;
  private final TaskRunner runner;
  private final RecurrenceCalculator recurrence;
  private final SchedulerProperties props;

  private final Executor pool;
  private final Semaphore slots;
  private final Map<UUID, AtomicInteger> runningPerUser = new ConcurrentHashMap<>();

  @Autowired
  public TaskDispatcher(ScheduledTaskRepository tasks, TaskRunner runner,
                        RecurrenceCalculator recurrence, SchedulerProperties props) {
    this(tasks, runner, recurrence, props, props.getDispatchThreads() <= 0
        ? Runnable::run   // 0 threads: run each task inside the poll, one after another
        : Executors.newFixedThreadPool(props.getDispatchThreads(), Thread.ofPlatform().daemon()
            .name("jizza-task-", 0).factory()));
  }

  /** For tests: {@code pool} runs the claimed tasks. */
  TaskDispatcher(ScheduledTaskRepository tasks, TaskRunner runner,
                 RecurrenceCalculator recurrence, SchedulerProperties props, Executor pool) {
    this.tasks = tasks;
    this.runner = runner;
    this.recurrence = recurrence;
    this.props = props;
    this.pool = pool;
    this.slots = new Semaphore(props.getDispatchThreads() <= 0 ? Integer.MAX_VALUE : props.getDispatchThreads());
  }

  @Scheduled(fixedDelayString = "${jizza.scheduler.poll-interval:PT20S}")
  // lockAtLeastFor keeps the lock held briefly after each tick, so two nodes with skewed clocks
  // cannot both decide the same tick is theirs.
  @SchedulerLock(name = "jizza-task-dispatch", lockAtMostFor = "PT5M", lockAtLeastFor = "PT5S")
  public void dispatchDue() {
    if (!props.isEnabled()) return;
    int perUser = Math.max(1, props.getMaxRunningPerUser());
    for (ScheduledTaskEntity task : takeTurns(tasks.findDue(TaskStatus.PENDING, Instant.now()))) {
      AtomicInteger running = runningPerUser.computeIfAbsent(task.getUserId(),
          k -> new AtomicInteger());
      if (running.get() >= perUser) continue;      // this person's other tasks go first
      if (!slots.tryAcquire()) return;              // the pool is full; the rest wait a poll
      if (!runner.claim(task.getId())) {
        slots.release();
        continue;
      }
      running.incrementAndGet();
      try {
        pool.execute(() -> runClaimed(task));
      } catch (RuntimeException e) {
        running.decrementAndGet();
        slots.release();
        log.error("Could not hand task {} to the pool", task.getId(), e);
      }
    }
  }

  private void runClaimed(ScheduledTaskEntity task) {
    try {
      runner.run(task.getId());
    } catch (RuntimeException e) {
      log.error("Dispatching task {} failed outright", task.getId(), e);
    } finally {
      runningPerUser.get(task.getUserId()).decrementAndGet();
      slots.release();
    }
  }

  /** Orders due tasks one per person at a time, so a person with many cannot crowd out others. */
  static List<ScheduledTaskEntity> takeTurns(List<ScheduledTaskEntity> due) {
    Map<UUID, Deque<ScheduledTaskEntity>> byUser = new LinkedHashMap<>();
    for (ScheduledTaskEntity t : due) {
      byUser.computeIfAbsent(t.getUserId(), k -> new ArrayDeque<>()).add(t);
    }
    List<ScheduledTaskEntity> out = new ArrayList<>(due.size());
    while (out.size() < due.size()) {
      for (Deque<ScheduledTaskEntity> queue : byUser.values()) {
        if (!queue.isEmpty()) out.add(queue.poll());
      }
    }
    return out;
  }

  /**
   * Boot reconciliation (R30): tasks left {@code running} by a process that died are returned to
   * the queue, and schedules whose window passed while the system was down are settled according to
   * the task's catch-up policy rather than all firing at once.
   */
  @EventListener(ApplicationReadyEvent.class)
  @Transactional
  public void reconcileOnStartup() {
    if (!props.isEnabled()) return;

    List<ScheduledTaskEntity> stuck = tasks.findByStatus(TaskStatus.RUNNING);
    Instant staleBefore = Instant.now().minus(props.getStaleRunAfter());
    for (ScheduledTaskEntity task : stuck) {
      if (task.getLastRunAt() == null || task.getLastRunAt().isBefore(staleBefore)) {
        log.info("Reclaiming task {} left running by a previous process", task.getTitle());
        task.setStatus(TaskStatus.PENDING);
        tasks.save(task);
      }
    }

    Instant now = Instant.now();
    for (ScheduledTaskEntity task : tasks.findByStatus(TaskStatus.PENDING)) {
      Instant due = task.getNextRunAt();
      if (due == null || !due.isBefore(now)) continue;
      if (task.getScheduleType() == ScheduleType.ONE_TIME) continue;  // fires on the next poll

      var settled = recurrence.reconcileMissed(task.getCronOrRrule(), task.getTimezone(),
          task.getCreatedAt(), due, now, task.getCatchUpPolicy(), 0);
      task.setNextRunAt(settled.orElse(null));
      if (task.getNextRunAt() == null) task.setStatus(TaskStatus.DONE);
      tasks.save(task);
      log.info("Reconciled missed runs for '{}' under policy {}; next run {}", task.getTitle(),
          task.getCatchUpPolicy(), task.getNextRunAt());
    }
  }
}
