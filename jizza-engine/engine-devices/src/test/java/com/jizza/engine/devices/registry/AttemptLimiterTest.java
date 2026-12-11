package com.jizza.engine.devices.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class AttemptLimiterTest {

  @Test
  void exhaustedReportsAFullWindowWithoutSpendingAnAttempt() {
    AttemptLimiter limiter = new AttemptLimiter(2, Clock.fixed(Instant.now(), ZoneOffset.UTC));
    assertThat(limiter.exhausted("k")).isFalse();
    assertThat(limiter.tryAcquire("k")).isTrue();
    assertThat(limiter.exhausted("k")).isFalse();
    assertThat(limiter.tryAcquire("k")).isTrue();
    assertThat(limiter.exhausted("k")).isTrue();
    assertThat(limiter.exhausted("other")).isFalse();
  }
}
