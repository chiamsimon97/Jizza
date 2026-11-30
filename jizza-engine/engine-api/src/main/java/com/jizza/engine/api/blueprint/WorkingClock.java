package com.jizza.engine.api.blueprint;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The working-time clock of spec 2.9 and 5.5 as pure functions over a {@link WorkCalendar}: no storage, no
 * current time, no model. Fixture C of the spec is the reference.
 */
public final class WorkingClock {

  private static final int HORIZON_DAYS = 3660;

  private WorkingClock() {}

  // ── Time ──────────────────────────────────────────────────────────────────

  /** The instant itself when it falls inside working hours, otherwise the next opening time. */
  public static Instant nextWorkingMoment(Instant at, WorkCalendar c) {
    ZonedDateTime z = at.atZone(c.zone());
    for (int i = 0; i < HORIZON_DAYS; i++) {
      LocalDate d = z.toLocalDate();
      if (c.working(d)) {
        if (z.toLocalTime().isBefore(c.open())) return d.atTime(c.open()).atZone(c.zone()).toInstant();
        if (z.toLocalTime().isBefore(c.close())) return z.toInstant();
      }
      z = d.plusDays(1).atStartOfDay(c.zone());
    }
    throw new IllegalArgumentException("The calendar has no working day.");
  }

  /** {@code start} plus a working duration; a due time exactly at closing stays that day at closing. */
  public static Instant addWorking(Instant start, Duration length, WorkCalendar c) {
    Instant t = nextWorkingMoment(start, c);
    long remaining = Math.max(0, length.getSeconds());
    for (int i = 0; i < HORIZON_DAYS * 2; i++) {
      ZonedDateTime z = t.atZone(c.zone());
      Instant closeAt = z.toLocalDate().atTime(c.close()).atZone(c.zone()).toInstant();
      long available = Duration.between(t, closeAt).getSeconds();
      if (remaining <= available) return t.plusSeconds(remaining);
      remaining -= available;
      t = nextWorkingMoment(closeAt, c);
    }
    throw new IllegalArgumentException("The clock runs past the calendar's horizon.");
  }

