package com.jizza.engine.api.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.regex.PatternSyntaxException;
import org.junit.jupiter.api.Test;

class SafeRegexTest {

  private static final String EVIL = "a".repeat(40) + "!";

  @Test
  void aCatastrophicPatternFinishesQuickly() {
    assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
      assertThat(SafeRegex.matches("^(a+)+$", EVIL)).isFalse();
      assertThat(SafeRegex.find("(a|aa)+$", EVIL)).isFalse();
    });
  }

  @Test
  void aPatternOnlyJavaUnderstandsRunsWithinItsTimeBudget() {
    // A back-reference forces the backtracking engine; the budget stops it.
    assertTimeoutPreemptively(Duration.ofSeconds(2), () ->
        assertThatThrownBy(() -> SafeRegex.matches("^((a+)+)\\1$", EVIL + EVIL))
            .isInstanceOf(SafeRegex.TooSlowException.class));
  }

  @Test
  void ordinaryPatternsBehaveAsBefore() {
    assertThat(SafeRegex.matches("[A-Z]{2}-\\d+", "AB-123")).isTrue();
    assertThat(SafeRegex.matches("[A-Z]{2}-\\d+", "Order AB-123")).isFalse();
    assertThat(SafeRegex.find("[A-Z]{2}-\\d+", "Order AB-123")).isTrue();
    assertThat(SafeRegex.firstGroup("#(\\w+)", "Order #AB12 ok")).contains("AB12");
    assertThat(SafeRegex.firstGroup("(?<=#)\\w+", "Order #AB12")).contains("AB12");
  }

  @Test
  void anInvalidOrOverlongPatternIsASyntaxError() {
    assertThatThrownBy(() -> SafeRegex.find("([a-z", "x")).isInstanceOf(PatternSyntaxException.class);
    assertThatThrownBy(() -> SafeRegex.find("a".repeat(SafeRegex.MAX_PATTERN + 1), "x"))
        .isInstanceOf(PatternSyntaxException.class);
  }
}
