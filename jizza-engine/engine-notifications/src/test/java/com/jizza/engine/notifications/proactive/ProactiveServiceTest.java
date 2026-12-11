package com.jizza.engine.notifications.proactive;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;

class ProactiveServiceTest {

  private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

  private static ProactiveService.Row row(boolean brief, LocalDate lastBrief, boolean checkIns,
                                          Instant lastCheckIn) {
    return new ProactiveService.Row(brief, LocalTime.of(8, 0), false, checkIns, 30,
        LocalTime.of(8, 0), LocalTime.of(20, 0), 1.0, "Asia/Kolkata", lastBrief, lastCheckIn, null);
  }

  @Test
  void theBriefGoesOnceADayAfterItsTime() {
    ZonedDateTime morning = ZonedDateTime.of(2026, 12, 11, 8, 5, 0, 0, IST);
    assertThat(ProactiveService.briefDue(row(true, null, false, null), morning)).isTrue();
    assertThat(ProactiveService.briefDue(row(true, LocalDate.of(2026, 12, 11), false, null), morning)).isFalse();
    assertThat(ProactiveService.briefDue(row(true, LocalDate.of(2026, 12, 10), false, null), morning.withHour(7))).isFalse();
    assertThat(ProactiveService.briefDue(row(false, null, false, null), morning)).isFalse();
  }

  @Test
  void checkInsKeepToTheHoursAndTheInterval() {
    ZonedDateTime noon = ZonedDateTime.of(2026, 12, 11, 12, 0, 0, 0, IST);
    assertThat(ProactiveService.checkInDue(row(true, null, true, null), noon)).isTrue();
    assertThat(ProactiveService.checkInDue(row(true, null, true, noon.minusMinutes(10).toInstant()), noon)).isFalse();
    assertThat(ProactiveService.checkInDue(row(true, null, true, noon.minusMinutes(31).toInstant()), noon)).isTrue();
    assertThat(ProactiveService.checkInDue(row(true, null, true, null), noon.withHour(21))).isFalse();
    assertThat(ProactiveService.checkInDue(row(true, null, false, null), noon)).isFalse();
  }

  @Test
  void aCheckInSpeaksOnlyWithAMessageAndAlwaysGivesAReason() {
    var spoke = ProactiveService.decide("Sure: {\"speak\": true, \"level\": \"now\", \"message\": \"Kai's pay-rent "
        + "question has waited two days.\", \"why\": \"A question waiting long\"}");
    assertThat(spoke.speak()).isTrue();
    assertThat(spoke.level()).isEqualTo("now");
    assertThat(spoke.why()).isEqualTo("A question waiting long");

    var quiet = ProactiveService.decide("{\"speak\": true, \"message\": \"\"}");
    assertThat(quiet.speak()).isFalse();
    assertThat(ProactiveService.decide("no json here").speak()).isFalse();
    assertThat(ProactiveService.decide("{\"speak\":true,\"level\":\"brief\",\"message\":\"x\"}").level()).isEqualTo("brief");
  }
}
