package com.jizza.engine.api.activity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * G45: what went wrong lately, in one place. Read-only: four short lists, newest or most frequent
 * first, each with a count and a link to where it can be looked into or fixed.
 */
public interface HealthReport {

  /** One thing that went wrong, as many times as it did since the report's start. */
  record Problem(String title, String detail, int times, Instant lastAt, String link) {}

  /** One kind of trouble: how many in all, and the top few. */
  record Section(int total, List<Problem> items) {}

  record Report(Instant since, Section runs, Section tools, Section schedules, Section waiting,
                int total) {
    public static Report of(Instant since, Section runs, Section tools, Section schedules,
                            Section waiting) {
      return new Report(since, runs, tools, schedules, waiting,
          runs.total() + tools.total() + schedules.total() + waiting.total());
    }
  }

  Report report(UUID userId, Instant since);
}
