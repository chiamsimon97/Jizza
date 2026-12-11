package com.jizza.engine.api.notification;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * G33 and G26: the morning brief and check-ins. A brief collects the notes saved for it into one
 * note at the person's time. A check-in looks over what is waiting during their hours and speaks
 * up only when something needs them. A check-in only ever tells the person something: it never
 * starts a workflow or runs a tool.
 */
public interface Proactive {

  record Settings(boolean briefEnabled, LocalTime briefAt, boolean routineToBrief,
                  boolean checkInsEnabled, int checkInEveryMinutes, LocalTime checkInFrom,
                  LocalTime checkInUntil, double checkInMonthlyLimit, String timeZone,
                  LocalDate lastBriefOn, Instant lastCheckInAt, double checkInSpentThisMonth,
                  int heldForBrief) {}

  /** Null fields keep what is there. Times as HH:mm. */
  record Change(Boolean briefEnabled, String briefAt, Boolean routineToBrief,
                Boolean checkInsEnabled, Integer checkInEveryMinutes, String checkInFrom,
                String checkInUntil, Double checkInMonthlyLimit, String timeZone) {}

  /** What one check-in decided, and why. */
  record CheckIn(boolean ran, boolean spoke, String level, String message, String why,
                 List<String> looked) {}

  Settings settings(UUID userId);

  Settings update(UUID userId, Change change);

  /** Sends the brief now, whatever the time. Null when there was nothing to put in it. */
  UUID sendBrief(UUID userId);

  /** Runs a check-in now, outside the person's hours too. */
  CheckIn checkIn(UUID userId);

  /**
   * Whether a note being raised waits for the brief instead of reaching the person now: low
   * priority notes, and routine ones when the person chose that, while the brief is on.
   */
  boolean holdsForBrief(UUID userId, boolean lowPriority, boolean routine);
}