  /** The working time between two instants. */
  public static Duration elapsedWorking(Instant from, Instant to, WorkCalendar c) {
    if (!to.isAfter(from)) return Duration.ZERO;
    LocalDate first = from.atZone(c.zone()).toLocalDate();
    LocalDate last = to.atZone(c.zone()).toLocalDate();
    long seconds = 0;
    for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
      if (!c.working(d)) continue;
      Instant open = d.atTime(c.open()).atZone(c.zone()).toInstant();
      Instant close = d.atTime(c.close()).atZone(c.zone()).toInstant();
      Instant a = from.isAfter(open) ? from : open;
      Instant b = to.isBefore(close) ? to : close;
      if (b.isAfter(a)) seconds += Duration.between(a, b).getSeconds();
    }
    return Duration.ofSeconds(seconds);
  }

  /** The end of the working day named by the date, less a lead of working days (spec 2.9, by date). */
  public static Instant dueByDate(LocalDate date, int leadWorkingDays, WorkCalendar c) {
    LocalDate d = date;
    for (int i = 0; i < HORIZON_DAYS && !c.working(d); i++) d = d.minusDays(1);
    for (int lead = 0; lead < leadWorkingDays; lead++) {
      d = d.minusDays(1);
      for (int i = 0; i < HORIZON_DAYS && !c.working(d); i++) d = d.minusDays(1);
    }
    return d.atTime(c.close()).atZone(c.zone()).toInstant();
  }

  // ── Clock definitions ─────────────────────────────────────────────────────

  public enum Kind { WORKING, ALL_HOURS, BY_DATE }

  /** A length in hours or working days (days count the calendar's daily hours; all-hours counts 24). */
  public record Length(Integer hours, Integer days, boolean allHours) {
    public Length(Integer hours, Integer days) {
      this(hours, days, false);
    }

    Duration working(WorkCalendar c) {
      long s = 0;
      if (hours != null) s += hours * 3600L;
      if (days != null) s += c.day().getSeconds() * days;
      return Duration.ofSeconds(s);
    }

    Duration clockHours() {
      long s = 0;
      if (hours != null) s += hours * 3600L;
      if (days != null) s += days * 86400L;
      return Duration.ofSeconds(s);
    }
  }

  /** The notice points as percentages of the clock: queue unclaimed, reminder, past due and up. */
  public record Points(int queue, int reminder, int pastDue, int up) {
    public static Points of(JsonNode json) {
      if (json == null || !json.isObject()) return new Points(25, 75, 100, 150);
      return new Points(json.path("queueUnclaimedPct").asInt(25), json.path("reminderPct").asInt(75),
          json.path("pastDuePct").asInt(100), json.path("upPct").asInt(150));
    }
  }

  /** A stage's clock as written in its {@code clock} setting. */
  public record Clock(Kind kind, Length base, Map<String, Length> byPriority, String field, int leadDays, JsonNode points) {

    /** Reads {@code {kind, hours|days, byPriority:{urgent:{hours}}, field, leadDays, points}}; empty when none is set. */
    public static Optional<Clock> parse(JsonNode c) {
      if (c == null || !c.isObject() || c.isEmpty()) return Optional.empty();
      Kind kind = switch (c.path("kind").asText("working")) {
        case "all_hours" -> Kind.ALL_HOURS;
        case "by_date" -> Kind.BY_DATE;
        default -> Kind.WORKING;
      };
      Map<String, Length> byPriority = new LinkedHashMap<>();
      if (c.path("byPriority").isObject()) {
        c.path("byPriority").fields().forEachRemaining(e -> byPriority.put(e.getKey(), length(e.getValue())));
      }
      Length base = length(c);
      if (kind != Kind.BY_DATE && base.hours() == null && base.days() == null && byPriority.isEmpty()) return Optional.empty();
      if (kind == Kind.BY_DATE && c.path("field").asText("").isBlank()) return Optional.empty();
      return Optional.of(new Clock(kind, base, byPriority, c.path("field").asText(null), Math.max(0, c.path("leadDays").asInt(0)),
          c.path("points")));
    }

    private static Length length(JsonNode n) {
      return new Length(n.path("hours").isNumber() ? n.path("hours").asInt() : null, n.path("days").isNumber() ? n.path("days").asInt() : null,
          n.path("allHours").asBoolean(false));
    }

    /** A priority's own length may be counted day and night ({@code allHours}) while the others count working time. */
    public Kind kindFor(String priority) {
      if (kind == Kind.BY_DATE) return kind;
      Length l = byPriority.get(priority);
      return l != null && l.allHours() && (l.hours() != null || l.days() != null) ? Kind.ALL_HOURS : kind;
    }

    /** The length for the job's priority, falling back to the clock's own length. */
    public Duration length(String priority, WorkCalendar c) {
      Length l = byPriority.getOrDefault(priority, base);
      if (l.hours() == null && l.days() == null) l = base;
      return kindFor(priority) == Kind.ALL_HOURS ? l.clockHours() : l.working(c);
    }
  }

  /** When a stage is due and when each notice point falls. */
  public record Schedule(Instant due, Instant queueAt, Instant reminderAt, Instant pastDueAt, Instant upAt) {

    /** The earliest notice not sent yet; queue notices only while queued, reminders only once assigned. */
    public Optional<Instant> next(Set<String> sent, boolean queued) {
      Instant best = null;
      Instant[] points = {queued ? queueAt : null, queued ? null : reminderAt, pastDueAt, upAt};
      String[] keys = {"queue", "reminder", "past_due", "up"};
      for (int i = 0; i < points.length; i++) {
        if (points[i] != null && !sent.contains(keys[i]) && (best == null || points[i].isBefore(best))) best = points[i];
      }
      return Optional.ofNullable(best);
    }
  }

  /**
   * The schedule of a stage entered at {@code entered}. By-date clocks need the date; without it there is no
   * clock. Notice points count from entry to the due time (spec 2.9).
   */
  public static Optional<Schedule> schedule(Clock clock, String priority, Instant entered, LocalDate date, WorkCalendar c, Points p) {
    Points points = clock.points() != null && clock.points().isObject() ? Points.of(clock.points()) : p;
    if (clock.kind() == Kind.BY_DATE) {
      if (date == null) return Optional.empty();
      Instant due = dueByDate(date, clock.leadDays(), c);
      Duration span = elapsedWorking(entered, due, c);
      return Optional.of(new Schedule(due, at(entered, span, points.queue(), true, c), at(entered, span, points.reminder(), true, c),
          at(entered, span, points.pastDue(), true, c), at(entered, span, points.up(), true, c)));
    }
    Duration total = clock.length(priority, c);
    boolean working = clock.kindFor(priority) == Kind.WORKING;
    return Optional.of(new Schedule(at(entered, total, 100, working, c), at(entered, total, points.queue(), working, c),
        at(entered, total, points.reminder(), working, c), at(entered, total, points.pastDue(), working, c),
        at(entered, total, points.up(), working, c)));
  }

  private static Instant at(Instant entered, Duration total, int pct, boolean working, WorkCalendar c) {
    Duration part = Duration.ofSeconds(total.getSeconds() * pct / 100);
    return working ? addWorking(entered, part, c) : entered.plus(part);
  }

  // ── The longest path of clocks ────────────────────────────────────────────

  /** The longest remaining path of clocks, as working time, and the steps it runs through. */
  public record Estimate(Duration length, List<String> path) {}

  /**
   * The longest path from Start to the end of a route, summing each stage's clock (a stage that opens a
   * team blueprint counts its own clock, not the child's). {@code remaining} overrides a stage's weight
   * for a job in flight: zero for a finished stage, the time left for an open one. It never changes routing.
   */
  public static Estimate longestPath(BlueprintGraph graph, String priority, WorkCalendar c, Map<String, Duration> remaining) {
    Map<String, Estimate> memo = new HashMap<>();
    BlueprintGraph.Node start = graph.start();
    if (start == null) return new Estimate(Duration.ZERO, List.of());
    return longest(graph, start.id(), priority, c, remaining, memo, new java.util.HashSet<>());
  }

  private static Estimate longest(BlueprintGraph g, String id, String priority, WorkCalendar c, Map<String, Duration> remaining,
                                  Map<String, Estimate> memo, Set<String> onPath) {
    Estimate known = memo.get(id);
    if (known != null) return known;
    if (!onPath.add(id)) return new Estimate(Duration.ZERO, List.of());
    BlueprintGraph.Node node = g.byId().get(id);
    Duration own = Duration.ZERO;
    if (node != null && (node.kind() == NodeKind.STAGE || node.kind() == NodeKind.GATE)) {
      own = remaining.containsKey(id) ? remaining.get(id)
          : Clock.parse(node.config().path("clock")).filter(cl -> cl.kind() != Kind.BY_DATE).map(cl -> cl.length(priority, c)).orElse(Duration.ZERO);
    }
    Estimate best = new Estimate(Duration.ZERO, List.of());
    for (BlueprintGraph.Edge e : g.out(id)) {
      Estimate next = longest(g, e.to(), priority, c, remaining, memo, onPath);
      if (next.length().compareTo(best.length()) > 0 || best.path().isEmpty()) best = next;
    }
    onPath.remove(id);
    List<String> path = new ArrayList<>();
    if (own.compareTo(Duration.ZERO) > 0 && node != null) path.add(node.name());
    path.addAll(best.path());
    Estimate out = new Estimate(own.plus(best.length()), path);
    memo.put(id, out);
    return out;
  }

  /** The working days in a duration, with the calendar's daily hours as the unit. */
  public static double workingDays(Duration d, WorkCalendar c) {
    return d.getSeconds() / (double) c.day().getSeconds();
  }

  /** The zone of the calendar, for callers that show the organization's time. */
  public static ZoneId zone(WorkCalendar c) {
    return c.zone();
  }
}
