package com.jizza.engine.api.memory;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * G7: one short diary entry per day, written each night from the day's chats, runs and answers.
 * The person can edit or delete an entry; an edited one is never rewritten.
 */
public interface DayNotes {

  record DayNote(UUID id, LocalDate day, String text, boolean edited, Instant updatedAt) {}

  /** Newest first. */
  List<DayNote> list(UUID userId, int limit);

  DayNote edit(UUID userId, UUID id, String text);

  void delete(UUID userId, UUID id);

  /**
   * Writes (or rewrites, unless edited) the entry for one day in the person's time zone. Null
   * when nothing happened that day.
   */
  DayNote write(UUID userId, LocalDate day);
}
