package com.jizza.engine.api.background;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * G18: "work on this in the background". A big ask split into parts that Jizza works through one
 * at a time while the person is away, shown as a checklist under Tasks. Jizza asks before starting
 * one; it stops at its time limit or spend limit, and picks up by itself after a restart.
 */
public interface BackgroundTasks {

  /** {@code state} is pending, running, done or failed. */
  record Step(String title, String state, String result, Instant startedAt, Instant finishedAt) {}

  record Task(UUID id, String title, String ask, String status, List<Step> steps, int maxMinutes,
              double spendLimit, double spent, double workedMinutes, UUID conversationId,
              UUID askedIn, UUID notificationId, String lastError, Instant startedAt,
              Instant finishedAt, Instant createdAt) {}

  List<Task> list(UUID userId);

  Task get(UUID userId, UUID taskId);

  /**
   * Proposes a task for the person to approve (Jizza asking first), with an estimate in the
   * approval. Starts at once when {@code startNow}, for a task the person asked for themselves.
   */
  Task create(UUID userId, String title, String ask, List<String> parts, Integer maxMinutes,
              Double spendLimit, UUID askedIn, boolean startNow);

  Task pause(UUID userId, UUID taskId);

  Task resume(UUID userId, UUID taskId);

  Task stop(UUID userId, UUID taskId);

  /** The chat a background task works its parts in: work there is already in the background. */
  default boolean worksIn(UUID userId, UUID conversationId) {
    return false;
  }
}
