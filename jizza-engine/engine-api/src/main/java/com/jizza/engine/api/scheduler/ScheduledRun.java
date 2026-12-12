package com.jizza.engine.api.scheduler;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Marks the work running on this thread (and on threads it starts, such as specialists it
 * delegates to) as a scheduled task's run. A scheduled run may not schedule more work unless the
 * person allowed it, so a task cannot keep multiplying itself (an idea from Hermes Agent's cron).
 */
public final class ScheduledRun {

  private static final InheritableThreadLocal<UUID> CURRENT = new InheritableThreadLocal<>();

  private ScheduledRun() {}

  /** Runs {@code work} as the run of scheduled task {@code taskId}. */
  public static <T> T during(UUID taskId, Supplier<T> work) {
    UUID previous = CURRENT.get();
    CURRENT.set(taskId);
    try {
      return work.get();
    } finally {
      if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
    }
  }

  /** The scheduled task whose run this is, if it is one. */
  public static Optional<UUID> current() { return Optional.ofNullable(CURRENT.get()); }

  public static boolean active() { return CURRENT.get() != null; }
}
