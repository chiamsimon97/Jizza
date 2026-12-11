package com.jizza.engine.security.throttle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jizza.engine.api.error.RateLimitedException;
import com.jizza.engine.security.config.SecurityProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class LoginThrottleSweepTest {

  private static final class MovingClock extends Clock {
    Instant now = Instant.parse("2026-12-11T10:00:00Z");
    @Override public ZoneId getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(ZoneId zone) { return this; }
    @Override public Instant instant() { return now; }
  }

  private final MovingClock clock = new MovingClock();
  private final LoginThrottle throttle = new LoginThrottle(new SecurityProperties(), clock);

  @Test
  void idleKeysAreSweptAway() {
    for (int i = 0; i < 1_000; i++) throttle.check("ip:10.0." + (i / 256) + "." + (i % 256));
    assertThat(throttle.size()).isEqualTo(1_000);
    clock.now = clock.now.plus(Duration.ofMinutes(2));
    throttle.sweep();
    assertThat(throttle.size()).isZero();
  }

  @Test
  void aLongerWindowOutlivesTheSweep() {
    for (int i = 0; i < 5; i++) throttle.check("mfa-user:u1", 5, Duration.ofMinutes(15));
    clock.now = clock.now.plus(Duration.ofMinutes(5));
    throttle.sweep();
    assertThatThrownBy(() -> throttle.check("mfa-user:u1", 5, Duration.ofMinutes(15)))
        .isInstanceOf(RateLimitedException.class);
    clock.now = clock.now.plus(Duration.ofMinutes(11));
    throttle.check("mfa-user:u1", 5, Duration.ofMinutes(15));
  }
}
