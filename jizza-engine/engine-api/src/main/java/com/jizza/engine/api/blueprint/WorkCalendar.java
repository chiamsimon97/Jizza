package com.jizza.engine.api.blueprint;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.Set;

/**
 * An organization's working calendar (spec 2.9): a time zone, the working days, the working hours and
 * the owner's holidays. Jizza ships no holiday; the defaults below apply only when a setting is missing.
 */
public record WorkCalendar(ZoneId zone, Set<DayOfWeek> days, LocalTime open, LocalTime close, Set<LocalDate> holidays) {

  public WorkCalendar {
    days = Set.copyOf(days);
    holidays = Set.copyOf(holidays);
    if (days.isEmpty() || !open.isBefore(close)) throw new IllegalArgumentException("A calendar needs working days and hours.");
  }

  /** From the account's settings JSON: {@code tz}, {@code days} (1 = Monday to 7), {@code start}, {@code end}. */
  public static WorkCalendar of(JsonNode calendar, Set<LocalDate> holidays) {
    ZoneId zone;
    try {
      zone = ZoneId.of(calendar == null ? "Asia/Kolkata" : calendar.path("tz").asText("Asia/Kolkata"));
    } catch (DateTimeException e) {
      zone = ZoneId.of("Asia/Kolkata");
    }
    Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
    if (calendar != null && calendar.path("days").isArray()) {
      for (JsonNode d : calendar.path("days")) if (d.isInt() && d.asInt() >= 1 && d.asInt() <= 7) days.add(DayOfWeek.of(d.asInt()));
    }
    if (days.isEmpty()) for (int i = 1; i <= 5; i++) days.add(DayOfWeek.of(i));
    LocalTime start = time(calendar, "start", "09:30");
    LocalTime end = time(calendar, "end", "18:30");
    if (!start.isBefore(end)) {
      start = LocalTime.of(9, 30);
      end = LocalTime.of(18, 30);
    }
    return new WorkCalendar(zone, days, start, end, holidays == null ? Set.of() : holidays);
  }

  private static LocalTime time(JsonNode c, String key, String fallback) {
    try {
      return LocalTime.parse(c == null ? fallback : c.path(key).asText(fallback));
    } catch (RuntimeException e) {
      return LocalTime.parse(fallback);
    }
  }

  public boolean working(LocalDate day) {
    return days.contains(day.getDayOfWeek()) && !holidays.contains(day);
  }

  /** The working hours of one day: what "1 working day" means. */
  public Duration day() {
    return Duration.between(open, close);
  }
}
