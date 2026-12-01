package com.jizza.engine.blueprint.check;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jizza.engine.api.blueprint.WorkCalendar;
import com.jizza.engine.api.blueprint.WorkingClock;
import com.jizza.engine.api.blueprint.WorkingClock.Clock;
import com.jizza.engine.api.blueprint.WorkingClock.Points;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Fixture C of the spec: the working-time clock, with the exact times it names (all in IST unless a calendar says otherwise). */
class WorkingClockTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  private static final Points POINTS = new Points(25, 75, 100, 150);

  private static WorkCalendar office(LocalDate... holidays) throws Exception {
    return WorkCalendar.of(JSON.readTree("{\"tz\":\"Asia/Kolkata\",\"days\":[1,2,3,4,5],\"start\":\"09:30\",\"end\":\"18:30\"}"), Set.of(holidays));
  }

  private static Instant ist(String local) {
    return LocalDateTime.parse(local).atZone(IST).toInstant();
  }

  private static Clock clock(String json) throws Exception {
    return Clock.parse(JSON.readTree(json)).orElseThrow();
  }

  @Test
  void case1WorkingClockOfEightHoursEnteredOnAFridayAfternoon() throws Exception {
    var s = WorkingClock.schedule(clock("{\"kind\":\"working\",\"hours\":8}"), "normal", ist("2026-12-04T16:00"), null, office(), POINTS).orElseThrow();
    assertThat(s.reminderAt()).isEqualTo(ist("2026-12-07T13:00"));
    assertThat(s.due()).isEqualTo(ist("2026-12-07T15:00"));
    assertThat(s.pastDueAt()).isEqualTo(ist("2026-12-07T15:00"));
    assertThat(s.upAt()).isEqualTo(ist("2026-12-08T10:00"));
    assertThat(s.queueAt()).as("25% of 8 h = 2 h: Friday gives 2.5 h").isEqualTo(ist("2026-12-04T18:00"));
  }

  @Test
  void case2AHolidayAndAWeekendAreSkipped() throws Exception {
    var cal = office(LocalDate.of(2026, 12, 25));
    var s = WorkingClock.schedule(clock("{\"hours\":4}"), "normal", ist("2026-12-24T17:00"), null, cal, POINTS).orElseThrow();
    assertThat(s.due()).isEqualTo(ist("2026-12-28T12:00"));
  }

  @Test
  void case3EnteredOutsideHoursStartsAtTheNextWorkingMoment() throws Exception {
    var s = WorkingClock.schedule(clock("{\"hours\":2}"), "normal", ist("2026-12-05T11:00"), null, office(), POINTS).orElseThrow();
    assertThat(s.due()).isEqualTo(ist("2026-12-07T11:30"));
  }

  @Test
  void case4ElapsedWorkingTimeAcrossAWeekend() throws Exception {
    assertThat(WorkingClock.elapsedWorking(ist("2026-12-04T16:00"), ist("2026-12-07T10:30"), office())).isEqualTo(Duration.ofMinutes(210));
  }

  @Test
  void case5ADueTimeExactlyAtClosingStaysThatDay() throws Exception {
    var s = WorkingClock.schedule(clock("{\"hours\":2,\"days\":null}"), "normal", ist("2026-12-04T16:00"), null, office(), POINTS);
    assertThat(s.orElseThrow().due()).isEqualTo(ist("2026-12-04T18:00"));
    var exact = WorkingClock.addWorking(ist("2026-12-04T16:00"), Duration.ofMinutes(150), office());
    assertThat(exact).isEqualTo(ist("2026-12-04T18:30"));
  }

  @Test
  void case6WorkingDaysCountTheCalendarsDailyHours() throws Exception {
    var s = WorkingClock.schedule(clock("{\"kind\":\"working\",\"days\":2}"), "normal", ist("2026-12-04T16:00"), null, office(), POINTS).orElseThrow();
    assertThat(s.due()).isEqualTo(ist("2026-12-08T16:00"));
  }

  @Test
  void case7AHolidayAddedLaterMovesTheUnsentNotices() throws Exception {
    Clock c = clock("{\"hours\":8}");
    Instant entered = ist("2026-12-04T16:00");
    var before = WorkingClock.schedule(c, "normal", entered, null, office(), POINTS).orElseThrow();
    assertThat(before.reminderAt()).isEqualTo(ist("2026-12-07T13:00"));
    var after = WorkingClock.schedule(c, "normal", entered, null, office(LocalDate.of(2026, 12, 7)), POINTS).orElseThrow();
    assertThat(after.reminderAt()).isEqualTo(ist("2026-12-08T13:00"));
    assertThat(after.due()).isEqualTo(ist("2026-12-08T15:00"));
    assertThat(after.upAt()).isEqualTo(ist("2026-12-09T10:00"));
  }

  @Test
  void case8AllHoursCountDayAndNight() throws Exception {
    var s = WorkingClock.schedule(clock("{\"kind\":\"all_hours\",\"hours\":4}"), "normal", ist("2026-12-05T11:00"), null, office(), POINTS).orElseThrow();
    assertThat(s.reminderAt()).isEqualTo(ist("2026-12-05T14:00"));
    assertThat(s.due()).isEqualTo(ist("2026-12-05T15:00"));
  }

  @Test
  void case9ByDateEndsTheWorkingDayLessALeadAndCountsNoticesFromEntry() throws Exception {
    var s = WorkingClock.schedule(clock("{\"kind\":\"by_date\",\"field\":\"go_live\",\"leadDays\":1}"), "normal", ist("2026-12-07T09:30"),
        LocalDate.of(2026, 12, 14), office(), POINTS).orElseThrow();
    assertThat(s.due()).isEqualTo(ist("2026-12-11T18:30"));
    assertThat(s.reminderAt()).isEqualTo(ist("2026-12-10T16:15"));
    assertThat(WorkingClock.schedule(clock("{\"kind\":\"by_date\",\"field\":\"go_live\"}"), "normal", ist("2026-12-07T09:30"), null, office(), POINTS))
        .as("no date, no clock").isEmpty();
  }

  @Test
  void case10TheFamilyCalendarRunsSevenDaysFromSevenToTen() throws Exception {
    var family = WorkCalendar.of(JSON.readTree("{\"tz\":\"Asia/Kolkata\",\"days\":[1,2,3,4,5,6,7],\"start\":\"07:00\",\"end\":\"22:00\"}"), Set.of());
    var s = WorkingClock.schedule(clock("{\"hours\":2}"), "normal", ist("2026-11-28T21:00"), null, family, POINTS).orElseThrow();
    assertThat(s.due()).isEqualTo(ist("2026-11-29T08:00"));
  }

  @Test
  void aLengthPerPriorityOverridesTheDefaultAndNoticesAreChosenByStatus() throws Exception {
    Clock c = clock("{\"hours\":8,\"byPriority\":{\"urgent\":{\"hours\":2}}}");
    var urgent = WorkingClock.schedule(c, "urgent", ist("2026-12-07T09:30"), null, office(), POINTS).orElseThrow();
    var normal = WorkingClock.schedule(c, "normal", ist("2026-12-07T09:30"), null, office(), POINTS).orElseThrow();
    assertThat(urgent.due()).isEqualTo(ist("2026-12-07T11:30"));
    assertThat(normal.due()).isEqualTo(ist("2026-12-07T17:30"));
    assertThat(urgent.next(Set.of(), true).orElseThrow()).as("queued: the queue notice comes first").isEqualTo(urgent.queueAt());
    assertThat(urgent.next(Set.of(), false).orElseThrow()).as("assigned: the reminder").isEqualTo(urgent.reminderAt());
    assertThat(urgent.next(Set.of("reminder", "past_due"), false).orElseThrow()).isEqualTo(urgent.upAt());
    assertThat(urgent.next(Set.of("reminder", "past_due", "up"), false)).isEmpty();
    assertThat(Clock.parse(JSON.readTree("{}"))).as("no clock set").isEmpty();
  }

  @Test
  void thePointsComeFromTheSettingsAndTheClockMayOverrideThem() throws Exception {
    var custom = new Points(10, 50, 100, 200);
    var s = WorkingClock.schedule(clock("{\"hours\":8}"), "normal", ist("2026-12-07T09:30"), null, office(), custom).orElseThrow();
    assertThat(s.reminderAt()).isEqualTo(ist("2026-12-07T13:30"));
    var own = WorkingClock.schedule(clock("{\"hours\":8,\"points\":{\"queueUnclaimedPct\":20,\"reminderPct\":80,\"pastDuePct\":100,\"upPct\":120}}"),
        "normal", ist("2026-12-07T09:30"), null, office(), POINTS).orElseThrow();
    assertThat(own.reminderAt()).isEqualTo(ist("2026-12-07T15:54")).isNotEqualTo(s.reminderAt());
  }

  /** Bug or incident (Appendix A.3): "urgent: 1 hour all hours; default 4 hours" on one clock. */
  @Test
  void onePriorityMayCountAllHoursWhileTheOthersCountWorkingTime() throws Exception {
    var triage = clock("{\"kind\":\"working\",\"hours\":4,\"byPriority\":{\"urgent\":{\"hours\":1,\"allHours\":true}}}");
    var urgent = WorkingClock.schedule(triage, "urgent", ist("2026-12-05T11:00"), null, office(), POINTS).orElseThrow();
    assertThat(urgent.due()).as("Saturday 11:00 plus one clock hour").isEqualTo(ist("2026-12-05T12:00"));
    var normal = WorkingClock.schedule(triage, "normal", ist("2026-12-05T11:00"), null, office(), POINTS).orElseThrow();
    assertThat(normal.due()).as("four working hours from Monday 09:30").isEqualTo(ist("2026-12-07T13:30"));
    assertThat(triage.kindFor("urgent")).isEqualTo(WorkingClock.Kind.ALL_HOURS);
    assertThat(triage.kindFor("high")).isEqualTo(WorkingClock.Kind.WORKING);
  }
}
